package openthedoor.storage;

import com.google.gson.Strictness;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Explicit, local comparison of one displayed value. Never persists or returns the supplied log. */
public final class ClientLog {
    private ClientLog(){}
    public enum Result { MATCH, DIFFERENT, ABSENT, UNAVAILABLE, INVALID }
    private static final int LIMIT=1<<20;
    private record Expectation(long seq,String format,String content){}

    public static Result compare(Path file,AutoMessages.Row row){
        if(row==null || !row.category().equals("READABLE") || row.content().isBlank())return Result.UNAVAILABLE;
        try{
            var path=file.toAbsolutePath().normalize();
            if(path.toString().startsWith("\\\\") || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jsonl"))
                return Result.INVALID;
            WorkspaceFiles.rejectLinks(path);
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))return Result.INVALID;
            byte[] data;
            try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){data=in.readNBytes(LIMIT+1);}
            if(data.length>LIMIT)return Result.INVALID;
            var input=new BufferedReader(new StringReader(UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString()));
            int count=0;
            Result result=Result.ABSENT;
            for(String line;(line=input.readLine())!=null;){
                if(line.isBlank())continue;
                if(++count>4096 || line.length()>100000)return Result.INVALID;
                var entry=parse(line);
                if(entry.seq()!=row.seq() || !entry.format().equals(row.format()))continue;
                if(result!=Result.ABSENT)return Result.INVALID;
                result=entry.content().equals(row.content())?Result.MATCH:Result.DIFFERENT;
            }
            return count==0?Result.INVALID:result;
        }catch(IOException|RuntimeException invalid){return Result.INVALID;}
    }

    private static Expectation parse(String line)throws IOException{
        var fields=new HashSet<String>();
        long seq=0;
        String format="",text=null;
        try(var r=new JsonReader(new StringReader(line))){
            r.setStrictness(Strictness.STRICT);
            r.beginObject();
            while(r.hasNext()){
                var name=r.nextName();
                if(!fields.add(name))throw new IOException();
                if(name.equals("seq") && r.peek()==JsonToken.NUMBER)seq=Long.parseLong(r.nextString());
                else if(name.equals("format") && r.peek()==JsonToken.STRING)format=r.nextString();
                else if(name.equals("content") && r.peek()==JsonToken.STRING)text=r.nextString();
                else throw new IOException();
            }
            r.endObject();
            if(seq<1 || format.isBlank() || format.length()>80 || text==null || text.length()>17000
                    || r.peek()!=JsonToken.END_DOCUMENT)throw new IOException();
            return new Expectation(seq,format,text);
        }
    }
}
