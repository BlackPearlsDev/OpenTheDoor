package openthedoor.storage;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BiFunction;
import openthedoor.storage.AutoOrigins.Origin;
import openthedoor.detect.ProtocolDetector;
import openthedoor.discovery.ApplicationIdentity;
import openthedoor.discovery.decode.ServerHint;
import openthedoor.inspection.auto.AutoDecode;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.inspection.stream.Frames;
import openthedoor.inspection.stream.TcpAssembler;
import openthedoor.storage.AutoWindow.Item;
import openthedoor.storage.InspectionService.Source;

/**
 * Read-only convenience view of one project's persisted observation. Run on a worker.
 * The rolling window is rebuilt from committed bytes, so a late TCP segment can close a
 * gap or invalidate an earlier interpretation. No rows or byte offsets are written back.
 */
public final class AutoMessages {
    /** seq is a link to the original event containing the first byte, not a message id. */
    public record Row(long seq,long flow,Long time,String direction,String destination,String format,
                      String category,int size,String preview,String content,String note,
                      ApplicationIdentity identity,String sourceEndpoint,String targetEndpoint,String transport,
                      String serverOrigin,String stage,String reason,long lastSeq) {
        public Row(long seq,long flow,Long time,String direction,String destination,String format,
                   String category,int size,String preview,String content,String note){
            this(seq,flow,time,direction,destination,format,category,size,preview,content,note,
                    ApplicationIdentity.UNKNOWN,"","","UNKNOWN","UNKNOWN","OBSERVED",note,seq);
        }
    }

    /** Source-page counters and bounded flow evidence. Gap and conflict counts describe
     * contiguous ranges in the consulted TCP context, not loss rates or numbers of packets. */
    public record Stats(int events,int contextEvents,int tcpFlows,int withoutPayload,int groupedMetadata,
                        int retransmissions,int gaps,int conflicts,int mixedOwners,int limitedFlows,
                        int clippedRows,int deferredRows) {
        public static final Stats EMPTY=new Stats(0,0,0,0,0,0,0,0,0,0,0,0);
    }

    /** Cursor advances through source records, including ACKs and rows without a readable body. */
    public record Page(List<Row> rows,long oldest,boolean earlier,long newest,Stats stats){
        public Page{rows=List.copyOf(rows);}
        public Page(List<Row> rows,long oldest,boolean earlier,long newest){
            this(rows,oldest,earlier,newest,Stats.EMPTY);
        }
    }

    private final ProjectStore store;
    private final Project project;
    private final Source source;

    public AutoMessages(ProjectStore store,Project project,Source source) {
        this.store = Objects.requireNonNull(store);
        this.project = Objects.requireNonNull(project);
        this.source = Objects.requireNonNull(source);
    }

    public List<Row> refresh(boolean sensitive) throws Exception {
        return page(sensitive,0).rows();
    }

    public Page page(boolean sensitive,long beforeExclusive) throws Exception {
        return page(sensitive,AutoWindow.read(store,project,source,beforeExclusive));
    }

    Page page(boolean sensitive,AutoWindow window) throws Exception {
        if(window.items().isEmpty())return new Page(List.of(),0,false,0);
        var projection=new Projection(window,sensitive);
        return new Page(projection.run(),window.oldest(),window.clipped(),window.newest(),projection.stats());
    }

    private record Piece(Item item, Frames.Frame frame) {}
    private record Ordered(Row row, int ordinal) {}

    private final class Projection {
        private final AutoWindow window;
        private final boolean sensitive;
        private final Comparator<Ordered> order = Comparator.comparingLong((Ordered o)->o.row.seq())
                .thenComparingInt(Ordered::ordinal);
        private final PriorityQueue<Ordered> results = new PriorityQueue<>(order);
        private int ordinal,tcpFlows,withoutPayload,groupedMetadata,retransmissions,gaps,conflicts,clippedRows,deferredRows;
        private final Set<Long> limitedFlows;
        private int prefixRetries=12,tailRetries=16;
        private final Set<Long> mixedOwners=new HashSet<>();
        private final Map<Long,ServerHint> hosts=new HashMap<>();
        private final Set<Long> ambiguousHosts=new HashSet<>();
        private final Set<Long> quicFrames=new HashSet<>();

        Projection(AutoWindow window,boolean sensitive) {
            this.window = window;
            this.sensitive = sensitive;
            this.limitedFlows=new HashSet<>(window.limitedFlows());
        }

        Stats stats(){
            return new Stats(window.pageSize(),window.items().size()-window.pageSize(),tcpFlows,withoutPayload,
                    groupedMetadata,retransmissions,gaps,conflicts,mixedOwners.size(),limitedFlows.size(),clippedRows,deferredRows);
        }

        private void add(Item event, String format, String category, int size, String preview, String content, String note) {
            if(window.visible(event.seq()))add(Origin.single(event),format,category,size,preview,content,note,note);
        }

        private void add(Origin evidence,String format,String category,int size,String preview,
                         String content,String note,String reason){
            if(!window.visible(evidence.anchor())){
                if(evidence.touchesPage())deferredRows++;
                return;
            }
            Item event=evidence.first(),end=evidence.last();
            var app=evidence.identity();
            if(app==ApplicationIdentity.MIXED)mixedOwners.add(event.flow());
            var server=event.server();
            var hint=hosts.get(event.flow());
            String destination=server.display(),origin=server.origin();
            if(ambiguousHosts.contains(event.flow()) && Set.of("HTTP","DNS","TLS").contains(origin)){
                destination=switch(app.side()){
                    case "SOURCE" -> server.target();
                    case "DESTINATION" -> server.source();
                    default -> event.reverse()?server.source():server.target();
                };
                origin="IP";
            }
            if(hint!=null && !ambiguousHosts.contains(event.flow()) && !hint.host().isBlank()
                    && (origin.equals("IP") || origin.equals("UNKNOWN") || origin.equals("DNS"))
                    && source.capture() && (app.side().equals("UNKNOWN")
                        || (hint.forward()!=event.reverse())==app.side().equals("SOURCE"))){
                String endpoint=hint.forward()!=event.reverse()?server.target():server.source();
                int colon=endpoint.lastIndexOf(':');
                if(colon>0){
                    destination=hint.host()+endpoint.substring(colon);
                    origin=hint.origin();
                }
            }
            String stage=note.equals("NO_BYTES") || note.equals("TCP_RESET") || category.equals("ENCRYPTED")?"UNAVAILABLE":
                    reason.equals("COMPRESSED")?"DECOMPRESSED":
                    event.seq()!=end.seq()?"REASSEMBLED":category.equals("READABLE") &&
                    Set.of("DECODED","PROFILE").contains(note)?"DECODED":"OBSERVED";
            var row = new Row(event.seq(),event.flow(),event.time(),app.direction(event.direction()),destination,
                    format,category,size,preview,content,note,app,server.source(),server.target(),event.transport(),
                    origin,stage,reason,end.seq());
            results.add(new Ordered(row,ordinal++));
            if (results.size() > AutoWindow.LIMIT) {results.remove();clippedRows++;}
        }

        private void observeHost(long flow,byte[] bytes,boolean forward){
            var hint=ServerHint.parse(bytes,forward);
            if(hint==null)return;
            if(hint.host().isEmpty()){ambiguousHosts.add(flow);return;}
            var prior=hosts.putIfAbsent(flow,hint);
            if(prior!=null && !prior.equals(hint))ambiguousHosts.add(flow);
        }

        private void collectContext(){
            record Side(long flow,boolean reverse){}
            record Id(long seq,byte[] value){}
            var ids=new HashMap<Side,Id>();
            for(var item:window.items()){
                if(item.flow()<=0)continue;
                if(item.bytes()==null || !item.transport().equals("UDP") || !item.hint().equals("UDP"))continue;
                try{
                    var frame=source.capture()?Frames.parse(item.link(),item.bytes(),item.original()):null;
                    if(frame!=null && (frame.fragmented() || frame.payloadOffset()<0 ||
                            frame.payloadLength()!=frame.declaredLength()))continue;
                    var bytes=payload(item,frame);
                    var other=ids.get(new Side(item.flow(),!item.reverse()));
                    if(other!=null && AutoDecode.quicDestination(bytes,other.value())){
                        quicFrames.add(item.seq());
                        quicFrames.add(other.seq());
                    }
                    var id=AutoDecode.quicSourceId(bytes);
                    if(id.length>=4)ids.put(new Side(item.flow(),item.reverse()),new Id(item.seq(),id));
                }catch(RuntimeException malformed){/* Main pass records the unavailable frame. */}
            }
        }

        private void unavailable(Item event, String reason) {
            if (source.capture() && event.hint().equals("TLS")) {
                add(event,"TLS","ENCRYPTED",event.size(),"•••","","ENCRYPTED");
                return;
            }
            add(event,event.transport(),"UNKNOWN",event.size(),event.summary(),"",reason);
        }

        List<Row> run() {
            collectContext();
            var streams = new LinkedHashMap<Long,List<Piece>>();
            record Endpoint(long flow,String direction,String instance,String origin,long uid,long pid){}
            var metadata = new LinkedHashMap<Endpoint,Item>();
            for (var event : window.items().reversed()) {
                InspectionService.check(()->false);
                boolean visible=window.visible(event.seq());
                if (event.size()==0) {
                    // WS frame descriptors carry no payload. A body-less HTTP request is meaningful.
                    if (!event.summary().isEmpty())
                        add(event,"HTTP","READABLE",0,event.summary(),event.summary(),"DECODED");
                    else if(visible)withoutPayload++;
                    continue;
                }
                boolean tcp = event.transport().equals("TCP");
                if (event.bytes()==null) {
                    // Without retained headers ACKs can't be reliably separated from data.
                    // Collapse this metadata into one endpoint row per direction.
                    if (!visible)continue;
                    if (source.capture() && tcp && event.flow()>0){
                        var id=event.identity();
                        var key=new Endpoint(event.flow(),event.direction(),id.instance(),id.origin(),id.uid(),id.pid());
                        if(metadata.putIfAbsent(key,event)!=null)groupedMetadata++;
                    } else unavailable(event,event.issue());
                    continue;
                }
                try {
                    var frame = source.capture() ? Frames.parse(event.link(),event.bytes(),event.original()) : null;
                    if(frame!=null && !frame.fragmented() && frame.payloadOffset()>=0){
                        if(tcp && frame.payloadLength()>0)observeHost(event.flow(),payload(event,frame),!event.reverse());
                        if(visible && frame.payloadLength()==0){
                            if(frame.declaredLength()>0)unavailable(event,"TRUNCATED");
                            else withoutPayload++;
                        }
                    }
                    if (frame!=null && (frame.fragmented() || frame.payloadOffset()<0)) {
                        unavailable(event,frame.fragmented() ? "FRAGMENT" : "UNKNOWN");
                    } else if (tcp && event.flow()>0 && !event.direction().equals("UNKNOWN")) {
                        streams.computeIfAbsent(event.flow(),key->new ArrayList<>()).add(new Piece(event,frame));
                    } else if (frame==null || frame.payloadLength()>0) {
                        boolean complete = !tcp && (frame==null || frame.payloadLength()==frame.declaredLength());
                        decode(event,payload(event,frame),complete,tcp ? "FRAGMENT" : complete ? "" : "TRUNCATED",
                                event.hint(),(offset,size)->Origin.single(event));
                    }
                } catch (CancellationException cancelled) {
                    throw cancelled;
                } catch (RuntimeException malformed) {
                    unavailable(event,"UNKNOWN");
                }
            }
            metadata.values().forEach(e->unavailable(e,e.issue()));
            for (var group : streams.values()) {
                InspectionService.check(()->false);
                Collections.reverse(group);
                try {
                    stream(group);
                } catch (CancellationException cancelled) {
                    throw cancelled;
                } catch (IOException | RuntimeException unreadable) {
                    limitedFlows.add(group.getFirst().item.flow());
                    for(var piece:group)if(piece.frame==null || piece.frame.payloadLength()>0)
                        unavailable(piece.item,"UNKNOWN");
                }
            }
            return results.stream().sorted(order).map(Ordered::row).toList();
        }

        private byte[] payload(Item item,Frames.Frame frame) {
            return frame==null ? item.bytes() : Arrays.copyOfRange(item.bytes(),frame.payloadOffset(),
                    frame.payloadOffset()+frame.payloadLength());
        }

        // A reset that acknowledges the opening SYN explains why no application message
        // exists. Link the attempt to the original SYN and the confirming RST, never to an
        // imagined sender behind a VPN or to a guessed application protocol.
        private boolean openingReset(List<Piece> group){
            if(!source.capture() || group.size()<2)return false;
            var first=group.getFirst();
            if(first.item.seq()!=first.item.flow() || first.frame==null || first.frame.seq()<0
                    || limitedFlows.contains(first.item.flow()))return false;
            var last=group.getLast();
            for(var p:group){
                var frame=p.frame;
                if(frame==null || frame.truncated() || frame.fragmented() || frame.declaredLength()!=0
                        || frame.payloadLength()!=0 || !frame.issue().isEmpty()
                        || !p.item.point().equals(first.item.point()))return false;
                if(p==last){
                    if(p.item.reverse()==first.item.reverse() || frame.flags()!=0x14 ||
                            frame.ack()!=((first.frame.seq()+1)&0xffffffffL))return false;
                }else if(p.item.reverse()!=first.item.reverse() || (frame.flags()&0x3f)!=2
                        || frame.seq()!=first.frame.seq())return false;
            }
            if(window.visible(last.item.seq())){
                var owner=first.item.identity();
                for(var p:group){
                    var app=p.item.identity();
                    if(!owner.sameOwner(app)){owner=ApplicationIdentity.MIXED;break;}
                    if(app.confidence().equals("UNKNOWN") && !owner.confidence().equals("UNKNOWN")){
                        owner=ApplicationIdentity.UNKNOWN;
                        break;
                    }
                    if(!app.confidence().equals("HIGH") && owner.confidence().equals("HIGH")){
                        owner=ApplicationIdentity.UNKNOWN;
                        break;
                    }
                }
                add(new Origin(first.item,last.item,owner,last.item.seq(),true),
                        "TCP","UNKNOWN",0,"","","TCP_RESET","TCP_RESET");
            }else if(group.stream().anyMatch(p->window.visible(p.item.seq())))deferredRows++;
            return true;
        }

        private void stream(List<Piece> group) throws IOException {
            if(openingReset(group))return;
            // A rejected socket read has no known byte count or direction. Never join over it.
            if (!source.capture() && window.incomplete()) {
                for (var piece : group)
                    if(window.visible(piece.item.seq()))
                        decode(piece.item,piece.item.bytes(),false,"FRAGMENT",piece.item.hint(),(offset,size)->Origin.single(piece.item));
                return;
            }
            if (group.stream().noneMatch(p->window.visible(p.item.seq()) &&
                    (p.frame==null || p.frame.payloadLength()>0)))return;
            if (group.size()==1) {
                tcpFlows++;
                var piece = group.getFirst();
                var frame = piece.frame;
                if (frame!=null && frame.payloadLength()==0) return;
                decode(piece.item,payload(piece.item,frame),false,
                        frame!=null && frame.payloadLength()<frame.declaredLength() ? "TRUNCATED" : "",
                        piece.item.hint(),(offset,size)->Origin.single(piece.item));
                return;
            }
            // InspectionService.follow deliberately rejects an active observation and persists
            // an index when finished. Share its assembler here without saving a partial index.
            try (var tcp = new TcpAssembler(store.root(),()->false)) {
                String point = group.getFirst().item.point();
                for (var piece : group) {
                    Item item = piece.item;
                    if (!point.equals(item.point())) throw new IOException("OBSERVATION_POINT");
                    if (piece.frame==null)
                        tcp.addRead(item.seq(),item.time(),item.reverse(),item.bytes(),item.size());
                    else tcp.add(item.seq(),item.time(),item.reverse(),piece.frame,item.bytes());
                }
                tcp.finish();
                tcpFlows++;
                var origins=new AutoOrigins[]{new AutoOrigins(window),new AutoOrigins(window)};
                for(int offset=0;offset<group.size();offset+=4096){
                    var timeline=tcp.timeline(offset,Math.min(4096,group.size()-offset));
                    for(int i=0;i<timeline.size();i++){
                        var segment=timeline.get(i);
                        var piece=group.get(offset+i);
                        if(segment.length()>0 && segment.duplicate()==segment.length() &&
                                piece.frame!=null && piece.frame.declaredLength()==segment.length() &&
                                window.visible(segment.packet()))retransmissions++;
                        origins[segment.reverse()?1:0].record(segment,piece.item);
                    }
                }
                boolean tls=false;
                boolean[] http2=new boolean[2];
                for(boolean reverse:List.of(false,true)){
                    var s=tcp.summary(reverse);
                    if(s.unique()<5 || s.gaps()>0 || s.conflicts()>0)continue;
                    byte[] head=tcp.read(reverse,0,32768);
                    tls|=AutoDecode.tlsHandshake(head);
                    http2[reverse?1:0]=AutoDecode.http2Preface(head);
                    if(source.capture())observeHost(group.getFirst().item.flow(),head,!reverse);
                }
                boolean paired=!tls && !http2[0] && !http2[1] && !limitedFlows.contains(group.getFirst().item.flow())
                        && pairedLengths(tcp);
                for (boolean reverse : List.of(false,true)) {
                    var summary = tcp.summary(reverse);
                    gaps+=Math.toIntExact(summary.gaps());
                    if (summary.unique()==0)continue;
                    boolean upgrade = source.capture() && upgraded(tcp,!reverse);
                    var evidence=origins[reverse?1:0];
                    long position=0;
                    while(position<summary.length()){
                        var ranges=tcp.ranges(reverse,position,4096);
                        if(ranges.isEmpty())throw new IOException("STREAM_INDEX");
                        for(var range:ranges){
                            position=range.offset()+range.length();
                            if(range.kind().equals("CONFLICT"))conflicts++;
                            if(!range.kind().equals("AVAILABLE") || summary.conflicts()>0)continue;
                            long start=range.offset();
                            while(start<position){
                                int length=(int)Math.min(AutoWindow.BLOCK,position-start);
                                var span=evidence.span(start,length);
                                if(!span.touchesPage() && start+length==position){start+=length;continue;}
                                long base=start;
                                var first=span.first();
                                String warning=summary.gaps()>0?"GAP":"";
                                String hint=tls?"TLS":http2[reverse?0:1] && start==0?"HTTP2_SERVER":
                                        upgrade && !first.hint().equals("TLS") && start==0 && warning.isEmpty()
                                        ? "HTTP_WEBSOCKET_CLIENT" : paired && start==0 && length==summary.length() && first.hint().equals("TCP")
                                        ? "TCP_PAIRED" : first.hint();
                                byte[] bytes=tcp.read(reverse,start,length);
                                if(bytes.length!=length)throw new IOException("STREAM_INDEX");
                                start+=decode(first,bytes,false,warning,hint,
                                        (offset,size)->evidence.span(base+offset,size),start+length<position);
                            }
                        }
                    }
                    if(summary.conflicts()>0) {
                        group.stream().filter(p->window.visible(p.item.seq()) && p.item.reverse()==reverse &&
                                (p.frame==null || p.frame.payloadLength()>0)).findFirst()
                                .ifPresent(p->unavailable(p.item,"CONFLICT"));
                    }
                }
            }
        }

        private static boolean pairedLengths(TcpAssembler tcp)throws IOException{
            for(boolean reverse:List.of(false,true)){
                var side=tcp.summary(reverse);
                if(side.gaps()!=0 || side.conflicts()!=0 || side.length()<12 || side.length()>AutoWindow.BLOCK)return false;
            }
            var scheme=AutoDecode.repeatedFraming(tcp.read(false,0,AutoWindow.BLOCK));
            return !scheme.isEmpty() && scheme.equals(AutoDecode.repeatedFraming(tcp.read(true,0,AutoWindow.BLOCK)));
        }

        private boolean upgraded(TcpAssembler tcp, boolean reverse) throws IOException {
            var side = tcp.summary(reverse);
            if (side.conflicts()!=0 || side.gaps()!=0 || side.unique()<12) return false;
            byte[] head = tcp.read(reverse,0,32768);
            if (head.length<12 || head[0]!='H' || head[1]!='T') return false;
            var parsed = BinaryTools.decode(head,"HTTP");
            if (parsed.messages().isEmpty()) return false;
            var first = parsed.messages().getFirst();
            var proof = ProtocolDetector.detect(Arrays.copyOf(head,first.length()));
            return first.status().equals("VALID") && first.offset()==0 && first.fields().stream()
                    .anyMatch(f->f.name().equals("HTTP_STATUS") && f.value().equals("101")) &&
                    proof.confidence().equals("HIGH") && proof.format().equals("WEBSOCKET_HANDSHAKE");
        }

        private void decode(Item first, byte[] bytes, boolean complete, String warning, String hint,
                            BiFunction<Integer,Integer,Origin> origin) {
            decode(first,bytes,complete,warning,hint,origin,false);
        }

        /** Return exactly how much of this contiguous input has been consumed. If the decoder
         * reports a partial tail after complete messages, retry at that proven prefix boundary. */
        private int decode(Item first, byte[] bytes, boolean complete, String warning, String hint,
                           BiFunction<Integer,Integer,Origin> origin,boolean more) {
            if(quicFrames.contains(first.seq()))hint="QUIC";
            var parts = AutoDecode.decode(bytes,hint,complete,sensitive);
            if (warning.isEmpty() && !more && parts.stream().noneMatch(p->p.category().equals("ENCRYPTED"))) {
                var profile = window.profiles().decode(first,bytes,complete,sensitive);
                if (!profile.isEmpty()) parts = profile;
            }
            for (var part : parts) {
                var evidence=origin.apply(part.offset(),part.size());
                var event=evidence.first();
                boolean limited=part.messageNote().equals("TRUNCATED");
                if(limited && part.format().equals("UNKNOWN") && part.content().isEmpty()
                        && part.offset()==0 && part.size()>0 && part.size()<bytes.length && evidence.touchesPage()
                        && first.transport().equals("TCP") && prefixRetries>0){
                    // The JSON reader can collapse an older sequence to a single prefix. The
                    // caller may be viewing exactly that page. Revalidate each shorter prefix.
                    prefixRetries--;
                    decode(event,Arrays.copyOf(bytes,part.size()),false,warning,hint,origin,false);
                    continue;
                }
                boolean tail=more && part.offset()+part.size()==bytes.length &&
                        !part.category().equals("ENCRYPTED") && (limited || part.messageNote().equals("FRAGMENT"));
                if(tail && part.offset()>0 && tailRetries>0){
                    tailRetries--;
                    return part.offset();
                }
                if((limited || tail) && evidence.touchesPage())limitedFlows.add(event.flow());
                String note = warning.isEmpty() || part.category().equals("ENCRYPTED") ?
                        tail?"TRUNCATED":part.messageNote() : warning;
                if (event.summary().isEmpty()) {
                    add(evidence,part.format(),part.category(),part.size(),part.preview(),part.content(),note,part.messageNote());
                } else {
                    add(evidence,"HTTP → "+part.format(),part.category(),part.size(),
                            event.summary()+" · "+part.preview(),event.summary()+"\n\n"+part.content(),note,part.messageNote());
                }
            }
            return bytes.length;
        }
    }
}
