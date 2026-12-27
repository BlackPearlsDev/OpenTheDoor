package openthedoor.network;

import io.netty.channel.Channel;
import java.net.*;
import java.util.*;
import openthedoor.capture.*;
import openthedoor.log.SessionLogger;
import openthedoor.detect.ProtocolDetector;

/** Per-session serialization of admission, local identities, metrics and queue sequence assignment. */
final class ConnectionManager implements TransportEvents {
    private final ListenerConfig config;
    final SessionLogger writer;
    private final NetworkEventBus bus;
    private final Runnable onFailure;
    private ListenerApplication application;
    void attach(ListenerApplication app){application=app;}
    public ListenerApplication application(){return application;}
    private final Map<Long,Connection> active=new LinkedHashMap<>();
    private final ArrayDeque<Peer> history=new ArrayDeque<>();
    private long received,sent,inBytes,outBytes,priorIn,priorOut,prior=System.nanoTime();
    private double inRate,outRate;
    private boolean ended;
    private String lastError="";
    private final class Connection {
        final Channel channel;
        final String remote,local;
        final long opened=System.currentTimeMillis();
        long last=opened,in,out,inSize,outSize;
        String error="",tls="",cipher="";
        Connection(Channel ch,InetSocketAddress address){
            channel=ch; remote=address.toString(); local=String.valueOf(ch.localAddress());
        }
        PeerInfo info(){return new PeerInfo(remote,local,tls,cipher,error);}
        Peer snapshot(long id,long closed){
            return new Peer(config.id(),writer.sessionId(),id,config.transport(),remote,local,opened,last,
                    closed,in,out,inSize,outSize,error,tls,cipher);
        }
    }
    ConnectionManager(ListenerConfig c,SessionLogger logger,NetworkEventBus target,Runnable onFailure){
        config=c; writer=logger; bus=target; this.onFailure=onFailure;
    }
    public synchronized long open(Channel channel,InetSocketAddress remote){
        if(application!=null && (remote==null || remote.getAddress()==null || !remote.getAddress().isLoopbackAddress())){
            error(0,"INTERFACE"); return 0;
        }
        if(ended || active.size()>=config.maxConnections() || !writer.stats().error().isEmpty()){
            error(0,"LIMIT"); return 0;
        }
        var c=new Connection(channel,remote);
        long id=writer.openConnection(c.info());
        active.put(id,c);
        notice(id,"OPEN","");
        return id;
    }
    public synchronized void close(long id){
        var c=active.remove(id);
        if(c==null)return;
        if(application!=null)application.disconnected(id,c.error);
        writer.closeConnection(id,c.info());
        if(history.size()>=256)history.removeFirst();
        history.addLast(c.snapshot(id,System.currentTimeMillis()));
        notice(id,"CLOSE",c.error);
    }
    synchronized void disconnect(long id){
        var c=active.get(id);
        if(c!=null && config.transport()!=Transport.UDP)c.channel.close();
    }
    public void data(long id,boolean outgoing,String kind,String metadata,byte[] payload){
        var detection=ProtocolDetector.detect(payload);
        var detail=new Observation(kind,metadata.length()>512?metadata.substring(0,512):metadata,
                detection.format(),detection.confidence(),detection.reason(),String.join(",",detection.alternatives()));
        synchronized(this){
            var c=active.get(id);
            if(c==null || ended){rejected(id,payload.length,"CLOSED");return;}
            c.last=System.currentTimeMillis();
            int size=payload.length;
            if(outgoing){sent++;outBytes+=size;c.out++;c.outSize+=size;}
            else{received++;inBytes+=size;c.in++;c.inSize+=size;}
            long seq=writer.observe(id,outgoing,detail,payload);
            if(seq==0){notice(id,"REJECTED","STORAGE");return;}
            var preview=writer.recording()?Arrays.copyOf(payload,Math.min(512,size)):null;
            bus.publish(new NetworkEvent(c.last,config.id(),writer.sessionId(),id,config.transport(),
                    outgoing,kind,detail.metadata(),size,seq,detail.format(),detail.confidence(),detail.reason(),detail.alternatives(),preview));
        }
    }
    public synchronized void tls(long id,String version,String cipher){
        var c=active.get(id);
        if(c!=null){
            c.tls=version;c.cipher=cipher;
            notice(id,"TLS",version+" "+cipher);
        }
    }
    public synchronized void error(long id,String code){
        var c=active.get(id);
        if(c!=null)c.error=code;
        else if(application!=null)application.refused(code);
        lastError=code;
        notice(id,"ERROR",code);
    }
    public synchronized void rejected(long id,int size,String code){
        if(ended)return;
        if(application!=null)application.refused(code);
        writer.reject(size);received++;inBytes+=size;
        var c=active.get(id);
        if(c!=null){c.error=code;c.in++;c.inSize+=size;c.last=System.currentTimeMillis();}
        lastError=code;notice(id,"REJECTED",code);
    }
    public boolean saturated(){return writer.saturated();}
    public void closed(){onFailure.run();}
    void notice(long id,String kind,String metadata){
        bus.publish(new NetworkEvent(System.currentTimeMillis(),config.id(),writer.sessionId(),id,
                config.transport(),false,kind,metadata,0,0,"","","","",null));
    }
    synchronized void peers(List<Peer> out){
        active.forEach((id,c)->out.add(c.snapshot(id,0)));
        out.addAll(history);
    }
    synchronized ListenerView view(State state,int port,long started,String error){
        long now=System.nanoTime(),elapsed=now-prior;
        if(elapsed>=250000000L){
            inRate=(inBytes-priorIn)*1e9/elapsed;outRate=(outBytes-priorOut)*1e9/elapsed;
            priorIn=inBytes;priorOut=outBytes;prior=now;
        }
        var stats=writer.stats();
        return new ListenerView(config,state,port,writer.sessionId(),started,
                !error.isEmpty()?error:!stats.error().isEmpty()?stats.error():lastError,stats,
                received,sent,inBytes,outBytes,ended?0:inRate,ended?0:outRate,writer.recording());
    }
    void finish(){
        synchronized(this){
            ended=true;
            for(var id:List.copyOf(active.keySet()))close(id);
        }
        writer.close();
        notice(0,"STOP",writer.stats().error());
    }
}
