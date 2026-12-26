package openthedoor.scan.signals;

import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.Modules.Sink;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Forward-only scanner. Keep a little lookahead for incomplete characters or UTF-16 anchors. */
final class StringStream {
    private static final int BUFFER=32*1024, LOOKAHEAD=8, WINDOW=8192, OVERLAP=2112;
    private static final byte[] ZERO = new byte[BUFFER+LOOKAHEAD];
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(?:\\b(?:password|passwd|authorization|cookie|secret|bearer|(?:access[-_]?)?token|api[-_]?key)"
                    + "\\b|[?@#]|/[\\w-]{32,}+|://[^\\s;]*+;)");
    private final String path;
    private final Sink sink;
    private final int minimum;
    private final ProtocolHints protocols;
    private boolean strings, endpoints=true, fragments=true;
    // Keep a rolling count of nearby undecodable bytes, never the surrounding private text.
    // CR/LF, tabs and NUL separators are ordinary boundaries and do not count as corruption.
    private final long[] rejected=new long[6];
    private int rejectIndex;
    private boolean wrapped;
    private record Literal(String value,String encoding) {}
    private final Set<Literal> literals=new HashSet<>();
    private final StringBuilder text = new StringBuilder();
    // UTF-16 indices in the decoded window map to original byte offsets, including non-BMP characters.
    private long[] offsets = new long[128];
    private enum Order { LE, BE, NARROW }
    private Order order=Order.NARROW;
    private boolean bom;
    private int consumed;
    // Keep a field name and the preceding token boundary across overlapping windows.
    private String prior="";

    StringStream(String path,Options options,Sink sink) {
        this.path=path;
        this.sink=sink;
        this.minimum=options.minLength();
        strings=options.maxStrings()>0;
        protocols=options.protocols() ? new ProtocolHints(path,sink) : null;
    }

    void read(InputStream data) throws IOException {
        byte[] bytes=new byte[BUFFER+LOOKAHEAD], header=new byte[10];
        long position=0;
        int left=0, head=0;
        while (true) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Analysis cancelled");
            int n=data.read(bytes,left,BUFFER);
            if (n>0 && head<header.length) {
                int count=Math.min(n,header.length-head);
                System.arraycopy(bytes,left,header,head,count);
                head+=count;
            }
            int size=left+Math.max(n,0), i=0;
            int stop=n<0 ? size : size-LOOKAHEAD;
            // Keep at most eight undecoded bytes. Always advance by whole characters.
            if (stop>16 && Arrays.equals(bytes,0,size,ZERO,0,size)) {
                finish(true);
                if (!bom) order=Order.NARROW;
                i=(stop+1)&~1;
            }
            while (i<stop) i+=character(bytes,i,size,position+i);
            if (n<0) break;
            position+=i;
            left=size-i;
            System.arraycopy(bytes,i,bytes,0,left);
        }
        finish(false);
        if (protocols!=null) protocols.header(header,head);
    }

    private int character(byte[] b,int i,int end,long offset) {
        int a=b[i]&255, second=i+1<end ? b[i+1]&255 : -1;
        if ((a==0xff && second==0xfe) || (a==0xfe && second==0xff)) {
            finish(false);
            bom=offset==0;
            order=a==0xff ? Order.LE : Order.BE;
            return 2;
        }
        if (order==Order.NARROW && i+6<=end && (a==0 || second==0)) {
            // Avoid swallowing a narrow terminator as the first high byte of BE text.
            if (a==0 && !text.isEmpty()) {
                finish(true);
                return 1;
            }
            if (text.isEmpty() && b[i+5]==0 && anchor(b,i)) order=Order.LE;
            else if (a==0 && anchor(b,i+1)) {
                // Both interpretations fit zero padding followed by alternating text. Prefer
                // a word-aligned start when the next complete LE anchor is equally plausible.
                if ((offset&1)!=0 && i>=4 && b[i-1]==0 && b[i-2]==0 && b[i-3]==0 && b[i-4]==0
                        && i+7<=end && b[i+6]==0) return 1;
                order=Order.BE;
            }
        }
        if (order!=Order.NARROW) {
            if (second<0) return 1;
            int cp=word(b,i);
            if (Character.isHighSurrogate((char)cp) && i+4<=end) {
                char low=(char)word(b,i+2);
                if (Character.isLowSurrogate(low)) {
                    append(Character.toCodePoint((char)cp,low),offset,4);
                    return 4;
                }
            }
            if (Character.isSurrogate((char)cp) || !printable(cp)) {
                finish(cp==0);
                if (!bom) order=Order.NARROW;
            } else append(cp,offset,2);
            return 2;
        }
        if (a<128) {
            if (a>=32 && a!=127 || a=='\t') append(a,offset,1);
            else if (a==0 || a=='\r' || a=='\n') finish(a==0);
            else malformed(offset);
            return 1;
        }
        // Reject malformed continuation bytes, overlong representations, surrogates and out-of-range values.
        int width=a<0xc2 || a>0xf4 ? 0 : a<0xe0 ? 2 : a<0xf0 ? 3 : 4;
        if (width==0 || i+width>end) { malformed(offset); return 1; }
        int cp=a & (0x7f>>width);
        for (int j=1;j<width;j++) {
            int c=b[i+j]&255;
            if ((c&0xc0)!=0x80) { malformed(offset); return 1; }
            cp=(cp<<6)|(c&63);
        }
        if (width==3 && cp<0x800 || width==4 && cp<0x10000 || cp>0x10ffff
                || cp>=0xd800 && cp<=0xdfff || !printable(cp)) malformed(offset);
        else if (cp==0xfeff) finish(false);
        else append(cp,offset,width);
        return width;
    }

    private static boolean printable(int cp) {
        return cp=='\t' || cp>=32 && (cp<127 || cp>=160) && cp!=0xffff && cp!=0xfffe;
    }

    private int word(byte[] b,int i) {
        int a=b[i]&255, second=b[i+1]&255;
        return order==Order.LE ? a | (second<<8) : (a<<8) | second;
    }

    private static boolean anchor(byte[] b,int start) {
        for (int j=start;j<start+6;j+=2) {
            if (b[j]==0 || !printable(b[j]&255)) return false;
            if (j-start<4 && b[j+1]!=0) return false;
        }
        return true;
    }

    private void append(int cp,long offset,int width) {
        int n=text.length();
        if (n+2>=offsets.length) offsets=Arrays.copyOf(offsets,offsets.length*2);
        offsets[n]=offset;
        if (cp>0xffff) offsets[n+1]=offset;
        text.appendCodePoint(cp);
        offsets[text.length()]=offset+width;
        if (text.length()>=WINDOW) flush(false,false);
    }

    private void malformed(long offset) {
        finish(false);
        rejected[rejectIndex++]=offset;
        if (rejectIndex==rejected.length) {
            rejectIndex=0;
            wrapped=true;
        }
    }

    private boolean noisy(long start) {
        return order==Order.NARROW && wrapped && start-rejected[rejectIndex]<=48;
    }

    private void finish(boolean nul) {
        if (text.isEmpty()) return;
        if (text.length()>=3 || text.length()==2 && (minimum==2 || text.indexOf(":")>=0
                || (text.charAt(0)|32)=='w' && (text.charAt(1)|32)=='s')) flush(true,nul);
        text.setLength(0);
        consumed=0;
        prior="";
    }

    private static boolean ambiguous(AddressProbe.Address address) {
        if (address.port()!=null) return false;
        String host=address.host();
        // A single separator between two pieces of text is also common in arbitrary bytes.
        // A route has no authority to validate. Preserve explicit IPv6 groups and dotted quads.
        return switch (address.kind()) {
            case "ROUTE" -> true;
            case "DOMAIN" -> host.indexOf('.')==host.lastIndexOf('.');
            case "IP" -> !host.startsWith("[") && host.contains("::")
                    && host.indexOf(':')+1==host.lastIndexOf(':');
            default -> false;
        };
    }

    private static boolean quoted(String run,int from,int to) {
        if (from==0 || to==run.length()) return false;
        char quote=run.charAt(from-1);
        return (quote=='"' || quote=='\'') && run.charAt(to)==quote;
    }

    private void flush(boolean last,boolean nul) {
        String run=text.toString();
        int cutoff=last ? run.length() : run.length()-OVERLAP;
        if (!last && Character.isLowSurrogate(run.charAt(cutoff))) cutoff--;
        String encoding = switch(order) {
            case LE -> "UTF-16LE";
            case BE -> "UTF-16BE";
            case NARROW -> offsets[run.length()]-offsets[0]==run.length() ? "ASCII" : "UTF-8";
        };
        int[] protectedEnd={cutoff};
        boolean[] address={false};
        int[] lastUriEnd={0};
        boolean binary=noisy(offsets[0]);
        int prefix=prior.length();
        if (endpoints) AddressProbe.scan(prior+run,prefix+consumed,prefix+cutoff,"",(a,start,end,field) -> {
            int from=start-prefix, to=end-prefix;
            if (!endpoints) return;
            int length=(int)(offsets[to]-offsets[from]);
            // A standalone pattern between decoding failures is a byte observation. An explicit
            // scheme, field, port, NUL terminator or URI-derived host supplies stronger boundaries.
            if (a.kind().equals("URL") || a.kind().equals("URI")) lastUriEnd[0]=to;
            boolean uncertain=binary && noisy(offsets[from]) && ambiguous(a) && field.isEmpty()
                    && !(nul && to==run.length()) && !quoted(run,from,to) && from>=lastUriEnd[0];
            if (uncertain || field.equals("CODE_SYMBOL")) {
                if (fragments) fragments=sink.add(new Fact("FRAGMENT",a.kind(),a.value(),path,offsets[from],
                        length,encoding,uncertain ? "BINARY_BOUNDARY" : field,"UNKNOWN"));
                return;
            }
            endpoints=sink.add(new Fact("ENDPOINT",a.kind(),a.value(),path,offsets[from],length,encoding,field,"CONFIRMED"));
            if (protocols!=null) protocols.uri(a,offsets[from],length,encoding);
            address[0]=true;
            protectedEnd[0]=Math.max(protectedEnd[0],to);
        });
        if (protocols!=null)
            protocols.text(run,offsets[0],(int)(offsets[run.length()]-offsets[0]),encoding,"STRING");
        if (strings && run.length()>=minimum && !SENSITIVE.matcher(run).find()) {
            String key=address[0] ? "ADDRESS" : run.contains("=") || run.contains("\":") ? "CONFIG"
                    : run.contains("::") || run.contains("()") ? "SYMBOL" : "TEXT";
            for (int start=0; strings && start<cutoff;) {
                int stop=Math.min(cutoff,start+2048);
                if (stop<run.length() && Character.isLowSurrogate(run.charAt(stop))) stop--;
                String value=run.substring(start,stop);
                if (value.codePointCount(0,value.length())>=minimum && !value.isBlank()
                        && literals.add(new Literal(value,encoding)))
                    strings=sink.add(new Fact("STRING",key,value,path,offsets[start],
                            (int)(offsets[stop]-offsets[start]),encoding,nul && stop==run.length() ? "NUL" : "","CONFIRMED"));
                start=stop;
            }
        }
        if (!last) {
            consumed=protectedEnd[0]-cutoff;
            prior=run.substring(Math.max(0,cutoff-64),cutoff);
            text.delete(0,cutoff);
            System.arraycopy(offsets,cutoff,offsets,0,text.length()+1);
        }
    }
}
