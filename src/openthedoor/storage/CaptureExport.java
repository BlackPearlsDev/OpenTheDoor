package openthedoor.storage;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.sql.*;
import java.util.*;
import com.google.gson.Gson;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.pcap.PcapWriter;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.Database.*;

final class CaptureExport {
    private CaptureExport(){}
    static final class Aliases {
        private final byte[] salt=new byte[32];
        private final MessageDigest hash;
        Aliases(){
            new SecureRandom().nextBytes(salt);
            try{hash=MessageDigest.getInstance("SHA-256");}
            catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        }
        String of(String prefix,String value){
            if(value==null || value.isEmpty())return "";
            hash.update(salt);
            return prefix+"-"+HexFormat.of().formatHex(hash.digest(value.getBytes(UTF_8)),0,10);
        }
    }

    static void write(DiscoveryStore store,String id,Export format,Path file,boolean explicit)throws IOException,SQLException{
        Path target=file.toAbsolutePath().normalize();
        WorkspaceFiles.rejectLinks(target);
        String ext=format==Export.MARKDOWN?".md":"."+format.name().toLowerCase(Locale.ROOT);
        if(!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(ext) || Files.exists(target))
            throw new IOException("OUTPUT");
        var summary=store.summary(id);
        boolean binary=format==Export.PCAP || format==Export.PCAPNG;
        if(binary && (!explicit || !summary.rawAvailable()))throw new IOException("RAW_DISABLED");
        Path tmp=Files.createTempFile(target.getParent(),".otd-",".partial");
        try{
            try(var db=store.store.connect(store.project)){
                db.setAutoCommit(false);
                if(number(db,"SELECT count(*) FROM captures WHERE id=? AND state<>'ACTIVE'",id)!=1)
                    throw new IOException("BUSY");
                if(binary)raw(store,id,summary,db,tmp,format==Export.PCAPNG);
                else report(db,id,summary,format,tmp);
                db.rollback();
            }
            Files.move(tmp,target);
        }finally{Files.deleteIfExists(tmp);}
    }

    private static void report(Connection db,String id,Summary summary,Export format,Path path)throws IOException,SQLException{
        var a=new Aliases();
        var json=new Gson();
        var p=summary.progress();
        var counts=Map.of("packets",p.stored(),"bytes",p.bytes(),"incomplete",p.incomplete(),"rejected",p.rejected(),
                "truncated",p.truncated(),"drops",p.dropped()==null?"UNKNOWN":p.dropped());
        try(var output=Files.newBufferedWriter(path,UTF_8);
            var statement=prepare(db,"SELECT src,dst,transport,app,domain,packets,sent,received FROM capture_flows WHERE capture=? ORDER BY id",id);
            var r=statement.executeQuery()){
            boolean first=true;
            switch(format){
                case JSON -> output.write("{\"summary\":"+json.toJson(counts)+",\"flows\":[");
                case CSV -> output.write("source,destination,transport,application,domain,packets,out_bytes,in_bytes\n");
                case MARKDOWN -> output.write("# Discovery\n\n"+json.toJson(counts)+"\n\n| From | To | Transport | Hint | Name | Packets | Out | In |\n|---|---|---|---|---|---|---|---|\n");
                default -> throw new IOException("FORMAT");
            }
            while(r.next()){
                var row=List.of(a.of("ip",r.getString(1)),a.of("ip",r.getString(2)),
                        ShareArchive.allowed(r.getString(3),"TCP","UDP"),safeApp(r.getString(4)),a.of("domain",r.getString(5)),
                        Long.toString(r.getLong(6)),Long.toString(r.getLong(7)),Long.toString(r.getLong(8)));
                if(format==Export.JSON){
                    if(!first)output.write(",");
                    output.write(json.toJson(Map.of("source",row.get(0),"destination",row.get(1),"transport",row.get(2),
                        "application",row.get(3),"domain",row.get(4),"packets",r.getLong(6),"out_bytes",r.getLong(7),"in_bytes",r.getLong(8))));
                }else if(format==Export.CSV)output.write(String.join(",",row)+"\n");
                else output.write("| "+String.join(" | ",row)+" |\n");
                first=false;
            }
            if(format==Export.JSON)output.write("]}");
        }
    }
    static String safeApp(String s){return ShareArchive.allowed(s,"DNS","HTTP","TLS","WEBSOCKET");}
    private static void extras(Connection db,String id,Map<String,Link> links,int section,PcapWriter out)throws SQLException,IOException{
        try(var stmt=prepare(db,"SELECT iface,ticks,observed,dropped FROM capture_interfaces WHERE capture=? AND section=? AND ticks IS NOT NULL",id,section);
            var r=stmt.executeQuery()){
            while(r.next())out.stats(new Stats(links.get(section+"/"+r.getInt(1)),r.getLong(2),
                    r.getObject(3)==null?null:r.getLong(3),r.getObject(4)==null?null:r.getLong(4)));
        }
        try(var stmt=prepare(db,"SELECT address,name FROM capture_names WHERE capture=? AND section=?",id,section);
            var r=stmt.executeQuery()){
            while(r.next())out.name(new Name(section,r.getString(1),r.getString(2)));
        }
    }
    private static void raw(DiscoveryStore store,String id,Summary summary,Connection db,Path path,boolean ng)throws SQLException,IOException{
        Path input=summary.keepBytes()?null:CaptureFiles.input(store.sourceFile(id));
        if(input!=null && !CaptureFiles.digest(input,()->false,n->{}).equals(summary.sha256()))throw new IOException("CHANGED");
        try(var in=input==null?null:FileChannel.open(input,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
            var out=new PcapWriter(Files.newOutputStream(path),ng)){
            var links=new HashMap<String,Link>();
            for(var link:rows(db,"SELECT * FROM capture_interfaces WHERE capture=? ORDER BY section,iface LIMIT 4097",
                    r->new Link(r.getInt(2),r.getInt(3),r.getInt(4),r.getInt(5),r.getInt(6),r.getLong(7),r.getString(8),r.getString(9)),id)){
                links.put(link.section()+"/"+link.index(),link);
                out.link(link);
            }
            int section=-1;
            long count=0;
            try(var stmt=prepare(db,"SELECT section,iface,ticks,original,size,position,body FROM capture_packets WHERE capture=? ORDER BY seq",id);
                var r=stmt.executeQuery()){
                while(r.next()){
                    int next=r.getInt(1);
                    if(next!=section && ng && section>=0)extras(db,id,links,section,out);
                    section=next;
                    Link link=links.get(section+"/"+r.getInt(2));
                    int size=r.getInt(5);
                    long pos=r.getLong(6);
                    if(size<0 || size>Wire.MAX_PACKET || link==null)throw new IOException("SIZE");
                    byte[] data;
                    if(in!=null){
                        if(pos<0 || pos>summary.progress().total()-size)throw new IOException("POSITION");
                        data=new byte[size];
                        var buf=ByteBuffer.wrap(data);
                        if(in.position()!=pos)in.position(pos);
                        while(buf.hasRemaining())if(in.read(buf)<0)throw new EOFException();
                    }else data=r.getBytes(7);
                    if(data==null || data.length!=size)throw new IOException("SIZE");
                    out.packet(new Packet(link,r.getObject(3)==null?null:r.getLong(3),r.getInt(4),pos,data));
                    count++;
                }
            }
            if(ng && section>=0)extras(db,id,links,section,out);
            if(count!=summary.progress().stored())throw new IOException("COUNT");
        }
        if(input!=null && !CaptureFiles.digest(input,()->false,n->{}).equals(summary.sha256()))throw new IOException("CHANGED");
    }
}
