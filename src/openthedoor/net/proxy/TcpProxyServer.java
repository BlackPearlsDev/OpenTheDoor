package openthedoor.net.proxy;

import openthedoor.config.ServerConfig;
import openthedoor.net.ListenerHandle;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;

public class TcpProxyServer {
    private final ServerConfig config;

    public TcpProxyServer(ServerConfig config) {
        this.config = config;
    }

    public ListenerHandle bind() throws InterruptedException {
        if (config.getTargetHost() == null || config.getTargetHost().isBlank()) {
            throw new IllegalArgumentException("targetHost is required for tcp-proxy mode");
        }
        if (config.getPort() == config.getTargetPort()) checkDestination();
        return ListenerHandle.bind(config, ListenerHandle.Mode.TCP_PROXY,
                (logger, group, readers) -> new TcpProxyInitializer(config, logger, group));
    }

    private void checkDestination() {
        try {
            InetAddress bind = InetAddress.getByName(config.getHost());
            for (InetAddress target : InetAddress.getAllByName(config.getTargetHost())) {
                if (target.isAnyLocalAddress() || target.equals(bind) || (bind.isAnyLocalAddress()
                        && (target.isLoopbackAddress() || NetworkInterface.getByInetAddress(target) != null))) {
                    throw new IllegalArgumentException("The proxy cannot forward to itself");
                }
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot verify the proxy destination", e);
        }
    }

    public void start() throws InterruptedException {
        bind().runUntilStopped();
    }
}
