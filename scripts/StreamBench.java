import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import openthedoor.inspection.stream.Frames;
import openthedoor.inspection.stream.TcpAssembler;

/**
 * Deterministic generated Ethernet/IPv4/TCP frames only. No socket or driver.
 * Run with a fresh private directory as the sole argument. SHA-256 reference
 * bytes are generated in logical order before timing the out-of-order assembly.
 */
public final class StreamBench {
    private static final int WIDTH=128,HEADER=54;
    private static final long ORIGIN=0xfffff001L;
    private static void check(boolean value,String what){
        if(!value)throw new AssertionError(what);
    }
    private static long heap(){
        var vm=Runtime.getRuntime();return vm.totalMemory()-vm.freeMemory();
    }
    private static void payload(byte[] b,int at,int index,int stream){
        long x=((long)stream<<32)^(index&0xffffffffL)^0x79407e6bL;
        b[at]=(byte)0xfd;
        for(int i=1;i<WIDTH;i++){
            x=x*6364136223846793005L+1442695040888963407L;
            b[at+i]=(byte)(x>>>51);
        }
    }
    private static short checksum(byte[] bytes,int from,int end,int sum){
        for(int i=from;i<end;i+=2)sum+=((bytes[i]&255)<<8)|(bytes[i+1]&255);
        while(sum>>>16!=0)sum=(sum&65535)+(sum>>>16);
        return (short)~sum;
    }
    static byte[] frame(int stream,int index,int flags){
        int n=(flags&3)==0?WIDTH:0;
        var b=ByteBuffer.allocate(HEADER+n);
        b.putShort((short)0x0200).putInt(2).putShort((short)0x0200).putInt(1);
        b.putShort((short)0x0800).putShort((short)0x4500).putShort((short)(40+n))
                .putShort((short)index).putShort((short)0x4000).put((byte)64).put((byte)6).putShort((short)0)
                .putInt(0xc0000201).putInt(0xc6336402);
        b.putShort((short)(20000+stream)).putShort((short)12345)
                .putInt((int)(ORIGIN+(long)index*WIDTH-((flags&2)!=0?1:0))).putInt(1)
                .putShort((short)(0x5000|flags)).putShort((short)32768).putInt(0);
        if(n>0)payload(b.array(),HEADER,index,stream);
        b.putShort(24,checksum(b.array(),14,34,0));
        b.putShort(50,checksum(b.array(),26,b.capacity(),6+20+n));
        return b.array();
    }
    private static void submit(TcpAssembler a,int stream,int index,int packet,int flags)throws IOException{
        var bytes=frame(stream,index,flags);
        var parsed=Frames.parse(1,bytes,bytes.length);
        check(parsed.seq()>=0 && parsed.declaredLength()==parsed.payloadLength(),"header");
        a.add(packet,(long)packet,false,parsed,bytes);
    }
    static String reference(int n,int stream)throws Exception{
        var digest=MessageDigest.getInstance("SHA-256");
        var data=new byte[WIDTH];
        for(int i=0;i<n;i++){payload(data,0,i,stream);digest.update(data);}
        return HexFormat.of().formatHex(digest.digest());
    }
    static String actual(TcpAssembler a,int n)throws Exception{
        var digest=MessageDigest.getInstance("SHA-256");
        for(long pos=0;pos<(long)n*WIDTH;){
            var bytes=a.read(false,pos,1<<18);
            check(bytes.length>0,"unexpected gap");
            digest.update(bytes);pos+=bytes.length;
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static void run(Path root,int n,int count)throws Exception{
        String[] expected=new String[count];
        for(int k=0;k<count;k++)expected[k]=reference(n,k);
        TcpAssembler[] streams=new TcpAssembler[count];
        long peak=heap(),cache=0;
        try{
            long t=System.nanoTime();
            for(int k=0;k<count;k++){
                streams[k]=new TcpAssembler(root,()->false);
                submit(streams[k],k,0,1,2);
            }
            for(int i=0;i<n;i++){
                // Swap two adjacent payloads every 256 segments. The first pair crosses no handshake.
                int j=(i%256<2 && (i^1)<n)?i^1:i;
                for(int k=0;k<count;k++)submit(streams[k],k,j,i+2,24);
                if(i%128==0)peak=Math.max(peak,heap());
            }
            for(int k=0;k<count;k++){
                var a=streams[k];
                submit(a,k,n,n+2,17);
                a.finish();
                var result=a.summary(false);
                check(result.unique()==(long)n*WIDTH && result.segments()==n+2 &&
                        result.state().equals("CONTIGUOUS") && result.duplicate()==0,"integrity");
                cache+=a.cacheBytes();
            }
            long finish=System.nanoTime();
            peak=Math.max(peak,heap());
            for(int k=0;k<count;k++)check(expected[k].equals(actual(streams[k],n)),"binary digest");
            long verified=System.nanoTime();
            var navigation=new long[256];
            var random=new Random(7);
            for(int i=0;i<navigation.length;i++){
                int k=i%count;
                int at=random.nextInt(n*WIDTH-256);
                long before=System.nanoTime();
                var page=streams[k].read(false,at,256);
                var sources=streams[k].sources(false,at,256,10);
                navigation[i]=System.nanoTime()-before;
                check(page.length==256&&!sources.isEmpty(),"range query");
                var ref=new byte[WIDTH*3];
                for(int j=0;j<3;j++)payload(ref,j*WIDTH,at/WIDTH+j,k);
                check(Arrays.equals(ref,at%WIDTH,at%WIDTH+256,page,0,256),"indexed data");
            }
            Arrays.sort(navigation);
            System.out.printf(Locale.ROOT,"PASS streams=%d payloads_each=%d bytes=%d elapsed_ms=%.2f segments_s=%.2f " +
                    "sampled_heap=%d cache_bytes=%d verify_ms=%.2f nav_p95_ms=%.4f nav_max_ms=%.4f first_sha256=%s%n",
                    count,n,(long)n*count*WIDTH,(finish-t)/1e6,(double)n*count*1e9/(finish-t),
                    peak,cache,(verified-finish)/1e6,navigation[243]/1e6,navigation[255]/1e6,expected[0]);
        }finally{
            for(var a:streams)if(a!=null)a.close();
        }
    }
    public static void main(String[] args)throws Exception{
        check(args.length==1,"Pass a new test directory");
        Path root=Files.createDirectory(Path.of(args[0]));
        System.out.printf("java=%s max_heap=%d%n",Runtime.version(),Runtime.getRuntime().maxMemory());
        run(root,2048,1);
        for(int n:List.of(10000,100000,1000000))run(root,n,1);
        run(root,512,128);
        var cancelled=new AtomicBoolean();
        try(var a=new TcpAssembler(root,cancelled::get)){
            for(int i=0;i<10000;i++)submit(a,0,i,i+1,24);
            long start=System.nanoTime();cancelled.set(true);
            try{submit(a,0,10000,10001,24);throw new AssertionError("Cancellation ignored");}
            catch(CancellationException expected){
                System.out.printf(Locale.ROOT,"PASS cancellation_ms=%.4f%n",(System.nanoTime()-start)/1e6);
            }
        }
        try(var paths=Files.list(root)){check(paths.findAny().isEmpty(),"scratch files left behind");}
        System.out.println("PASS cleanup");
    }
}
