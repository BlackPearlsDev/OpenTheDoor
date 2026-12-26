package openthedoor.storage;

import java.util.*;
import java.util.function.*;
import java.io.IOException;
import static openthedoor.storage.InspectionService.*;
import static openthedoor.storage.Database.prepare;
import openthedoor.inspection.binary.BinaryTools;

/** A search always has a single source. Stream search is scoped to one flow and direction.
 * Context is private and is never persisted. */
public final class InspectionSearch {
    public record Filter(long flow,Boolean reverse,String transport,String protocol,String format,String status,
                         long min,long max,long from,long until){
        public Filter {
            if(flow<0||min<0||min>max||from>until)throw new IllegalArgumentException("FILTER");
        }
        public static Filter all(){return new Filter(0,null,"","","","",0,Long.MAX_VALUE,Long.MIN_VALUE,Long.MAX_VALUE);}
        boolean match(Entry e){
            return (reverse==null||reverse==e.reverse()) && same(transport,e.transport()) && same(protocol,e.protocol())
                && same(format,e.format()) && same(status,e.status()) && e.size()>=min && e.size()<=max
                && (e.at()==null?from==Long.MIN_VALUE&&until==Long.MAX_VALUE:e.at()>=from && e.at()<=until);
        }
        static boolean same(String required,String code){return required.isBlank()||required.equalsIgnoreCase(code);}
    }
    public record Match(Slice range,String context){}
    public record Result(List<Match> matches,long inspected,long unavailable,boolean limited){}
    private final InspectionService service;
    private final BinaryTools.PatternQuery query;
    private final int limit;
    public InspectionSearch(InspectionService service,String kind,String pattern,int limit){
        if(limit<1||limit>10000)throw new IllegalArgumentException("LIMIT");
        this.service=service;
        this.limit=limit;
        query=BinaryTools.compile(kind,pattern);
    }
    public Result packets(Source s,Filter f,BooleanSupplier cancel,LongConsumer progress)throws Exception{
        var found=new ArrayList<Match>();
        long inspected=0,unavailable=0;
        var cols=s.capture()?",p.body,p.position":",NULL AS body,NULL AS position";
        String clause=f.flow==0?"":s.capture()?" AND p.flow=?":" AND p.connection_id=?";
        String sql=(s.capture()?CAPTURE:LISTENER).replace("\nFROM ",cols+"\nFROM ")+clause+" ORDER BY p.seq";
        try(var db=service.store.connect(service.project)){
            db.setAutoCommit(false);
            try(var in=new Bytes(db,s,cancel);
                var q=prepare(db,sql,f.flow==0?new Object[]{s.id()}:new Object[]{s.id(),f.flow});
                var r=q.executeQuery();
                var part=prepare(db,"SELECT substr(payload,?,?) FROM network_events WHERE session_id=? AND seq=?")){
                while(r.next()){
                    check(cancel);
                    var e=map(s,r);
                    if(!f.match(e))continue;
                    if(!e.available()){unavailable++;continue;}
                    var origin=new Slice(s,e.seq(),e.flow(),e.reverse(),false,0,0);
                    if(s.capture()){
                        byte[] bytes=in.part(r,e.size());
                        scan(origin,0,bytes,bytes.length,found,cancel);
                    }else{
                        for(int i=0;i<e.size()&&found.size()<limit;){
                            int n=Math.min(BinaryTools.MAX_BYTES,e.size()-i);
                            part.setLong(1,i+1L);part.setInt(2,n);part.setString(3,s.id());part.setLong(4,e.seq());
                            try(var row=part.executeQuery()){
                                if(!row.next())throw new IOException("MISSING");
                                byte[] bytes=row.getBytes(1);
                                if(bytes==null||bytes.length!=n)throw new IOException("NO_BYTES");
                                int step=i+n==e.size()?n:n-query.overlap();
                                scan(origin,i,bytes,step,found,cancel);
                                i+=step;
                            }
                        }
                    }
                    if((++inspected&255)==0)progress.accept(inspected);
                    if(found.size()>=limit)break;
                }
                in.verify();
            }
            db.rollback();
        }
        progress.accept(inspected);
        return new Result(List.copyOf(found),inspected,unavailable,found.size()==limit);
    }
    public Result stream(Source s,long flow,boolean reverse,String state,BooleanSupplier cancel,LongConsumer progress)throws Exception{
        var found=new ArrayList<Match>();
        long read=0;
        var origin=new Slice(s,0,flow,reverse,true,0,0);
        try(var engine=service.follow(s,flow,cancel,n->{})){
            var summary=engine.summary(reverse);
            if(!Filter.same(state,summary.state()))return new Result(List.of(),0,0,false);
            for(long at=0;at<summary.length() && found.size()<limit;){
                check(cancel);
                byte[] bytes=engine.read(reverse,at,BinaryTools.MAX_BYTES);
                if(bytes.length==0){
                    var next=engine.ranges(reverse,at,1).getFirst();
                    if(!next.kind().equals("GAP")||next.length()<1)throw new IOException("RANGE");
                    at+=next.length();
                    continue;
                }
                int step=bytes.length;
                long end=at+step;
                if(step==BinaryTools.MAX_BYTES && end<summary.length()
                        && !engine.ranges(reverse,end,1).getFirst().kind().equals("GAP"))step-=query.overlap();
                scan(origin,at,bytes,step,found,cancel);
                at+=step;read+=step;progress.accept(at);
            }
            return new Result(List.copyOf(found),read,summary.missing(),found.size()==limit);
        }
    }
    private void scan(Slice s,long start,byte[] bytes,int step,List<Match> found,BooleanSupplier cancel){
        for(var h:query.find(bytes,limit-found.size(),cancel)){
            int pos=h.offset();
            if(pos>=step)break;
            var range=new Slice(s.source(),s.seq(),s.flow(),s.reverse(),s.stream(),start+pos,h.length());
            found.add(new Match(range,HexFormat.ofDelimiter(" ").formatHex(bytes,Math.max(0,pos-5),
                Math.min(bytes.length,pos+Math.min(16,h.length())+5))));
        }
    }
}
