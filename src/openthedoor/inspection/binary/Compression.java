package openthedoor.inspection.binary;

import java.io.ByteArrayOutputStream;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Single bounded stream. A raw DEFLATE interpretation always requires an explicit hint. */
final class Compression {
    private static final int RATIO=128;
    private static final long TIME_NANOS=1_000_000_000L;
    private Compression(){}
    static String signature(byte[] b){
        if(b.length<2)return "UNKNOWN";
        int a=b[0]&255,c=b[1]&255;
        if(a==31 && c==139)return "GZIP";
        if((a&15)==8 && a<128 && (a*256+c)%31==0)return "ZLIB";
        if(b.length>=4 && a==4 && c==34 && b[2]==77 && b[3]==24)return "LZ4";
        if(b.length>=4 && a==40 && c==181 && b[2]==47 && b[3]==-3)return "ZSTANDARD";
        return "UNKNOWN";
    }
    private static Inflation error(String kind,String status,String issue){
        return new Inflation(kind,status,issue,new byte[0]);
    }

    static Inflation inflate(byte[] b,String kind,int depth,BooleanSupplier cancel){
        check(cancel);
        long start=System.nanoTime();
        if(depth<0 || depth>=2)return error(kind,"UNSUPPORTED","DEPTH_LIMIT");
        if(kind.equals("AUTO"))kind=signature(b);
        boolean gzip=kind.equals("GZIP"),raw=kind.equals("DEFLATE");
        if(kind.equals("UNKNOWN"))return error(kind,b.length<2?"INSUFFICIENT":"UNKNOWN","NO_SIGNATURE");
        if(!gzip && !raw && !kind.equals("ZLIB"))return error(kind,"UNSUPPORTED","CODEC");
        if(b.length<2)return error(kind,"INSUFFICIENT","HEADER");
        if(!raw && !kind.equals(signature(b)))return error(kind,"INVALID","HEADER");
        int begin=0;
        if(gzip){
            begin=gzipHeader(b);
            if(begin==-1)return error(kind,"PARTIAL","HEADER");
            if(begin==-2)return error(kind,"INVALID","HEADER");
        }
        var inflater=new Inflater(gzip || raw);
        var out=new ByteArrayOutputStream(8192);
        try{
            inflater.setInput(b,begin,b.length-begin);
            var buffer=new byte[8192];
            while(!inflater.finished()){
                check(cancel);
                if(System.nanoTime()-start>TIME_NANOS)return error(kind,"UNSUPPORTED","TIME_LIMIT");
                int n=inflater.inflate(buffer);
                if(n==0 && !inflater.finished()){
                    if(inflater.needsDictionary())return error(kind,"UNSUPPORTED","DICTIONARY");
                    if(inflater.needsInput())return error(kind,"PARTIAL","END_MISSING");
                    return error(kind,"INVALID","STALLED");
                }
                if(n>MAX_BYTES-out.size())return error(kind,"UNSUPPORTED","OUTPUT_LIMIT");
                if(n+out.size()>RATIO*inflater.getBytesRead())return error(kind,"UNSUPPORTED","RATIO_LIMIT");
                out.write(buffer,0,n);
            }
            int next=b.length-inflater.getRemaining();
            var bytes=out.toByteArray();
            if(gzip){
                if(next>b.length-8)return error(kind,"PARTIAL","TRAILER");
                var crc=new CRC32();crc.update(bytes);
                if((int)crc.getValue()!=le32(b,next) || le32(b,next+4)!=bytes.length)
                    return error(kind,"INVALID","TRAILER");
                next+=8;
            }
            if(next!=b.length)return error(kind,"UNSUPPORTED","TRAILING_DATA");
            return new Inflation(kind,"VALID","",bytes);
        }catch(DataFormatException malformed){
            return error(kind,"INVALID","COMPRESSED_DATA");
        }finally{inflater.end();}
    }

    private static int le16(byte[] b,int at){return (b[at]&255)|((b[at+1]&255)<<8);}
    private static int le32(byte[] b,int at){return le16(b,at)|(le16(b,at+2)<<16);}

    // Return a data offset, -1 for a short header, -2 for invalid metadata.
    private static int gzipHeader(byte[] b){
        if(b.length<10)return -1;
        int flags=b[3]&255;
        if(b[2]!=8 || (flags&224)!=0)return -2;
        int p=10;
        if((flags&4)!=0){
            if(p>b.length-2)return -1;
            p+=2+le16(b,p);
            if(p>b.length)return -1;
        }
        for(int flag=8;flag<=16;flag*=2){
            if((flags&flag)==0)continue;
            while(p<b.length && b[p]!=0)p++;
            if(p==b.length)return -1;
            p++;
        }
        if((flags&2)!=0){
            if(p>b.length-2)return -1;
            var crc=new CRC32();crc.update(b,0,p);
            if((crc.getValue()&65535)!=le16(b,p))return -2;
            p+=2;
        }
        return p;
    }
}
