package openthedoor.net.tcp;

import openthedoor.config.ServerConfig;
import openthedoor.net.ListenerHandle;

public class TcpListenServer {
    private final ServerConfig config;

    public TcpListenServer(ServerConfig config) {
        this.config = config;
    }

    public ListenerHandle bind() throws InterruptedException {
        return ListenerHandle.bind(config, ListenerHandle.Mode.TCP_LISTEN,
                (logger, group, readers) -> new TcpListenInitializer(config, logger));
    }

    public void start() throws InterruptedException {
        bind().runUntilStopped();
    }
}
