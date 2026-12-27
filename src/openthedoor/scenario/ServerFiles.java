package openthedoor.scenario;

import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;
import static openthedoor.storage.InspectionService.proof;

/** Private interchange. No archive member becomes a path. */
public final class ServerFiles {
    private ServerFiles(){}
    private static void require(boolean valid)throws IOException{if(!valid)throw new IOException("SERVER_FILE");}
    static Path local(Path file,boolean exists)throws IOException{
        Path path=file.toAbsolutePath().normalize();
        require(!path.toString().startsWith("\\\\")&&!path.toString().startsWith("//")&&path.getFileName()!=null);
        for(Path p=path.getParent();p!=null;p=p.getParent()){
            var attributes=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            require(attributes.isDirectory()&&!attributes.isSymbolicLink()&&!attributes.isOther());
        }
        if(exists)require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS));
        return path;
    }
    private static byte[] read(InputStream input,int limit)throws IOException{
        byte[] bytes=input.readNBytes(limit+1);
        require(bytes.length<=limit);
        return bytes;
    }
    private static byte[] manifest(byte[] bytes){
        return ("{\"format\":\"otd.server.bundle/1\",\"definition\":\"server.json\",\"sha256\":\""+proof(bytes)+"\"}\n").getBytes(UTF_8);
    }
    public static byte[] readFixture(Path file)throws IOException{
        try(var in=Files.newInputStream(local(file,true),LinkOption.NOFOLLOW_LINKS)){
            return read(in,65536);
        }
    }
    public static Server read(Path file)throws IOException{
        file=local(file,true);
        require(Files.size(file)<=ServerJson.LIMIT+65536);
        byte[] bytes;
        if(file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")){
            try(var zip=new ZipFile(file.toFile(),UTF_8)){
                require(zip.size()==2);
                bytes=entry(zip,"server.json",ServerJson.LIMIT);
                require(Arrays.equals(manifest(bytes),entry(zip,"manifest.json",1024)));
            }
        }else try(var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            bytes=read(input,ServerJson.LIMIT);
        }
        Server s=ServerJson.parse(UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        ScenarioEngine.compile(s);
        return s;
    }
    private static byte[] entry(ZipFile zip,String name,int limit)throws IOException{
        var e=zip.getEntry(name);
        require(e!=null&&!e.isDirectory()&&e.getSize()>=0&&e.getSize()<=limit);
        try(var in=zip.getInputStream(e)){
            byte[] data=read(in,limit);
            var crc=new CRC32();crc.update(data);
            require(e.getSize()==data.length&&e.getCrc()==crc.getValue());
            return data;
        }
    }
    public static Server copy(Path file)throws IOException{
        var server=read(file);
        return server.identity(UUID.randomUUID().toString(),server.name());
    }
    static void put(ZipOutputStream zip,String key,byte[] bytes)throws IOException{
        zip.putNextEntry(new ZipEntry(key));zip.write(bytes);zip.closeEntry();
    }
    public static void data(Path path,List<Item> items)throws IOException{
        writeNew(path,out->out.write(new com.google.gson.Gson().toJson(items).getBytes(UTF_8)));
    }
    @FunctionalInterface private interface Writer { void accept(OutputStream out)throws IOException; }
    private static void writeNew(Path path,Writer writer)throws IOException{
        path=local(path,false);
        var tmp=Files.createTempFile(path.getParent(),".server-",".partial");
        try{
            try(var out=new BufferedOutputStream(Files.newOutputStream(tmp,LinkOption.NOFOLLOW_LINKS))){
                writer.accept(out);
            }
            Files.move(tmp,path);
        }finally{Files.deleteIfExists(tmp);}
    }
    public static void write(Path path,String format,Server server)throws IOException{
        ScenarioEngine.compile(server);
        byte[] bytes=ServerJson.write(server).getBytes(UTF_8);
        writeNew(path,out->{
            switch(format){
                case "JSON"->out.write(bytes);
                case "MD"->out.write(markdown(server).getBytes(UTF_8));
                case "ZIP","JAVA"->{
                    try(var zip=new ZipOutputStream(out,UTF_8)){
                        put(zip,"server.json",bytes);
                        put(zip,"manifest.json",manifest(bytes));
                        if(format.equals("JAVA"))ServerExport.add(zip);
                    }
                }
                default->throw new IOException("FORMAT");
            }
        });
    }
    private static String markdown(Server s){
        var m=new StringBuilder("# OpenTheDoor · "+FORMAT+" · v"+s.version()+"\n\nPrivate · 127.0.0.1\n\n");
        for(var e:s.listeners())m.append("- ").append(e.id()).append(" · ").append(e.transport()).append(" · ")
            .append(e.port()).append(" · ").append(e.framing().kind()).append(" · v").append(e.revision()).append("\n");
        for(var f:s.flows()){
            m.append("\n## ").append(f.id()).append(" · ").append(f.listener()).append(" · ").append(f.priority()).append("\n\n");
            for(var b:f.nodes())m.append("- ").append(b.id()).append(" **").append(b.kind()).append("**\n");
            m.append("\n");
            for(var e:f.edges())m.append("    ").append(e.from()).append(" / ").append(e.port()).append(" → ").append(e.to()).append("\n");
        }
        return m.append("\n## Private JSON\n\n    ").append(ServerJson.write(s).replace("\n","\n    ")).append("\n").toString();
    }
}
