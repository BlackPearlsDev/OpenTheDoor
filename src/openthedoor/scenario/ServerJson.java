package openthedoor.scenario;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.util.*;
import java.lang.reflect.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import openthedoor.lab.*;
import static openthedoor.scenario.Scenario.*;

/** Closed record schema. User input can supply values, never Java class names. */
public final class ServerJson {
    private ServerJson(){}
    public static final int LIMIT=2<<20;
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().disableHtmlEscaping()
            .setStrictness(Strictness.STRICT).registerTypeAdapter(byte[].class,new TypeAdapter<byte[]>(){
                public void write(JsonWriter out,byte[] data)throws IOException{
                    out.value(Base64.getEncoder().encodeToString(data));
                }
                public byte[] read(JsonReader in)throws IOException{return Base64.getDecoder().decode(in.nextString());}
            }).create();

    public static String write(Server server){
        require(server!=null&&server.profiles().size()<=16);
        for(var p:server.profiles())ProfileJson.validate(p);
        String s=JSON.toJson(server);
        shape(s);
        return s;
    }

    /** Structural validation also applies to unfinished local drafts. Compilation is a separate gate. */
    public static Server parse(String json){
        shape(json);
        try{
            Server server=JSON.fromJson(json,Server.class);
            require(FORMAT.equals(server.format())&&server.id().length()==36&&
                    UUID.fromString(server.id()).toString().equals(server.id())&&server.version()>=1);
            write(server);
            return server;
        }catch(RuntimeException e){throw new IllegalArgumentException("SERVER_FORMAT");}
    }
    private static void shape(String s){
        require(s!=null&&s.length()<=LIMIT&&s.getBytes(StandardCharsets.UTF_8).length<=LIMIT);
        try(var in=new JsonReader(new StringReader(s))){
            in.setStrictness(Strictness.STRICT);
            read(in,Server.class,0,new int[]{100000});
            require(in.peek()==JsonToken.END_DOCUMENT);
        }catch(IOException|RuntimeException ex){throw new IllegalArgumentException("SERVER_SHAPE");}
    }
    private static void require(boolean valid){if(!valid)throw new IllegalArgumentException("SERVER_FORMAT");}

    private static final ClassValue<Map<String,Type>> TYPES=new ClassValue<>(){
        protected Map<String,Type> computeValue(Class<?> key){
            var fields=new HashMap<String,Type>();
            for(var c:key.getRecordComponents())fields.put(c.getName(),c.getGenericType());
            return Map.copyOf(fields);
        }
    };
    private static void read(JsonReader in,Type type,int level,int[] budget)throws IOException{
        require(type!=null&&level<=32&&--budget[0]>=0);
        JsonToken token=in.peek();
        if(type==String.class){
            require(token==JsonToken.STRING);validString(in.nextString(),131072);
        }else if(type==byte[].class){
            require(token==JsonToken.STRING);
            String base64=in.nextString();
            require(base64.length()<=1398104);
            var bytes=Base64.getDecoder().decode(base64);
            require(bytes.length<=1048576&&Base64.getEncoder().encodeToString(bytes).equals(base64));
        }else if(type==int.class||type==long.class){
            require(token==JsonToken.NUMBER);
            String number=in.nextString();
            require(number.length()<=20&&number.matches("-?(0|[1-9][0-9]*)"));
            if(type==int.class)Integer.parseInt(number);else Long.parseLong(number);
        }else if(type==boolean.class){
            require(token==JsonToken.BOOLEAN);in.nextBoolean();
        }else if(type instanceof ParameterizedType list&&list.getRawType()==List.class){
            require(token==JsonToken.BEGIN_ARRAY);
            in.beginArray();int n=0;
            while(in.hasNext()){
                require(++n<=1024);read(in,list.getActualTypeArguments()[0],level+1,budget);
            }
            in.endArray();
        }else{
            require(token==JsonToken.BEGIN_OBJECT);
            boolean map=type instanceof ParameterizedType t&&t.getRawType()==Map.class;
            var fields=map?null:TYPES.get((Class<?>)type);
            Set<String> seen=new HashSet<>();
            in.beginObject();
            while(in.hasNext()){
                String key=in.nextName();
                validString(key,1024);
                require(seen.size()<512&&seen.add(key));
                read(in,map?String.class:fields.get(key),level+1,budget);
            }
            require(map||seen.size()==fields.size());
            in.endObject();
        }
    }
    private static void validString(String value,int max){
        require(value.length()<=max);
        for(int i=0;i<value.length();i++){
            char ch=value.charAt(i);
            if(Character.isSurrogate(ch))
                require(Character.isHighSurrogate(ch)&&++i<value.length()&&Character.isLowSurrogate(value.charAt(i)));
        }
    }
}
