package openthedoor.storage;

import java.util.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.security.*;
import java.sql.*;
import java.util.concurrent.CancellationException;
import static openthedoor.storage.Database.*;
import java.util.function.*;
import openthedoor.inspection.stream.*;

public final class InspectionService {
    public record Source(boolean capture,String id){
        public Source{if(id==null||id.isBlank()||id.length()>80)throw new IllegalArgumentException("SOURCE");}
    }
    public record Entry(Source source,long seq,Long at,long flow,boolean reverse,String transport,String protocol,
                        String kind,int size,String format,String status,String confidence,boolean available){}
    public record Listing(Source source,String title,String state,long count){}
    public record Slice(Source source,long seq,long flow,boolean reverse,boolean stream,long offset,int length){
        public Slice{
            Objects.requireNonNull(source);
            if(seq<0||flow<0||offset<0||length<0||length>1048576||offset>Long.MAX_VALUE-length
                    ||(stream?flow==0||seq!=0:seq==0))throw new IllegalArgumentException("RANGE");
        }
    }
    final ProjectStore store;
    final Project project;
    public InspectionService(ProjectStore store,Project project){this.store=store;this.project=project;}
    static final com.google.gson.Gson JSON=new com.google.gson.Gson();

    static final String VERSION="tcp/1.0";
    static final String CAPTURE="""
            SELECT p.seq,p.at,p.flow,CASE WHEN f.id IS NOT NULL AND (p.src<>f.src OR p.sport<>f.sport) THEN 1 ELSE 0 END,
            p.transport,coalesce(nullif(p.app,''),f.app,''),'FRAME',p.size,p.network,p.status,
            CASE WHEN p.app<>'' THEN 'OBSERVED' ELSE 'UNKNOWN' END,
            c.keep_bytes OR (c.source='FILE' AND length(c.digest)=64 AND c.issue<>'CHANGED')
            FROM capture_packets p JOIN captures c ON p.capture=c.id
            LEFT JOIN capture_flows f ON f.capture=p.capture AND f.id=p.flow WHERE p.capture=?""";
    static final String LISTENER="""
            SELECT p.seq,p.at,p.connection_id,p.direction IN ('SERVER_TO_CLIENT','HTTP_RESPONSE'),
            coalesce(l.transport,CASE WHEN s.mode LIKE 'tcp-%' THEN 'TCP' WHEN s.mode LIKE 'http-%' THEN 'HTTP' ELSE 'UNKNOWN' END),
            coalesce(d.format,''),p.kind,p.size,coalesce(d.format,'UNKNOWN'),
            CASE WHEN p.payload IS NULL THEN 'UNAVAILABLE' ELSE 'OBSERVED' END,
            coalesce(d.confidence,'UNKNOWN'),p.payload IS NOT NULL
            FROM network_events p JOIN sessions s ON p.session_id=s.id
            LEFT JOIN listener_sessions l ON l.session_id=p.session_id
            LEFT JOIN event_details d ON d.session_id=p.session_id AND d.seq=p.seq WHERE p.session_id=?""";
    public List<Listing> sources(){
        return store.query(project,db->rows(db,"""
            SELECT 1,id,name,state,stored,started FROM captures
            UNION ALL SELECT 0,id,name,status,recorded,started_at FROM sessions
            ORDER BY 6 DESC LIMIT 1000""",
            r->new Listing(new Source(r.getBoolean(1),r.getString(2)),r.getString(3),r.getString(4),r.getLong(5))));
    }
    static Entry map(Source source,ResultSet r)throws SQLException{
        return new Entry(source,r.getLong(1),r.getObject(2)==null?null:r.getLong(2),r.getLong(3),
            r.getBoolean(4),r.getString(5),r.getString(6),r.getString(7),r.getInt(8),
            r.getString(9),r.getString(10),r.getString(11),r.getBoolean(12));
    }
    public List<Entry> page(Source s,long flow,long afterSeq,int limit){
        if(limit<1||limit>1000||flow<0||afterSeq<0)throw new IllegalArgumentException("LIMIT");
        String clause=flow==0?"":s.capture?" AND p.flow=?":" AND p.connection_id=?";
        String sql=(s.capture?CAPTURE:LISTENER)+clause+" AND p.seq>? ORDER BY p.seq LIMIT ?";
        return store.query(project,db->rows(db,sql,r->map(s,r),flow==0?
                new Object[]{s.id,afterSeq,limit}:new Object[]{s.id,flow,afterSeq,limit}));
    }
    public Entry entry(Source s,long seq){
        return store.query(project,db->one(db,(s.capture?CAPTURE:LISTENER)+" AND p.seq=?",r->map(s,r),s.id,seq));
    }

    /** One verified external reader per transaction. All paths originate in the project reference. */
    static final class Bytes implements AutoCloseable {
        private final FileChannel channel;
        private final Path file;
        private final String hash;
        private final BooleanSupplier cancel;
        Bytes(Connection db,Source s,BooleanSupplier cancel)throws IOException,SQLException{
            this.cancel=cancel;
            if(!s.capture){channel=null;file=null;hash="";return;}
            try(var q=prepare(db,"SELECT source,keep_bytes,path,digest,issue FROM captures WHERE id=?",s.id);
                var r=q.executeQuery()){
                if(!r.next())throw new IOException("MISSING");
                if(r.getBoolean(2)){channel=null;file=null;hash="";return;}
                if(!"FILE".equals(r.getString(1)))throw new IOException("NO_BYTES");
                if("CHANGED".equals(r.getString(5)))throw new IOException("CHANGED");
                file=CaptureFiles.input(Path.of(r.getString(3)));
                hash=r.getString(4);
                verify();
                channel=FileChannel.open(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
            }
        }
        void verify()throws IOException{
            if(file!=null && !hash.equals(CaptureFiles.digest(file,cancel,n->{})))throw new IOException("CHANGED");
        }
        byte[] part(ResultSet r,int size)throws IOException,SQLException{
            if(size<0||size>1048576)throw new IOException("SIZE");
            if(channel==null){
                byte[] b=r.getBytes("body");
                if(b==null || b.length!=size)throw new IOException("NO_BYTES");
                return b;
            }
            long pos=r.getLong("position");
            if(pos<0||pos>channel.size()-size)throw new IOException("POSITION");
            var buffer=ByteBuffer.allocate(size);
            if(channel.position()!=pos)channel.position(pos);
            while(buffer.hasRemaining())if(channel.read(buffer)<0)throw new EOFException();
            return buffer.array();
        }
        public void close()throws IOException{if(channel!=null)channel.close();}
    }
    private static final String FRAME="""
            SELECT p.seq,p.at,p.size,p.original,p.position,p.body,i.link,
                (p.src<>f.src OR p.sport<>f.sport) rev,p.section,p.iface,p.vlan
            FROM capture_packets p JOIN capture_interfaces i USING(capture,section,iface)
            LEFT JOIN capture_flows f ON p.capture=f.capture AND p.flow=f.id
            WHERE p.capture=?""";
    public record Raw(int link,int original,byte[] content){}
    public Raw frameBytes(Entry e)throws Exception{
        if(!e.source.capture)throw new IllegalArgumentException("NOT_FRAME");
        try(var db=store.connect(project);var input=new Bytes(db,e.source,()->false);
            var q=prepare(db,FRAME+" AND p.seq=?",e.source.id,e.seq);var row=q.executeQuery()){
            if(!row.next())throw new IOException("MISSING");
            var bytes=input.part(row,row.getInt("size"));
            input.verify();
            return new Raw(row.getInt("link"),row.getInt("original"),bytes);
        }
    }
    public Frames.Frame frame(Entry e)throws Exception{
        var f=frameBytes(e);
        return Frames.parse(f.link,f.content,f.original);
    }
    public byte[] read(Entry e,long offset,int max)throws Exception{
        if(offset<0||offset>Integer.MAX_VALUE||max<0||max>1048576)throw new IllegalArgumentException("LIMIT");
        if(e.source.capture){
            var bytes=frameBytes(e).content;
            int from=(int)Math.min(offset,bytes.length);
            return Arrays.copyOfRange(bytes,from,Math.min(bytes.length,from+max));
        }
        try(var db=store.connect(project);
            var q=prepare(db,"SELECT substr(payload,?,?) FROM network_events WHERE session_id=? AND seq=?",
                    offset+1,max,e.source.id,e.seq);var r=q.executeQuery()){
            if(!r.next())throw new IOException("MISSING");
            byte[] b=r.getBytes(1);
            if(b==null)throw new IOException("NO_BYTES");
            return b;
        }
    }

    public Source demo()throws IOException{
        var data=new DiscoveryStore(store,project);
        var p=data.start("DEMO",null,"INSPECT","",openthedoor.discovery.Discovery.Options.file(true),"").await();
        if(!Set.of("COMPLETE","PARTIAL").contains(p.state())||p.stored()!=18||p.incomplete()+p.rejected()!=0)throw new IOException("DEMO_"+p.issue());
        return new Source(true,p.id());
    }

    static void check(BooleanSupplier stop){
        if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new CancellationException();
    }

    public TcpAssembler follow(Source source,long flow,BooleanSupplier cancelled,LongConsumer progress)throws Exception{
        if(flow<=0)throw new IllegalArgumentException("FLOW");
        check(cancelled);
        var engine=new TcpAssembler(store.root(),cancelled);
        boolean success=false;
        try{
            long first=0,last=0,n=0;
            long started;
            try(var db=store.connect(project)){
                db.setAutoCommit(false);
                String status=one(db,source.capture?"SELECT state FROM captures WHERE id=?":"SELECT status FROM sessions WHERE id=?",
                        r->r.getString(1),source.id);
                if(status.equals("ACTIVE"))throw new IOException("ACTIVE");
                started=source.capture?number(db,"SELECT started FROM captures WHERE id=?",source.id):0;
                boolean losses=number(db,source.capture?
                        "SELECT incomplete+rejected+coalesce(dropped,0) FROM captures WHERE id=?":
                        "SELECT incomplete+rejected FROM sessions WHERE id=?",source.id)>0;
                if(source.capture){
                    if(number(db,"SELECT count(*) FROM capture_flows WHERE capture=? AND id=? AND transport='TCP'",
                            source.id,flow)!=1)throw new IOException("NOT_TCP");
                    boolean fragments=number(db,"""
                        SELECT EXISTS(SELECT 1 FROM capture_packets x JOIN capture_flows f
                            ON x.capture=f.capture AND x.section=f.section AND x.iface=f.iface
                            JOIN capture_packets head ON f.capture=head.capture AND f.id=head.seq AND head.vlan=x.vlan
                            WHERE x.capture=? AND f.id=? AND x.issue='IP_FRAGMENT'
                            AND ((x.src=f.src AND x.dst=f.dst) OR (x.src=f.dst AND x.dst=f.src)))""",source.id,flow)>0;
                    if(losses||fragments||Set.of("INTERRUPTED","CANCELLED","ERROR").contains(status)){
                        engine.incomplete(false,fragments);engine.incomplete(true,fragments);
                    }
                    try(var input=new Bytes(db,source,cancelled);
                        var stmt=prepare(db,FRAME+" AND p.flow=? ORDER BY p.seq",source.id,flow);
                        var r=stmt.executeQuery()){
                        int section=-1,iface=-1;
                        String vlan=null;
                        while(r.next()){
                            check(cancelled);
                            if(n==0){section=r.getInt("section");iface=r.getInt("iface");vlan=r.getString("vlan");}
                            if(section!=r.getInt("section")||iface!=r.getInt("iface")||!Objects.equals(vlan,r.getString("vlan")))
                                throw new IOException("OBSERVATION_POINT");
                            byte[] b=input.part(r,r.getInt("size"));
                            var frame=Frames.parse(r.getInt("link"),b,r.getInt("original"));
                            last=r.getLong("seq");if(n==0)first=last;
                            engine.add(last,r.getObject("at")==null?null:r.getLong("at"),r.getBoolean("rev"),frame,b);
                            if((++n&511)==0)progress.accept(n);
                        }
                        input.verify();
                    }
                }else{
                    // A missing event has unknown length and direction. Concatenation would fabricate adjacency.
                    if(losses || !status.equals("COMPLETE"))throw new IOException("INCOMPLETE_LISTENER");
                    try(var stmt=prepare(db,"""
                            SELECT e.seq,e.at,e.direction,e.size,e.payload
                            FROM network_events e JOIN sessions s ON s.id=e.session_id
                            WHERE e.session_id=? AND e.connection_id=? AND s.mode IN ('tcp-listen','tcp-proxy')
                            ORDER BY e.seq""",source.id,flow);var r=stmt.executeQuery()){
                        while(r.next()){
                            check(cancelled);
                            String d=r.getString(3);
                            if(!Set.of("CLIENT_TO_SERVER","SERVER_TO_CLIENT").contains(d))throw new IOException("DIRECTION");
                            int size=r.getInt(4);
                            if(size<0||size>16*1024*1024)throw new IOException("SIZE");
                            last=r.getLong(1);if(n==0)first=last;
                            engine.addRead(last,r.getLong(2),d.equals("SERVER_TO_CLIENT"),r.getBytes(5),size);
                            if((++n&511)==0)progress.accept(n);
                        }
                    }
                }
                db.rollback();
            }
            if(n==0)throw new IOException("NOT_TCP");
            engine.finish();
            progress.accept(n);check(cancelled);
            persist(source,flow,engine,first,last,started);
            success=true;return engine;
        }finally{if(!success)engine.close();}
    }

    private void persist(Source source,long flow,TcpAssembler engine,long first,long last,long started)throws IOException{
        var a=engine.ranges(false,0,4096);var b=engine.ranges(true,0,4096);
        String[] index={JSON.toJson(a),JSON.toJson(b)};
        store.write(project,db->{
            ensure(db,source);
            if(source.capture&&number(db,"SELECT count(*) FROM captures WHERE id=? AND started=? AND state<>'ACTIVE'",
                    source.id,started)!=1)throw new SQLException("STALE");
            for(boolean reverse:List.of(false,true)){
                var s=engine.summary(reverse);
                var spans=reverse?b:a;
                boolean partial=!spans.isEmpty() && spans.getLast().offset()+spans.getLast().length()<s.length();
                execute(db,"INSERT OR REPLACE INTO inspected_streams VALUES("+"?,".repeat(24)+"?)",
                        source.capture?1:0,source.id,flow,reverse?1:0,VERSION,System.currentTimeMillis(),
                        s.state(),s.observed(),s.unique(),s.duplicate(),s.retransmissions(),s.gaps(),s.missing(),
                        s.overlaps(),s.conflicts(),s.length(),s.startKnown()?1:0,s.endKnown()?1:0,s.reset()?1:0,
                        s.fragmented()?1:0,s.segments(),index[reverse?1:0],partial?1:0,first,last);
            }
            return null;
        });
    }
    static void ensure(Connection db,Source s)throws SQLException{
        if(number(db,s.capture?"SELECT count(*) FROM captures WHERE id=?":"SELECT count(*) FROM sessions WHERE id=?",s.id)!=1)
            throw new SQLException("MISSING");
    }
    public void record(Slice range,String format,String status){
        if(!format.matches("[A-Za-z0-9._/-]{1,48}")||!status.matches("[A-Za-z_0-9-]{1,40}"))throw new IllegalArgumentException("CODE");
        store.write(project,db->{
            ensure(db,range.source);
            return execute(db,"INSERT OR REPLACE INTO packet_findings VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                range.source.capture?1:0,range.source.id,range.seq,range.flow,range.reverse?1:0,range.stream?1:0,
                range.offset,range.length,format,status,VERSION,System.currentTimeMillis());
        });
    }
    public byte[] bytes(Slice range,BooleanSupplier cancelled)throws Exception{
        check(cancelled);
        byte[] data;
        if(range.stream){
            try(var engine=follow(range.source,range.flow,cancelled,n->{})){
                data=engine.read(range.reverse,range.offset,range.length);
            }
        }else{
            var e=entry(range.source,range.seq);
            if(e.flow!=range.flow||e.reverse!=range.reverse)throw new IOException("STALE");
            data=read(e,range.offset,range.length);
        }
        check(cancelled);
        if(data.length!=range.length)throw new IOException("GAP");
        return data;
    }
    public static String proof(byte[] bytes){
        try{return VERSION+"-"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
}
