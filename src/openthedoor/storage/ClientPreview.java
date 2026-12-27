package openthedoor.storage;

import openthedoor.scan.ScanLimits;
import openthedoor.scan.UniversalAnalyzer;
import openthedoor.scan.formats.Formats;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Bounded hints only. The real analyzer validates and hashes the input after user confirmation. */
final class ClientPreview {
    private ClientPreview() {}

    private static Path local(Path file) throws IOException {
        var path=file.toAbsolutePath().normalize();
        try { WorkspaceFiles.rejectLinks(path); }
        catch(IllegalArgumentException ex) { throw new IOException("UNSAFE",ex); }
        return path;
    }

    private static final List<String> SUFFIXES=List.of("exe","apk","xapk","apkm","apks","aab","jar","air",
            "swf","zip","obb","elf","dll","so","dex","class","pck","json","xml","ini","properties","yaml","yml","txt");

    private static int rank(Path file) {
        String name=file.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot=name.lastIndexOf('.');
        if(dot<=0 || name.startsWith("unins") || name.startsWith("setup.") || name.contains("crashhandler")) return -1;
        return SUFFIXES.indexOf(name.substring(dot+1));
    }

    static List<Path> suggest(Path directory) throws IOException {
        var results=new ArrayList<Path>();
        try(var stream=Files.newDirectoryStream(local(directory))) {
            int visited=0;
            for(var file:stream) {
                UniversalAnalyzer.checkpoint();
                if(++visited>2048) break;
                if(rank(file)>=0 && WorkspaceFiles.readableArtifact(file)) results.add(file);
            }
        }
        return results.stream().sorted(Comparator.comparingInt(ClientPreview::rank).thenComparing(Path::compareTo))
                .limit(12).toList();
    }

    static GuidedInvestigation.Preview read(Path file) throws IOException {
        Path path=local(file);
        if(Files.isDirectory(path,NOFOLLOW_LINKS)) throw new IOException("DIRECTORY");
        if(!Files.isRegularFile(path,NOFOLLOW_LINKS)) throw new IOException("UNSAFE");
        try(var channel=FileChannel.open(path,StandardOpenOption.READ,NOFOLLOW_LINKS)) {
            long size=channel.size();
            if(size==0) throw new IOException("EMPTY");
            if(size>ScanLimits.DEFAULT.maxTotalBytes()) throw new IOException("SIZE");
            var prefix=block(channel,0,(int)Math.min(size,65536));
            List<String> children=prefix.remaining()>=4 && prefix.getInt(0)==0x04034b50?
                    directory(channel,size):List.of();
            var detection=new Formats().inspect("@",prefix.array(),size,children,f->true);
            String format=detection.format();
            String platform=detection.support().equals("PARTIAL")?"":GuidedInvestigation.platform(format);
            return new GuidedInvestigation.Preview(path.getFileName().toString(),size,format,platform);
        }
    }

    private static ByteBuffer block(FileChannel channel,long offset,int count) throws IOException {
        var bytes=ByteBuffer.allocate(count).order(ByteOrder.LITTLE_ENDIAN);
        channel.position(offset);
        while(bytes.hasRemaining()) {
            UniversalAnalyzer.checkpoint();
            if(channel.read(bytes)<0) throw new EOFException();
        }
        return bytes.flip();
    }

    private static int u16(ByteBuffer bytes,int index) { return Short.toUnsignedInt(bytes.getShort(index)); }

    // Read names only, never extract or follow member paths. Unsupported layouts stay generic ZIP.
    private static List<String> directory(FileChannel channel,long size) throws IOException {
        int n=(int)Math.min(size,65535+22);
        var tail=block(channel,size-n,n);
        for(int p=n-22;p>=0;p--) {
            if(tail.getInt(p)!=0x06054b50 || u16(tail,p+20)!=n-p-22 || tail.getInt(p+4)!=0) continue;
            int entries=u16(tail,p+10), length=tail.getInt(p+12);
            long start=Integer.toUnsignedLong(tail.getInt(p+16));
            if(entries!=u16(tail,p+8) || entries>ScanLimits.DEFAULT.maxEntries() || length<46*entries ||
                    length>4*1024*1024 || start+length!=size-n+p) return List.of();
            var bytes=block(channel,start,length);
            var names=new ArrayList<String>(entries);
            int i=0;
            for(int j=0;j<entries;j++) {
                UniversalAnalyzer.checkpoint();
                if(i+46>length || bytes.getInt(i)!=0x02014b50) return List.of();
                int count=u16(bytes,i+28);
                int next=i+46+count+u16(bytes,i+30)+u16(bytes,i+32);
                if(next>length || count>4096) return List.of();
                names.add(new String(bytes.array(),i+46,count,StandardCharsets.UTF_8));
                i=next;
            }
            return i==length?names:List.of();
        }
        return List.of();
    }
}
