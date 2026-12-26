package openthedoor.inspection.binary;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Local operations on one known, contiguous region. All offsets are zero-based
 * bytes relative to the given array, including nested message fields. Never
 * concatenate across an unavailable region or use this API to decrypt a flow.
 */
public final class BinaryTools {
    public static final int MAX_BYTES=1<<20;
    static final int MAX_PARTS=4096;
    private BinaryTools(){}

    public record Hit(int offset,int length) {}
    public record Field(String name,int offset,int length,String value) {}
    public record Message(String kind,String status,int offset,int length,List<Field> fields,byte[] body) {
        public Message {fields=List.copyOf(fields);body=body.clone();}
        @Override public byte[] body(){return body.clone();}
    }
    public record Decode(String format,String status,String issue,List<Field> fields,List<Message> messages) {
        public Decode {fields=List.copyOf(fields);messages=List.copyOf(messages);}
    }
    public record Inflation(String format,String status,String issue,byte[] bytes) {
        public Inflation {bytes=bytes.clone();}
        @Override public byte[] bytes(){return bytes.clone();}
    }
    public record Framing(String kind,String status,int consumed,List<Hit> parts){
        public Framing {parts=List.copyOf(parts);}
    }
    public record Change(String kind,int left,int right,int leftLength,int rightLength) {}
    /** report never includes the original bytes, JSON property names or text. */
    public record Diff(String mode,int identical,int modified,int inserted,int deleted,List<Change> changes,
                       String json,String report) {
        public Diff {changes=List.copyOf(changes);}
    }
    public record Analysis(int prefix,int suffix,double printable,double entropy,List<Hit> constants,
                           List<Hit> variables,Map<Integer,Integer> sizes,List<String> hints) {
        public Analysis {
            constants=List.copyOf(constants);variables=List.copyOf(variables);
            sizes=Collections.unmodifiableMap(new TreeMap<>(sizes));hints=List.copyOf(hints);
        }
    }

    /** Reusable compiled search. Overlap consecutive pages by overlap() bytes,
     * defer starts in this suffix until the next page, reset at every gap. */
    public interface PatternQuery {
        int overlap();
        List<Hit> find(byte[] data,int limit,BooleanSupplier cancel);
    }
    public static PatternQuery compile(String kind,String expression){return Queries.compile(key(kind),expression);}
    public static Map<String,String> read(byte[] data){return BinaryReader.read(window(data));}
    public static String copy(byte[] data,String format){return BinaryReader.copy(window(data),key(format));}
    public static Decode decode(byte[] data,String hint){return Payloads.decode(window(data),key(hint));}
    public static Inflation inflate(byte[] data,String kind,int depth,BooleanSupplier cancel){
        return Compression.inflate(window(data),key(kind),depth,cancel);
    }
    public static Framing frame(byte[] data,String kind,int size,String delimiterHex){
        return FramingProbe.frame(window(data),key(kind),size,delimiterHex);
    }
    public static Diff compare(byte[] a,byte[] b,boolean align){
        return Differences.compare(window(a),window(b),align);
    }
    public static Analysis analyze(List<byte[]> samples){return FramingProbe.analyze(samples);}

    static String key(String value){
        return Objects.requireNonNull(value).strip().toUpperCase(Locale.ROOT).replace('-','_');
    }
    static byte[] window(byte[] data){
        if(data.length>MAX_BYTES)throw new IllegalArgumentException("WINDOW_LIMIT");
        return data;
    }
    static void check(BooleanSupplier cancel){
        if(Thread.currentThread().isInterrupted() || cancel.getAsBoolean())throw new CancellationException();
    }
}
