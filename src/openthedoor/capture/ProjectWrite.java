package openthedoor.capture;

import java.nio.file.Path;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fair admission before SQLite begins a write. One in-process queue per stripe.
 * A slow fsync on another local listener must not consume this writer's busy_timeout.
 * Only workers participate. Readers and network callbacks never acquire a permit.
 */
public final class ProjectWrite implements AutoCloseable {
    private static final ReentrantLock[] LOCKS=new ReentrantLock[64];
    static {
        for(int i=0;i<LOCKS.length;i++)LOCKS[i]=new ReentrantLock(true);
    }
    private final ReentrantLock lock;

    private ProjectWrite(Path file){
        lock=LOCKS[Math.floorMod(file.toAbsolutePath().normalize().hashCode(),LOCKS.length)];
        lock.lock();
    }
    public static ProjectWrite acquire(Path file){return new ProjectWrite(file);}
    @Override public void close(){lock.unlock();}
}
