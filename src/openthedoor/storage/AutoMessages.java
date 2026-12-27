package openthedoor.storage;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.IntFunction;
import openthedoor.detect.ProtocolDetector;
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
                      String category,int size,String preview,String content,String note) {}

    private final ProjectStore store;
    private final Project project;
    private final Source source;

    public AutoMessages(ProjectStore store,Project project,Source source) {
        this.store = Objects.requireNonNull(store);
        this.project = Objects.requireNonNull(project);
        this.source = Objects.requireNonNull(source);
    }

    public List<Row> refresh(boolean sensitive) throws Exception {
        var window = AutoWindow.read(store,project,source);
        return new Projection(window,sensitive).run();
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

        Projection(AutoWindow window,boolean sensitive) {
            this.window = window;
            this.sensitive = sensitive;
        }

        private void add(Item event, String format, String category, int size, String preview, String content, String note) {
            var row = new Row(event.seq(),event.flow(),event.time(),event.direction(),event.destination(),
                    format,category,size,preview,content,note);
            results.add(new Ordered(row,ordinal++));
            if (results.size() > AutoWindow.LIMIT) results.remove();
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
                        String hint = upgrade && !first.hint().equals("TLS") && start==0 && warning.isEmpty()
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
            var parts = AutoDecode.decode(bytes,hint,complete,sensitive);
            if (warning.isEmpty() && parts.stream().noneMatch(p->p.category().equals("ENCRYPTED"))) {
                var profile = window.profiles().decode(first,bytes,complete,sensitive);
                if (!profile.isEmpty()) parts = profile;
            }
            for (var part : parts) {
                Item event = origin.apply(part.offset());
                String note = warning.isEmpty() || part.category().equals("ENCRYPTED") ? part.note() : warning;
                if (event.summary().isEmpty()) {
                    add(event,part.format(),part.category(),part.size(),part.preview(),part.content(),note);
                } else {
                    add(event,"HTTP → "+part.format(),part.category(),part.size(),
                            event.summary()+" · "+part.preview(),event.summary()+"\n\n"+part.content(),note);
                }
            }
        }
    }
}
