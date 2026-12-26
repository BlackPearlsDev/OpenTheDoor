import java.nio.file.*;
import java.util.zip.*;
import java.io.*;
import static java.nio.charset.StandardCharsets.*;
import openthedoor.core.Workbench;
public class AnalyzerReference {
  static byte[] zip(String name,byte[] b) throws Exception {
    var bytes=new ByteArrayOutputStream();
    try(var z=new ZipOutputStream(bytes)){ var e=new ZipEntry(name);e.setTime(1700000000000L);z.putNextEntry(e);z.write(b);}
    return bytes.toByteArray();
  }
  public static void main(String[] args)throws Exception{
    var dir=Files.createTempDirectory("otd-ref");
    try {
      System.out.println(Workbench.VERSION);
      byte[] raw="https://api.example.org:8080/api/v2/login?key=HIDDEN chat.example.net:7000 192.0.2.9:7777 [2001:db8::4]:443 localhost:4200 \\0 third.museum foo.dll ABC.app java.util.List hello-été".getBytes(UTF_8);
      var p=dir.resolve("plain.txt");Files.write(p,raw);
      try {var res=Workbench.analyze(p);System.out.println("plain "+res.findings());}catch(IOException ex){System.out.println("plain "+ex.getClass().getSimpleName());}
      var q=dir.resolve("input.xapk");
      try(var z=new ZipOutputStream(Files.newOutputStream(q))){
       var e=new ZipEntry("base.apk");e.setTime(1700000000000L);z.putNextEntry(e);z.write(zip("assets/net.ini",raw));
       e=new ZipEntry("assets/fake.swf");e.setTime(1700000000000L);z.putNextEntry(e);z.write("plain text".getBytes(UTF_8));
       e=new ZipEntry("assets/large.dat");e.setTime(1700000000000L);z.putNextEntry(e);
       byte[] zeros=new byte[32768];for(int i=0;i<320;i++)z.write(zeros);z.write(zeros,0,32759);z.write("wss://edge.example.net/test".getBytes(UTF_8));
      }
      long start=System.nanoTime();var res=Workbench.analyze(q);
      System.out.println("durationMs="+(System.nanoTime()-start)/1000000+" entries="+res.entryCount()+" expanded="+res.expandedBytes()+" sha="+res.sha256());
      System.out.println(res.occurrences());System.out.println(res.protocolHints());
      Files.delete(q);Files.delete(p);
    }finally{Files.delete(dir);}
  }
}
