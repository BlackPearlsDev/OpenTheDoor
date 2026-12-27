package openthedoor.discovery;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Callable;
import openthedoor.storage.*;
import openthedoor.discovery.Discovery.Options;
import openthedoor.discovery.nativecap.Npcap;

/** One authorized live source and one offline analysis can run independently in each open project. */
public final class CaptureService implements AutoCloseable {
    private final DiscoveryStore data;
    private volatile CaptureJob live,offline;
    private boolean closed;
    public CaptureService(ProjectStore store,Project project){data=new DiscoveryStore(store,project);}
    public DiscoveryStore data(){return data;}
    private static boolean busy(CaptureJob job){return job!=null && job.progress().active();}
    public boolean active(){return busy(live)||busy(offline);}
    public CaptureJob liveJob(){return live;}
    public CaptureJob fileJob(){return offline;}
    private void check(boolean network){
        if(closed || busy(network?live:offline))throw new IllegalStateException("BUSY");
    }
    public synchronized CaptureJob file(Path path,boolean copy){
        check(false);
        return offline=data.start("FILE",Objects.requireNonNull(path),"","",Options.file(copy),"");
    }
    public synchronized CaptureJob resume(String id){
        check(false);
        return offline=data.start("FILE",null,"","",Options.file(false),Objects.requireNonNull(id));
    }
    public synchronized CaptureJob demo(){
        check(false);
        return offline=data.start("DEMO",null,"","",Options.file(true),"");
    }
    public synchronized CaptureJob live(String device,String filter,Options options){
        check(true);
        return live=data.start("LIVE",null,Objects.requireNonNull(device),Npcap.validate(filter),Objects.requireNonNull(options),"");
    }
    public synchronized CaptureJob withProcessNames(String device,String filter,Options options,Path selected){
        check(true);
        return live=data.withProcessNames(device,Npcap.validate(filter),options,selected);
    }
    /** The caller supplies an authorised local stream, opened off the UI thread. */
    public synchronized CaptureJob android(String deviceKey,String packageName,Options options,Callable<InputStream> connect){
        check(true);
        return live=data.android(deviceKey,packageName,options,connect);
    }
    public synchronized void stopAll(){
        if(live!=null)live.stop();
        if(offline!=null)offline.stop();
    }
    public synchronized void close(){
        closed=true;stopAll();
        if(live!=null)live.await();
        if(offline!=null)offline.await();
    }
}
