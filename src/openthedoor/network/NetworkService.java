package openthedoor.network;

import java.net.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.nio.file.*;
import javax.net.ssl.SSLContext;
import openthedoor.capture.*;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.storage.*;

/**
 * One service per active project. Blocking control operations are serialized off the UI.
 * Each listener owns its own Netty channels, peer registry and bounded capture writer.
 * Event-loop callbacks never acquire the service control lock.
 */
public final class NetworkService implements AutoCloseable {
    private static final CaptureStats EMPTY=new CaptureStats(0,0,0,0,0,0,0,0,0,0,0,0,0,false,"");
    private static final class Slot {
        final ListenerConfig config;
        volatile State state=State.STOPPED;
        volatile String error="";
        volatile int port;
        volatile long started;
        volatile ConnectionManager manager;
        NettyTransport server;
        ListenerApplication application;
        void editable(){
            if(application!=null)throw new IllegalStateException("SCENARIO");
        }
        Slot(ListenerConfig c){config=c;port=c.port();}
        ListenerView view(){
            var m=manager;
            return m==null?new ListenerView(config,state,port,"",started,error,EMPTY,0,0,0,0,0,0,false)
                    :m.view(state,port,started,error);
        }
        boolean active(){return state==State.STARTING || state==State.RUNNING || state==State.STOPPING;}
    }
    private final Map<String,Slot> slots=new ConcurrentHashMap<>();
    private final ProjectStore store;
    private final Project project;
    private final NetworkEventBus bus=new NetworkEventBus();
    private final NetworkData data;
    private boolean closed,loaded;
    public NetworkService(ProjectStore store,Project project){
        this.store=store;this.project=project;data=new NetworkData(store,project);
    }
    public Project project(){return project;}
    private void usable(){if(closed)throw new IllegalStateException("CLOSED");}
    public synchronized void load(){
        usable();
        if(loaded)return;
        var list=data.load();
        if(list.size()>64)throw new IllegalStateException("LIMIT");
        for(var c:list)slots.put(c.id(),new Slot(c));
        loaded=true;
    }
    public boolean active(){return slots.values().stream().anyMatch(Slot::active);}
    private Slot slot(String id){
        var s=slots.get(id);
        if(s==null)throw new IllegalArgumentException("UNKNOWN_LISTENER");
        return s;
    }
    public ListenerView listener(String id){return slot(id).view();}
    public List<ListenerView> listeners(){
        return slots.values().stream().map(Slot::view)
                .sorted(Comparator.comparing((ListenerView v)->v.config().name(),String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(v->v.config().id())).toList();
    }
    public List<Peer> peers(){
        var result=new ArrayList<Peer>();
        for(var s:slots.values()){
            var manager=s.manager;
            if(manager!=null)manager.peers(result);
        }
        return List.copyOf(result);
    }
    public List<NetworkEvent> events(){return bus.snapshot();}
    public long evicted(){return bus.evicted();}
    public List<NetworkEvent> events(String session,long connection,long after){return data.events(session,connection,after);}
    public byte[] payload(String session,long seq,int offset,int size){return data.payload(session,seq,offset,size);}
    public List<Sessions.Summary> history(String id){return data.history(id);}
    public void link(long inquiry,String session,long seq){data.link(inquiry,session,seq);}
    public List<ObservationLink> links(long inquiry){return data.links(inquiry);}
    public synchronized void save(ListenerConfig c){
        load();
        var old=slots.get(c.id());
        if(old!=null)old.editable();
        if(old!=null && old.active())throw new IllegalStateException("ACTIVE");
        if(store.open(project.id()).archived())throw new IllegalStateException("ARCHIVED");
        data.save(c);
        slots.put(c.id(),new Slot(c));
    }
    public synchronized ListenerConfig duplicate(String id){
        slot(id).editable();
        String name=slot(id).config.name();
        var copy=slot(id).config.copy(name.substring(0,Math.min(name.length(),75))+" (2)");
        save(copy);
        return copy;
    }
    public synchronized void delete(String id){
        usable();
        slot(id).editable();
        if(slot(id).active())throw new IllegalStateException("ACTIVE");
        data.remove(id);
        slots.remove(id);
    }
    public void disconnect(String id,long connection){
        var m=slot(id).manager;
        if(m!=null)m.disconnect(connection);
    }
    static boolean available(InetAddress addr)throws SocketException {
        return addr.isAnyLocalAddress() || ((addr.isLoopbackAddress() || addr.isSiteLocalAddress()
                || addr.isLinkLocalAddress() || (addr instanceof Inet6Address && (addr.getAddress()[0]&0xfe)==0xfc))
                && NetworkInterface.getByInetAddress(addr)!=null);
    }
    private void validate(ListenerConfig c)throws Exception {
        if(!available(InetAddress.getByName(c.host())))throw new IllegalArgumentException("INTERFACE");
        if(!c.mockDir().isBlank() && c.transport().http()){
            Path base;
            try {base=openthedoor.net.http.MockFiles.localDirectory(c.mockDir());}
            catch(java.io.IOException e){throw new IllegalArgumentException("MOCK_ERROR");}
            if(!Files.isDirectory(base,LinkOption.NOFOLLOW_LINKS) || base.getParent()==null ||
                    store.root().toRealPath().startsWith(base.toRealPath()) ||
                    base.toRealPath().startsWith(store.root().resolve("projects").toRealPath()) ||
                    base.toRealPath().startsWith(store.root().resolve("backups").toRealPath()))
                throw new IllegalArgumentException("MOCK_ERROR");
            for(var slot:slots.values()){
                var file=slot.config.certificate();
                if(!file.isBlank() && Path.of(file).toAbsolutePath().normalize().startsWith(base))
                    throw new IllegalArgumentException("MOCK_ERROR");
            }
        }
        if(c.transport().secure() && c.certificate().isBlank())throw new IllegalArgumentException("CERTIFICATE");
    }

    /** Port zero is an OS allocation request. TCP and UDP port spaces are independent. */
    public synchronized void start(String id,boolean record,char[] password){
        load();
        var s=slot(id);
        s.editable();
        bind(s,record,password);
    }

    /** Temporary listener with normal capture history, never added to saved configurations. */
    public synchronized void startScenario(ListenerConfig c, boolean record, char[] password, ListenerApplication app){
        load();
        if(!c.host().equals("127.0.0.1") || c.echo() || !c.mockDir().isEmpty() || !c.mocks().isEmpty())
            throw new IllegalArgumentException("SCENARIO");
        var s=new Slot(c);
        s.application=Objects.requireNonNull(app);
        if(slots.putIfAbsent(c.id(),s)!=null)throw new IllegalArgumentException("ID");
        bind(s,record,password);
        if(s.state!=State.RUNNING){
            slots.remove(c.id(),s);
            throw new IllegalStateException(s.error);
        }
    }

    public synchronized void releaseScenario(String id,ListenerApplication owner){
        var s=slots.get(id);
        if(s==null || owner==null || owner!=s.application)return;
        stop(id);
        slots.remove(id,s);
    }

    private void bind(Slot s,boolean record,char[] password){
        if(s.active())return;
        var c=s.config;
        s.state=State.STARTING;s.started=System.currentTimeMillis();s.manager=null;s.port=c.port();s.error="";
        String phase="STORAGE";
        try {
            var current=store.open(project.id());
            if(current.archived())throw new IllegalArgumentException("ARCHIVED");
            if(slots.values().stream().filter(Slot::active).count()>16)throw new IllegalArgumentException("LIMIT");
            var props=new Properties();
            props.setProperty("savePackets",Boolean.toString(record));
            var cfg=ServerConfig.from(props);
            cfg.setCapture(new CaptureTarget(current.database(),current.id(),current.quotaBytes()));
            var logger=new SessionLogger(cfg,c.transport().name().toLowerCase(Locale.ROOT)+"-listen",8192,16*1024*1024);
            var events=new ConnectionManager(c,logger,bus,()->unexpected(s,logger.sessionId()));
            events.attach(s.application);
            s.manager=events;
            data.begin(logger.sessionId(),c);
            phase="INTERFACE";
            validate(c);
            phase="CERTIFICATE";
            SSLContext tls=c.transport().secure()?Certificates.server(Path.of(c.certificate()),password):null;
            phase="BIND";
            s.server=NettyTransport.bind(c,tls,events);
            s.port=s.server.port();
            phase="STORAGE";
            if(s.port!=c.port())data.bound(logger.sessionId(),s.port);
            events.notice(0,"START","");
            s.state=State.RUNNING;
        }catch(Exception e){
            if(e instanceof IllegalArgumentException && Set.of("INTERFACE","MOCK_ERROR","LIMIT","ARCHIVED","CERTIFICATE")
                    .contains(Objects.toString(e.getMessage(),"")))phase=e.getMessage();
            if(e instanceof BindException)phase="PORT_IN_USE";
            s.error=phase;
            if(s.manager!=null){
                s.manager.error(0,phase);
                s.manager.writer.failed(phase);
            }
            finish(s);
            s.state=State.FAILED;
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
        }
    }
    private void unexpected(Slot s,String session){
        Thread.startVirtualThread(()->{
            synchronized(this){
                if(s.state==State.RUNNING && s.manager.writer.sessionId().equals(session)){
                    s.error="CLOSED";
                    s.manager.writer.failed("CLOSED");
                    finish(s);
                    s.state=State.FAILED;
                }
            }
        });
    }
    private static void finish(Slot s){
        try {
            if(s.server!=null)s.server.close();
        }catch(RuntimeException e){s.error="CLOSED";}
        finally{
            s.server=null;
            if(s.manager!=null){
                s.manager.finish();
                if(s.error.isEmpty())s.error=s.manager.writer.stats().error();
            }
        }
    }
    public synchronized void stop(String id){
        var s=slot(id);
        if(!s.active())return;
        s.state=State.STOPPING;
        finish(s);
        s.state=s.error.isEmpty()?State.STOPPED:State.FAILED;
    }
    public synchronized void restart(String id,boolean record,char[] password){slot(id).editable();stop(id);start(id,record,password);}
    public synchronized void stopAll(){for(String id:slots.keySet())stop(id);}
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;
        stopAll();
        bus.clear();
    }
    public synchronized List<Check> diagnose(String id,char[] password){
        usable();
        var checks=NetworkDiagnostics.run(this,listener(id),password);
        data.checks(id,checks);
        return checks;
    }
    public synchronized String demo(){
        var c=ListenerConfig.local(Transport.TCP,0);
        save(c);
        start(c.id(),true,new char[0]);
        try(var client=new LocalTestClient(this,c.id(),new char[0])){
            var payload="{\"example\":\"OpenTheDoor\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var response=client.send(payload,false,"POST","/");
            if(!Arrays.equals(payload,response.body()))throw new IllegalStateException("RESPONSE");
            return c.id();
        }catch(Exception ex){
            stop(c.id());
            throw new IllegalStateException("DEMO",ex);
        }
    }
}
