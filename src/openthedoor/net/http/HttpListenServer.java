package openthedoor.net.http;

import openthedoor.config.ServerConfig;
import openthedoor.net.ListenerHandle;

public class HttpListenServer {
    private final ServerConfig config;

    public HttpListenServer(ServerConfig config) {
        this.config = config;
    }

    public ListenerHandle bind() throws InterruptedException {
        return ListenerHandle.bind(config, ListenerHandle.Mode.HTTP_LISTEN,
                (logger, group, readers) -> new HttpListenInitializer(config, logger, readers));
    }

    public void start() throws InterruptedException {
        bind().runUntilStopped();
    }
}
