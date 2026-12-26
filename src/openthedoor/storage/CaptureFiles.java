package openthedoor.storage;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.security.*;
import java.util.concurrent.CancellationException;
import java.util.function.*;

final class CaptureFiles {
    private CaptureFiles(){}
    static Path input(Path source)throws IOException{
        Path path=source.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(path);
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("MISSING");
        if(Files.size(path)>(1L<<40))throw new IOException("LIMIT");
        return path;
    }
    static String digest(Path path,BooleanSupplier stop,LongConsumer progress)throws IOException{
        try{
            var hash=MessageDigest.getInstance("SHA-256");
            long read=0,total=Files.size(path);
            byte[] buffer=new byte[131072];
            try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
                for(int n;(n=in.read(buffer))!=-1;){
                    if(stop.getAsBoolean())throw new CancellationException();
                    read+=n;
                    if(read>total)throw new IOException("CHANGED");
                    hash.update(buffer,0,n);progress.accept(read);
                }
            }
            if(read!=total)throw new IOException("CHANGED");
            return HexFormat.of().formatHex(hash.digest());
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
}
