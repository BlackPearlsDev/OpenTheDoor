package openthedoor.storage;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.IntFunction;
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

    /** Cursor advances through source records, including ACKs and rows without a readable body. */
    public record Page(List<Row> rows,long oldest,boolean earlier,long newest){
        public Page{rows=List.copyOf(rows);}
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
        var window=AutoWindow.read(store,project,source,beforeExclusive);
        var items=window.items();
        if(items.isEmpty())return new Page(List.of(),0,false,0);
        return new Page(new Projection(window,sensitive).run(),items.getFirst().seq(),window.clipped(),
                items.getLast().seq());
    }

    private record Piece(Item item, Frames.Frame frame) {}
    private record Ordered(Row row, int ordinal) {}

    private final class Projection {
        private final AutoWindow window;
        private final boolean sensitive;
        private final Comparator<Ordered> order = Comparator.comparingLong((Ordered o)->o.row.seq())
                .thenComparingInt(Ordered::ordinal);
        private final PriorityQueue<Ordered> results = new PriorityQueue<>(order);
        private int ordinal;
        private final Set<Long> mixedOwners=new HashSet<>();
        private final Map<Long,ServerHint> hosts=new HashMap<>();
        private final Set<Long> ambiguousHosts=new HashSet<>();
        private final Set<Long> quicFrames=new HashSet<>();

        Projection(AutoWindow window,boolean sensitive) {
            this.window = window;
            this.sensitive = sensitive;
        }

        private void add(Item event, String format, String category, int size, String preview, String content, String note) {
            add(event,event,format,category,size,preview,content,note,note);
        }

        private void add(Item event,Item end,String format,String category,int size,String preview,
                         String content,String note,String reason){
            var app=mixedOwners.contains(event.flow()) || !event.identity().sameOwner(end.identity())
                    ? ApplicationIdentity.UNKNOWN : event.identity();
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
            String stage=note.equals("NO_BYTES") || category.equals("ENCRYPTED")?"UNAVAILABLE":
                    reason.equals("COMPRESSED")?"DECOMPRESSED":
                    event.seq()!=end.seq()?"REASSEMBLED":category.equals("READABLE")?"DECODED":"OBSERVED";
            var row = new Row(event.seq(),event.flow(),event.time(),app.direction(event.direction()),destination,
                    format,category,size,preview,content,note,app,server.source(),server.target(),event.transport(),
                    origin,stage,reason,end.seq());
            results.add(new Ordered(row,ordinal++));
            if (results.size() > AutoWindow.LIMIT) results.remove();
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
            var owners=new HashMap<Long,ApplicationIdentity>();
            for(var item:window.items()){
                if(item.flow()<=0)continue;
                if(!item.identity().origin().equals("UNKNOWN") && item.transport().equals("TCP")){
                    var previous=owners.putIfAbsent(item.flow(),item.identity());
                    if(previous!=null && !previous.sameOwner(item.identity()))mixedOwners.add(item.flow());
                }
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

        private boolean outOfWindow(long seq) {
            return results.size() == AutoWindow.LIMIT && results.element().row().seq()>seq;
        }

        List<Row> run() {
            collectContext();
            var streams = new LinkedHashMap<Long,List<Piece>>();
            var metadata = new LinkedHashMap<String,Item>();
            for (var event : window.items().reversed()) {
                InspectionService.check(()->false);
                if (!event.transport().equals("TCP") && outOfWindow(event.seq())) continue;
                if (event.size()==0) {
                    // WS frame descriptors carry no payload. A body-less HTTP request is meaningful.
                    if (!event.summary().isEmpty())
                        add(event,"HTTP","READABLE",0,event.summary(),event.summary(),"DECODED");
                    continue;
                }
                boolean tcp = event.transport().equals("TCP");
                if (event.bytes()==null) {
                    // Without retained headers ACKs can't be reliably separated from data.
                    // Collapse this metadata into one endpoint row per direction.
                    if (source.capture() && tcp && event.flow()>0)
                        metadata.putIfAbsent(event.flow()+"/"+event.direction(),event);
                    else unavailable(event,event.issue());
                    continue;
                }
                try {
                    var frame = source.capture() ? Frames.parse(event.link(),event.bytes(),event.original()) : null;
                    if(frame!=null && tcp && !frame.fragmented() && frame.payloadLength()>0 && frame.payloadOffset()>=0)
                        observeHost(event.flow(),payload(event,frame),!event.reverse());
                    if (frame!=null && (frame.fragmented() || frame.payloadOffset()<0)) {
                        unavailable(event,frame.fragmented() ? "FRAGMENT" : "UNKNOWN");
                    } else if (tcp && event.flow()>0 && !event.direction().equals("UNKNOWN")) {
                        streams.computeIfAbsent(event.flow(),key->new ArrayList<>()).add(new Piece(event,frame));
                    } else if (frame==null || frame.payloadLength()>0) {
                        boolean complete = !tcp && (frame==null || frame.payloadLength()==frame.declaredLength());
                        decode(event,payload(event,frame),complete,tcp ? "FRAGMENT" : complete ? "" : "TRUNCATED",
                                event.hint(),i->event);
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
                if (outOfWindow(group.getFirst().item.seq())) break;
                Collections.reverse(group);
                try {
                    stream(group);
                } catch (CancellationException cancelled) {
                    throw cancelled;
                } catch (IOException | RuntimeException unreadable) {
                    unavailable(group.getLast().item,"UNKNOWN");
                }
            }
            return results.stream().sorted(order).map(Ordered::row).toList();
        }

        private byte[] payload(Item item,Frames.Frame frame) {
            return frame==null ? item.bytes() : Arrays.copyOfRange(item.bytes(),frame.payloadOffset(),
                    frame.payloadOffset()+frame.payloadLength());
        }

        private void stream(List<Piece> group) throws IOException {
            // A rejected socket read has no known byte count or direction. Never join over it.
            if (!source.capture() && window.incomplete()) {
                for (var piece : group)
                    decode(piece.item,piece.item.bytes(),false,"GAP",piece.item.hint(),i->piece.item);
                return;
            }
            if (group.size()==1) {
                var piece = group.getFirst();
                var frame = piece.frame;
                if (frame!=null && frame.payloadLength()==0) return;
                decode(piece.item,payload(piece.item,frame),false,
                        frame!=null && frame.payloadLength()<frame.declaredLength() ? "TRUNCATED" : "",
                        piece.item.hint(),i->piece.item);
                return;
            }
            if (source.capture() && group.stream().noneMatch(p->p.frame.payloadLength()>0)) return;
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
                var timeline = tcp.timeline(0,group.size());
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
                for (boolean reverse : List.of(false,true)) {
                    var summary = tcp.summary(reverse);
                    if (summary.unique()==0) continue;
                    if (summary.conflicts()>0) {
                        var first = group.stream().filter(p->p.item.reverse()==reverse &&
                                (p.frame==null || p.frame.payloadLength()>0)).findFirst().orElseThrow();
                        unavailable(first.item,"CONFLICT");
                        continue;
                    }
                    boolean upgrade = source.capture() && upgraded(tcp,!reverse);
                    for (var range : tcp.ranges(reverse,0,AutoWindow.LIMIT*2+1)) {
                        if (!range.kind().equals("AVAILABLE")) continue;
                        long start = range.offset()+Math.max(0,range.length()-AutoWindow.BLOCK);
                        byte[] bytes = tcp.read(reverse,start,AutoWindow.BLOCK);
                        IntFunction<Item> origin = offset -> {
                            long pos = start + offset;
                            for (int i=0;i<timeline.size();i++) {
                                var segment = timeline.get(i);
                                if (segment.reverse()==reverse && segment.offset()<=pos &&
                                        pos<segment.offset()+segment.length()) return group.get(i).item;
                            }
                            throw new IllegalStateException("NO_ORIGIN");
                        };
                        var first = origin.apply(0);
                        String warning = summary.gaps()>0 || window.incomplete() ? "GAP" :
                                range.length()>bytes.length ? "TRUNCATED" : "";
                        String hint = tls?"TLS":http2[reverse?0:1]?"HTTP2_SERVER":
                                upgrade && !first.hint().equals("TLS") && start==0 && warning.isEmpty()
                                ? "HTTP_WEBSOCKET_CLIENT" : first.hint();
                        decode(first,bytes,false,warning,hint,origin);
                    }
                }
            }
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
                            IntFunction<Item> origin) {
            if(quicFrames.contains(first.seq()))hint="QUIC";
            var parts = AutoDecode.decode(bytes,hint,complete,sensitive);
            if (warning.isEmpty() && parts.stream().noneMatch(p->p.category().equals("ENCRYPTED"))) {
                var profile = window.profiles().decode(first,bytes,complete,sensitive);
                if (!profile.isEmpty()) parts = profile;
            }
            for (var part : parts) {
                Item event = origin.apply(part.offset());
                var end=part.size()>0?origin.apply(part.offset()+part.size()-1):event;
                String note = warning.isEmpty() || part.category().equals("ENCRYPTED") ? part.note() : warning;
                if (event.summary().isEmpty()) {
                    add(event,end,part.format(),part.category(),part.size(),part.preview(),part.content(),note,part.note());
                } else {
                    add(event,end,"HTTP → "+part.format(),part.category(),part.size(),
                            event.summary()+" · "+part.preview(),event.summary()+"\n\n"+part.content(),note,part.note());
                }
            }
        }
    }
}
