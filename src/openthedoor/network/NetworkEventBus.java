package openthedoor.network;

import java.util.ArrayDeque;
import java.util.List;

/** A lossy window for display only. Capture and commit counters do not depend on this ring. */
final class NetworkEventBus {
    private final ArrayDeque<NetworkEvent> entries=new ArrayDeque<>();
    private long evicted;
    synchronized void publish(NetworkEvent e){
        if(entries.size()>=1500){entries.removeFirst();evicted++;}
        entries.addLast(e);
    }
    synchronized List<NetworkEvent> snapshot(){return List.copyOf(entries);}
    synchronized long evicted(){return evicted;}
    synchronized void clear(){entries.clear();evicted=0;}
}
