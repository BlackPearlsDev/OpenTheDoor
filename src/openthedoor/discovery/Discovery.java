package openthedoor.discovery;

import java.util.List;
import java.util.Objects;

/** Inputs, immutable read models and display columns shared by the CLI and desktop. */
public final class Discovery {
    private Discovery(){}
    public record Options(boolean keepBytes,boolean processes,int snaplen,int seconds,long maxBytes,long partBytes){
        public Options {
            if(snaplen<64 || snaplen>262144 || seconds<1 || seconds>86400 || maxBytes<65536 || maxBytes>(1L<<40)
               || partBytes<65536 || partBytes>maxBytes)throw new IllegalArgumentException("LIMIT");
        }
        public static Options defaults(){return new Options(false,false,65535,60,256L<<20,32L<<20);}
        public static Options file(boolean copy){return new Options(copy,false,65535,60,1L<<40,64L<<20);}
    }
    public record Progress(String id,String source,String state,long started,long elapsed,long position,long total,
                           long delivered,long accepted,long stored,long bytes,long truncated,long rejected,long incomplete,
                           Long observed,Long dropped,long flows,long destinations,long domains,int queue,long pressure,String issue){
        public long pending(){return Math.max(0,accepted-stored-incomplete);}
        public boolean active(){return switch(state){case "ACTIVE","STARTING","HASHING","IMPORTING","RUNNING","SAVING","VERIFYING"->true;default->false;};}
    }
    public record Summary(Progress progress,String format,String name,String sha256,String filter,boolean keepBytes,
                          Long first,Long last,int interfaces,long warnings,boolean resumable,boolean rawAvailable){}
    /** Values follow View.columns in order. The four keys are local to the selected project. */
    public record Row(long seq,long flow,long endpoint,long inquiry,List<String> fields){}
    public enum View {
        PACKETS("seq","time","iface","link","network","transport","source","sport","destination","dport","length","original","application","state","flow","vlan","part","issue"),
        FLOWS("flow","source","sport","destination","dport","transport","application","domain","first","last","duration","packets","sent","received","state","iface"),
        DESTINATIONS("destination","dport","transport","flows","packets","bytes","domain"),
        DNS("seq","time","domain","type","value","ttl","response","rcode","request","flow"),
        TLS("seq","time","kind","offered","negotiated","sni","alpn","ech","hint","flow"),
        PROCESSES("seq","time","pid","process","source","confidence","flow"),
        PROTOCOLS("network","transport","application","state","packets","bytes"),
        INTERFACES("iface","name","description","link","snaplen","resolution","offset","observed","dropped"),
        CORRELATIONS("endpoint","domain","reason","confidence","seq","flow","transport","annotation","verdict","inquiry"),
        NAMES("iface","domain","value"),
        ERRORS("seq","issue","count"),
        MAP("source","destination","transport","application","domain","packets","bytes","confidence","flow");
        public final List<String> columns;
        View(String... keys){columns=List.of(keys);}
    }
    public enum Export { JSON,CSV,MARKDOWN,PCAP,PCAPNG }
    public record Filter(String text,long flow,long seq,long endpoint,int part){
        public Filter {
            text=Objects.requireNonNull(text).strip();
            if(text.length()>128||text.chars().anyMatch(Character::isISOControl)||flow<0||seq<0||endpoint<0||part<0)
                throw new IllegalArgumentException("FILTER");
        }
        public static Filter all(){return new Filter("",0,0,0,0);}
    }
}
