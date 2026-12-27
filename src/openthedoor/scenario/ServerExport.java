package openthedoor.scenario;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.jar.*;
import java.util.zip.*;
import static openthedoor.scenario.ServerFiles.put;

/** Only resources shipped with OpenTheDoor and explicit runtime dependencies enter the project. */
final class ServerExport {
    private ServerExport(){}
    private static Path location(Class<?> type)throws IOException{
        try{return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());}
        catch(Exception ex){throw new IOException("COMPONENT");}
    }
    private static boolean component(String key){
        return key.matches("openthedoor/(capture|config|core|detect|diagnostic|discovery|inspection|lab|log|net|network|scan|scenario|storage|util)/[a-zA-Z0-9_$/]+\\.class");
    }
    private static byte[] engine()throws IOException{
        var buf=new ByteArrayOutputStream();
        var app=location(ServerExport.class);
        try(var out=new JarOutputStream(buf)){
            if(Files.isDirectory(app)){
                try(var paths=Files.walk(app.resolve("openthedoor"))){
                    for(var file:paths.filter(path->Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)).toList()){
                        String name=app.relativize(file).toString().replace('\\','/');
                        if(component(name))put(out,name,Files.readAllBytes(file));
                    }
                }
            }else try(var jar=new JarFile(app.toFile())){
                for(var entry:jar.stream().filter(e->component(e.getName())).toList())
                    try(var in=jar.getInputStream(entry)){put(out,entry.getName(),in.readAllBytes());}
            }
        }
        return buf.toByteArray();
    }
    private static void packaged(ZipOutputStream zip,String source,String key)throws IOException{
        try(var in=ServerExport.class.getResourceAsStream("/openthedoor/export/"+source)){
            if(in==null)throw new IOException("MISSING_RESOURCE");
            put(zip,key,in.readAllBytes());
        }
    }
    static void add(ZipOutputStream zip)throws IOException{
        for(var file:List.of("LICENSE","mvnw","mvnw.cmd",".mvn/wrapper/maven-wrapper.properties"))packaged(zip,file,file);
        for(var file:List.of("jna-5.17.0.txt","netty-4.1.142.Final.txt","re2j-1.9.txt","storage.txt"))
            packaged(zip,"distribution/licenses/"+file,"licenses/"+file);
        for(var file:List.of("build.cmd","run.cmd","pom.xml","README.md","src/main/java/ServerMain.java","src/main/java/ServerTest.java"))
            packaged(zip,"distribution/scenario/"+file,file);
        put(zip,"lib/server-engine.jar",engine());
        for(var name:List.of("com.google.gson.Gson","com.sun.jna.Library","com.google.re2j.Pattern","org.sqlite.JDBC",
                "io.netty.buffer.ByteBuf","io.netty.channel.Channel","io.netty.util.ReferenceCounted",
                "io.netty.handler.codec.ByteToMessageDecoder","io.netty.handler.codec.http.HttpRequest",
                "io.netty.handler.ssl.SslContext","io.netty.resolver.AddressResolver","io.netty.channel.unix.DomainSocketAddress")){
            try{
                Path library=location(Class.forName(name,false,ServerExport.class.getClassLoader()));
                String key=library.getFileName().toString();
                if(!key.matches("(gson|jna|re2j|sqlite-jdbc|netty-[a-z-]+)-[0-9][.a-zA-Z0-9-]*\\.jar"))
                    throw new IOException("LIBRARY");
                zip.putNextEntry(new ZipEntry("lib/"+key));
                Files.copy(library,zip);zip.closeEntry();
            }catch(ClassNotFoundException ex){throw new IOException("MISSING_COMPONENT");}
        }
    }
}
