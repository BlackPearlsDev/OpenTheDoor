package openthedoor.scan.formats;

import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Modules.Detection;
import openthedoor.scan.Modules.Sink;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

/** Untrusted offsets are checked against the file AND the in-memory window before indexing. */
final class Input {
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)pass(?:word|wd)?\\s*[:=]|(?:api[-_]?key|token|secret|authorization|cookie)\\s*[:=/]|" +
            "\\bbearer\\s+|://[^\\s/]*@|-----BEGIN|[?&#]|[\\p{Cntrl}\\p{Cf}]");
    static final class Bad extends RuntimeException {
        Bad(String code) { super(code,null,false,false); }
    }
    static final class Stop extends RuntimeException {
        Stop() { super(null,null,false,false); }
    }
    final byte[] b;
    final String path;
    final long size;
    private final Sink sink;
    private int budget = 2048;
    private boolean partial;
    private String format = "UNKNOWN", category = "OTHER";
    String cpu = "UNKNOWN";

    Input(String path, byte[] prefix, long size, Sink sink) {
        this.path=path;
        b=prefix;
        this.size=size;
        this.sink=sink;
    }

    static void check(boolean ok) {
        if (!ok) throw new Bad("INVALID_STRUCTURE");
    }

    static void cancel() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    int span(long offset,long length) {
        if (offset<0 || length<0 || offset>size || length>size-offset) throw new Bad("OUT_OF_FILE");
        if (offset>b.length || length>b.length-offset) throw new Bad("OUT_OF_WINDOW");
        return (int)offset;
    }
    int u8(int p) { return b[span(p,1)]&255; }
    int u16(int p) { return u8(p)|(u8(p+1)<<8); }
    int i32(int p) { return u16(p)|(u16(p+2)<<16); }
    long u32(int p) { return Integer.toUnsignedLong(i32(p)); }
    int index(int p) {
        int n=i32(p);
        check(n>=0);
        return n;
    }
    int be16(int p) { return (u8(p)<<8)|u8(p+1); }
    boolean magic(int p,String signature) {
        if (p<0 || p>b.length-signature.length()) return false;
        for(int i=0;i<signature.length();i++) if((b[p+i]&255)!=signature.charAt(i)) return false;
        return true;
    }
    String ascii(int p,int n) {
        return new String(b,span(p,n),n,StandardCharsets.ISO_8859_1);
    }
    String utf8(int p,int n) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b,span(p,n),n)).toString();
        } catch(CharacterCodingException invalid) { throw new Bad("INVALID_STRUCTURE"); }
    }
    String modifiedUtf8(int p,int length) {
        check(length>=0 && length<=3*512);
        byte[] copy=new byte[length+2];
        copy[0]=(byte)(length>>8);
        copy[1]=(byte)length;
        System.arraycopy(b,span(p,length),copy,2,length);
        try(var source=new DataInputStream(new ByteArrayInputStream(copy))) {
            return source.readUTF();
        } catch(IOException invalid) { throw new Bad("INVALID_STRUCTURE"); }
    }
    String cstring(int p,int end) {
        span(p,1);
        int q=p;
        while(q<end && q<b.length && q-p<=512 && b[q]!=0) q++;
        if(q-p>512) throw new Bad("FIELD_OMITTED");
        if(q==b.length && q<end) throw new Bad("OUT_OF_WINDOW");
        check(q<end && q<b.length);
        return utf8(p,q-p);
    }

    void mark(String detected,String group) { format=detected; category=group; }
    Detection done() { return result(partial ? "PARTIAL" : "STRUCTURE"); }
    Detection result(String support) { return new Detection(format,category,support,cpu); }
    void add(String kind,String key,String value,int p,int bytes,String encoding,String context,String status) {
        cancel();
        if (value==null || value.isBlank()) return;
        if (--budget<0) throw new Bad("FACT_LIMIT");
        if (value.length()>512 || PRIVATE.matcher(value).find()) {
            if (!partial) warning("FIELD_OMITTED");
            return;
        }
        if(!sink.add(new Fact(kind,key,value,path,p,bytes,encoding,context,status))) throw new Stop();
    }
    void meta(String key,Object value,int p,int bytes) {
        if(value!=null) add("METADATA",key,value.toString(),p,bytes,"STRUCTURED",format,"CONFIRMED");
    }
    void symbol(String kind,String key,String value,int p,int bytes) {
        add(kind,key,value,p,bytes,"STRUCTURED",format,"CONFIRMED");
    }
    void literal(String key,String value,int p,int bytes,String encoding) {
        add("STRING",key,value,p,bytes,encoding,format,"CONFIRMED");
    }
    void warning(String code) {
        partial=true;
        if (!sink.add(new Fact("WARNING",code,format,path,-1,0,"STRUCTURED",format,"UNKNOWN"))) throw new Stop();
    }
    Detection issue(String code) {
        try { warning(code); } catch (Stop ignored) { /* owner enforces the global budget */ }
        return result("PARTIAL");
    }
}
