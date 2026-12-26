package openthedoor.inspection.stream;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import static java.nio.file.StandardOpenOption.*;

/** Append-only private spill file with bounded tail reads for recent overlaps. */
final class ScratchFile implements AutoCloseable {
    private static final int BUFFER=64*1024;
    private final Path path;
    private final FileChannel channel;
    private final byte[] pending=new byte[BUFFER];
    private int used;
    private long written;

    ScratchFile(Path directory)throws IOException{
        if(!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS))throw new IOException("STREAM_DIRECTORY");
        path=Files.createTempFile(directory,".otd-",".stream");
        try{
            channel=FileChannel.open(path,READ,WRITE,DELETE_ON_CLOSE,LinkOption.NOFOLLOW_LINKS);
        }catch(IOException|RuntimeException ex){
            Files.deleteIfExists(path);
            throw ex;
        }
    }

    long size(){return written+used;}

    long append(byte[] source,int offset,int length)throws IOException{
        long position=size();
        while(length>0){
            int n=Math.min(length,BUFFER-used);
            System.arraycopy(source,offset,pending,used,n);
            used+=n;length-=n;offset+=n;
            if(used==BUFFER)flush();
        }
        return position;
    }

    void flush()throws IOException{
        var data=ByteBuffer.wrap(pending,0,used);
        while(data.hasRemaining())written+=channel.write(data,written);
        used=0;
    }

    void read(long from,byte[] target,int offset,int length)throws IOException{
        if(from<0 || from>size()-length)throw new EOFException("STREAM_INDEX");
        if(from<written){
            int count=(int)Math.min(written-from,length);
            var data=ByteBuffer.wrap(target,offset,count);
            while(data.hasRemaining()){
                int n=channel.read(data,from);
                if(n<0)throw new EOFException("STREAM_FILE");
                from+=n;length-=n;offset+=n;
            }
        }
        if(length>0)System.arraycopy(pending,(int)(from-written),target,offset,length);
    }

    @Override public void close()throws IOException{
        try{channel.close();}finally{Files.deleteIfExists(path);}
    }
}
