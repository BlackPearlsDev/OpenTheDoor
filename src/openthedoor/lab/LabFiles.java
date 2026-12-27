package openthedoor.lab;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.ByteBuffer;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.lab.Protocol.*;
import static openthedoor.storage.InspectionService.proof;

/** Private interchange only. No path, source anchor, project id, history or captured payload is serialized. */
public final class LabFiles {
    private LabFiles(){}
    private static final int MIB=1<<20;
    public record Bundle(Profile profile,List<Sample> samples){
        public Bundle{samples=List.copyOf(samples);}
    }
    private static void require(boolean valid)throws IOException{if(!valid)throw new IOException("LAB_FILE");}
    private static Path local(Path file,boolean exists)throws IOException{
        Path path=file.toAbsolutePath().normalize();
        require(!path.toString().startsWith("\\\\")&&!path.toString().startsWith("//")&&path.getFileName()!=null);
        for(Path p=path.getParent();p!=null;p=p.getParent()){
            var attributes=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            require(attributes.isDirectory()&&!attributes.isSymbolicLink()&&!attributes.isOther());
        }
        if(exists)require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS));
        return path;
    }
    private static String text(byte[] bytes)throws IOException{return UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();}
    private static byte[] read(InputStream input,int limit)throws IOException{
        byte[] bytes=input.readNBytes(limit+1);
        require(bytes.length<=limit);
        return bytes;
    }
    public static Profile readProfile(Path file)throws IOException{
        try(var in=Files.newInputStream(local(file,true),LinkOption.NOFOLLOW_LINKS)){
            return ProfileJson.parse(text(read(in,MIB)));
        }
    }
    private static String manifest(Profile profile,byte[] json,List<Sample> samples){
        var m=new LinkedHashMap<String,Object>();
        m.put("format","otd.lab.bundle/1");
        m.put("definition",profile.format());m.put("version",profile.version());
        m.put("minimum","3.0.0-dev.8");m.put("dependencies",List.of(LabService.ENGINE,LabPipeline.VERSION));
        m.put("framing",profile.framing().kind());m.put("steps",profile.pipeline().stream().map(Step::kind).toList());
        m.put("limitations","Private, untrusted. Synthetic vectors only. No source, claims or validation state.");
        m.put("profileProof",proof(json));m.put("fixtures",samples.stream().map(s->proof(s.fixture())).toList());
        return new com.google.gson.Gson().toJson(m);
    }

    /** Order and canonical manifest are mandatory. Never extract an entry to disk. */
    public static Bundle readArchive(Path file)throws IOException{
        file=local(file,true);
        require(Files.size(file)<=18L*MIB);
        try(var zip=new ZipFile(file.toFile(),UTF_8)){
            require(zip.size()>=2&&zip.size()<=258);
            var entries=zip.entries();
            var json=entry(zip,entries.nextElement(),"profile.json",MIB);
            Profile p=ProfileJson.parse(text(json));
            var samples=new ArrayList<Sample>();
            int remaining=16*MIB;
            for(int i=1;i<=zip.size()-2;i++){
                var bytes=entry(zip,entries.nextElement(),"synthetic/"+i+".bin",Math.min(MIB,remaining));
                remaining-=bytes.length;
                // The supplier cannot declare a holdout, an observed direction or a timestamp.
                samples.add(new Sample(0,"#"+i,"DEVELOPMENT","ZIP","BOTH",-1,"UNKNOWN",null,bytes));
            }
            var meta=entry(zip,entries.nextElement(),"manifest.json",65536);
            require(text(meta).equals(manifest(p,json,samples)));
            return new Bundle(p,samples);
        }
    }
    private static byte[] entry(ZipFile zip,ZipEntry e,String name,int limit)throws IOException{
        require(name.equals(e.getName())&&!e.isDirectory()&&e.getSize()>=0&&e.getSize()<=limit);
        try(var in=zip.getInputStream(e)){
            byte[] data=read(in,limit);
            var check=new CRC32();check.update(data);
            require(data.length==e.getSize()&&check.getValue()==e.getCrc());
            return data;
        }
    }
    private static void put(ZipOutputStream zip,String name,byte[] content)throws IOException{
        var e=new ZipEntry(name);e.setTime(0L);
        zip.putNextEntry(e);zip.write(content);zip.closeEntry();
    }
    public static void write(Path file,String format,Profile p,List<Sample> fixtures)throws IOException{
        byte[] json=ProfileJson.write(p).getBytes(UTF_8);
        var samples=List.copyOf(fixtures);
        require(json.length<=MIB && Set.of("JSON","CSV","MD","ZIP").contains(format));
        require(samples.size()<=256 && (samples.isEmpty()||format.equals("ZIP")) &&
                samples.stream().allMatch(s->s.anchor()==null&&s.length()<=MIB) &&
                samples.stream().mapToLong(Sample::length).sum()<=16L*MIB);
        file=local(file,false);
        try(var output=Files.newOutputStream(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
            switch(format){
                case "ZIP"->{
                    try(var zip=new ZipOutputStream(output,UTF_8)){
                        put(zip,"profile.json",json);
                        int i=0;
                        for(var sample:samples)put(zip,"synthetic/"+(++i)+".bin",sample.fixture());
                        put(zip,"manifest.json",manifest(p,json,samples).getBytes(UTF_8));
                    }
                }
                case "JSON"->output.write(json);
                case "MD"->output.write(("# OpenTheDoor · "+p.format()+" · v"+p.version()+
                        "\n\nPrivate protocol definition. All field offsets are relative to the enclosing structure. "+
                        "A sequential offset is -1. Explicit lengths count bytes. No validation or captured samples.\n\n"+
                        "    "+new String(json,UTF_8).replace("\n","\n    ")+"\n").getBytes(UTF_8));
                case "CSV"->{
                    var csv=new StringBuilder("Message,Direction,Field,Type,Offset,Size,Order,LengthFrom,CountFrom,Count,Condition,Constant,Min,Max,Delimiter,Prefix,Description\r\n");
                    for(var m:p.messages())rows(csv,m,m.fields(),"");
                    output.write(csv.toString().getBytes(UTF_8));
                }
            }
        }
    }
    private static String csv(String input){
        String s=input.replaceAll("[\\p{Cntrl}]+"," ");
        if(!s.stripLeading().isEmpty()&&"=+-@＝＋－＠".indexOf(s.stripLeading().charAt(0))>=0)s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
    private static void rows(StringBuilder out,Message m,List<Field> fields,String path){
        for(var f:fields){
            out.append(csv(m.name())).append(',').append(m.direction()).append(',').append(csv(path+f.name())).append(',')
                .append(f.type()).append(',').append(f.offset()).append(',').append(f.size()).append(',').append(f.order())
                .append(',').append(csv(f.lengthFrom())).append(',').append(csv(f.countFrom())).append(',').append(f.count())
                .append(',').append(csv(f.condition())).append(',').append(csv(f.constant())).append(',').append(csv(f.min()))
                .append(',').append(csv(f.max())).append(',').append(csv(f.delimiter())).append(',').append(f.prefix())
                .append(',').append(csv(f.description())).append("\r\n");
            rows(out,m,f.children(),path+f.name()+".");
        }
    }
    public static Profile importNew(LabService lab,Path file)throws IOException{
        Bundle bundle=file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")?readArchive(file):
                new Bundle(readProfile(file),List.of());
        Profile p=bundle.profile();
        return lab.db.create(p.identity(UUID.randomUUID().toString(),p.name()),bundle.samples());
    }

    public static Path library(Path workspace)throws IOException{
        Path dir=local(workspace.resolve("protocols"),false);
        if(!Files.exists(dir,LinkOption.NOFOLLOW_LINKS))Files.createDirectory(dir);
        require(Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS));
        return dir;
    }
}
