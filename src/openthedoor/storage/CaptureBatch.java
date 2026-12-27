package openthedoor.storage;

import java.io.*;
import java.util.*;
import java.sql.*;
import openthedoor.capture.ProjectWrite;
import openthedoor.discovery.Wire;
import openthedoor.discovery.Wire.*;
import openthedoor.discovery.decode.Decoder;
import openthedoor.discovery.nativecap.WindowsAttribution;
import static openthedoor.storage.Database.*;

/** One worker and connection per capture. No JDBC calls from a passive provider callback. */
final class CaptureBatch implements Wire.Sink,AutoCloseable {
    private final CaptureJob job;
    private final long skip,key;
    private final Connection db;
    private final PreparedStatement links,packets,flows,dns,tls,process,issues,stats,names,identity;
    private final FlowTracker tracker=new FlowTracker();
    private final WindowsAttribution owners;
    private final Map<WindowsAttribution.Match,String> relations=new IdentityHashMap<>();
    private final Set<String> seenAddresses=new HashSet<>(),seenNames=new HashSet<>();
    private long seq,segmentBytes,pendingBytes,started=System.nanoTime(),quota;
    private int count,operations,shortFrames,part=1;
    private Long first,last;
    private boolean failed;
    private final boolean live;
    CaptureBatch(CaptureJob job,long skip)throws SQLException{
        this.job=job;this.skip=skip;key=Long.parseLong(job.id);first=job.first;last=job.last;
        live=job.liveSource();
        owners=job.source.equals("LIVE") && job.options.processes()?new WindowsAttribution():null;
        db=job.data.store.connect(job.data.project);
        try{
            quota=number(db,"SELECT quota_bytes FROM projects");
            links=db.prepareStatement("INSERT OR IGNORE INTO capture_interfaces VALUES(?,?,?,?,?,?,?,?,?,NULL,NULL,NULL)");
            packets=insert("capture_packets",24);
            identity=insert("capture_identity",15);
            flows=db.prepareStatement("""
                    INSERT INTO capture_flows VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(capture,id) DO UPDATE SET app=excluded.app,domain=excluded.domain,
                    first=excluded.first,last=excluded.last,packets=excluded.packets,sent=excluded.sent,
                    received=excluded.received,state=excluded.state,host_seq=excluded.host_seq,dns_seq=excluded.dns_seq""");
            dns=insert("capture_dns",11);tls=insert("capture_tls",9);process=insert("capture_processes",7);
            issues=db.prepareStatement("""
                    INSERT INTO capture_issues VALUES(?,?,?,1)
                    ON CONFLICT(capture,code) DO UPDATE SET count=count+1""");
            stats=db.prepareStatement("UPDATE capture_interfaces SET ticks=?,observed=?,dropped=? WHERE capture=? AND section=? AND iface=?");
            names=db.prepareStatement("INSERT OR IGNORE INTO capture_names VALUES(?,?,?,?)");
        }catch(SQLException e){db.close();throw e;}
    }
    private PreparedStatement insert(String table,int n)throws SQLException{
        return db.prepareStatement("INSERT INTO "+table+" VALUES("+"?,".repeat(n-1)+"?)");
    }
    private void add(PreparedStatement p,Object... values)throws SQLException{
        int i=0;
        for(var value:values){
            if(value instanceof byte[] bytes)p.setBytes(++i,bytes);else p.setObject(++i,value);
        }
        p.addBatch();operations++;
    }
    public void format(String value){job.format=value;}
    public void link(Link l)throws IOException{
        try{
            add(links,key,l.section(),l.index(),l.type(),l.snaplen(),l.resolution(),l.offset(),l.name(),l.description());
            if(operations>=1024 || live)flush();
        }catch(SQLException e){throw new IOException(e);}
    }
    public void name(Name n)throws IOException{
        try{
            add(names,key,n.section(),n.address(),n.domain());
            if(operations>=2048)flush();
        }catch(SQLException e){throw new IOException(e);}
    }
    public void stats(Stats value)throws IOException{
        try{
            var link=value.link();
            add(stats,value.ticks(),value.received(),value.dropped(),key,link.section(),link.index());
            if(operations>=2048)flush();
        }catch(SQLException e){throw new IOException(e);}
    }
    public void warning(String code)throws IOException{
        try{
            job.warnings++;
            add(issues,key,code,seq);
            if(operations>=2048)flush();
        }catch(SQLException e){throw new IOException(e);}
    }
    public void packet(Packet packet)throws IOException{
        int size=packet.bytes().length;
        Link link=packet.link();
        seq++;
        if(segmentBytes>0 && segmentBytes+size>job.options.partBytes()){
            if(seq>skip)flush();
            part++;segmentBytes=0;
        }
        segmentBytes+=size;
        if(!live && seq>skip){job.delivered++;job.accepted++;}
        Long at=Wire.millis(link,packet.ticks());
        var row=Decoder.decode(link.type(),packet.bytes(),packet.original());
        String vlan=Decoder.vlan(link.type(),packet.bytes());
        var tracked=tracker.accept(link,row,vlan,seq,at,size);
        if(seq<=skip){
            tracker.changed.clear();
            if(!row.issue().isEmpty())warning(row.issue());
            return;
        }
        try{
            if(at!=null){if(first==null || at<first)first=at;if(last==null || at>last)last=at;}
            if(size<packet.original())shortFrames++;
            add(packets,key,seq,link.section(),link.index(),packet.ticks(),at,packet.original(),size,packet.dataOffset(),
                    part,tracked.flow(),row.network(),row.transport(),row.source(),row.sourcePort(),row.destination(),
                    row.destinationPort(),row.flags(),row.application(),row.status(),row.issue(),vlan,tracked.visible(),
                    job.options.keepBytes()?packet.bytes():null);
            if(!row.issue().isEmpty()){job.warnings++;add(issues,key,row.issue(),seq);}
            if(tracked.flow()>0 && seenAddresses.size()<65536)seenAddresses.add(tracker.changed.get(tracked.flow()).dst());
            if(!tracked.visible().isEmpty() && seenNames.size()<65536)seenNames.add(tracked.visible());
            int n=0;
            for(var item:row.dns()){
                add(dns,key,seq,n++,item.name(),item.type(),item.value(),item.ttl(),item.response()?1:0,item.rcode(),tracked.request(),item.id());
                if(!item.name().isBlank() && seenNames.size()<65536)seenNames.add(item.name());
            }
            if(row.tls()!=null){
                var t=row.tls();
                add(tls,key,seq,t.kind(),t.offered(),t.negotiated(),t.sni(),t.alpn(),t.ech()?1:0,row.encryptedDnsHint());
            }
            var app=job.source.equals("FILE")?ApplicationEvidence.fromPacket(packet,null):packet.identity();
            if(owners!=null && tracked.flow()>0 && at!=null){
                var owner=owners.lookup(row.transport(),row.source(),row.sourcePort(),row.destination(),row.destinationPort(),at);
                if(owner.isPresent()){
                    var m=owner.get();
                    add(process,key,seq,m.at(),m.pid(),m.name(),m.source(),m.confidence());
                    if(relations.size()>=32)relations.clear();
                    app=ApplicationEvidence.windows(m,relations.computeIfAbsent(m,
                            sample->WindowsAttribution.relation(sample,job.selectedExecutable)));
                }
            }
            if(!app.origin().equals("UNKNOWN"))
                add(identity,key,seq,app.device(),app.display(),app.packageName(),app.uid(),app.process(),app.pid(),
                        app.instance(),app.origin(),app.confidence(),app.at(),app.side(),app.group(),app.version());
            pendingBytes+=size;count++;
            if(count>=2048 || pendingBytes>=4L<<20 || operations>=4096)flush();
            else flushIfDue();
        }catch(SQLException e){failed=true;throw new IOException(e);}
    }
    void flushIfDue()throws IOException{
        if(live && operations>0 && System.nanoTime()-started>=250000000)flush();
    }
    void flush()throws IOException{
        if(failed || operations==0)return;
        try{
            for(var f:tracker.changed.values())add(flows,key,f.id,f.link.section(),f.link.index(),f.src(),f.sport(),
                    f.dst(),f.dport(),f.transport,f.app,f.domain,f.first,f.last,f.packets,f.sent,f.received,f.state,
                    f.hostSeq,f.dnsSeq);
            long next=job.stored+count;
            long total=job.bytes+pendingBytes;
            try(var permit=ProjectWrite.acquire(job.data.project.database())){
                transaction(db,c->{
                    for(var stmt:List.of(links,packets,flows,dns,tls,process,identity,names,issues,stats))stmt.executeBatch();
                    if(execute(c,"""
                            UPDATE captures SET format=?,position=?,stored=?,bytes=?,truncated=?,first=?,last=?,
                            accepted=?,delivered=?,warnings=?,flows=?,destinations=?,domains=?,elapsed=?,observed=?,dropped=?
                            WHERE id=? AND state='ACTIVE'""",job.format,job.position,next,total,job.truncated+shortFrames,first,last,
                            next,next,job.warnings,tracker.flows,seenAddresses.size(),seenNames.size(),job.progress().elapsed(),
                            job.observed,job.dropped,key)!=1)throw new SQLException("INACTIVE");
                    CaptureDiagnostics.save(c,job);
                    if(quota!=0 && number(c,"""
                            SELECT (page_count-freelist_count)*page_size
                            FROM pragma_page_count,pragma_freelist_count,pragma_page_size""")>quota)
                        throw new SQLException("Quota exceeded","QUOTA");
                    return null;
                });
            }
            job.stored=next;job.bytes=total;job.truncated+=shortFrames;job.first=first;job.last=last;
            job.flows=tracker.flows;job.destinations=seenAddresses.size();job.domains=seenNames.size();
            tracker.changed.clear();
            count=operations=shortFrames=0;pendingBytes=0;started=System.nanoTime();
        }catch(SQLException e){failed=true;throw new IOException(e);}
    }
    public void close()throws SQLException{db.close();}
}
