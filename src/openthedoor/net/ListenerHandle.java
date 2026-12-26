package openthedoor.net;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.netty.util.concurrent.EventExecutorGroup;
import io.netty.util.concurrent.RejectedExecutionHandlers;
import openthedoor.capture.CaptureStats;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;

import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;

/** Owns a bound socket, its child channels, the mock workers and the recording queue. */
public final class ListenerHandle implements AutoCloseable {
    public enum Mode { TCP_LISTEN, HTTP_LISTEN, TCP_PROXY }

    @FunctionalInterface
    public interface Pipeline {
        ChannelInitializer<SocketChannel> create(SessionLogger logger, EventLoopGroup group, EventExecutorGroup mockReaders);
    }

    private final SessionLogger logger;
    private final EventLoopGroup group;
    private final EventExecutorGroup mockReaders;
    private Channel server;
    private boolean closed;

    private ListenerHandle(ServerConfig config, Mode mode) {
        logger = new SessionLogger(config, mode.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
        group = new NioEventLoopGroup(2);
        mockReaders = mode == Mode.HTTP_LISTEN
                ? new DefaultEventExecutorGroup(2, Thread.ofPlatform().name("openthedoor-mocks-", 0).factory(),
                        16, RejectedExecutionHandlers.reject())
                : null;
    }

    public static ListenerHandle bind(ServerConfig config, Mode mode, Pipeline pipeline) throws InterruptedException {
        ListenerHandle handle = new ListenerHandle(config, mode);
        try {
            handle.server = new ServerBootstrap()
                    .group(handle.group)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        private final ChannelInitializer<SocketChannel> protocol =
                                pipeline.create(handle.logger, handle.group, handle.mockReaders);
                        @Override protected void initChannel(SocketChannel child) {
                            child.pipeline().addLast(new CaptureFlow(handle.logger), protocol);
                        }
                    })
                    .option(ChannelOption.SO_BACKLOG, mode == Mode.HTTP_LISTEN ? 128 : 1024)
                    .childOption(ChannelOption.AUTO_READ, mode != Mode.TCP_PROXY)
                    .childOption(ChannelOption.SO_KEEPALIVE, true)
                    .childOption(ChannelOption.TCP_NODELAY, true)
                    .bind(new InetSocketAddress(config.getHost(), config.getPort())).sync().channel();
            System.out.printf("[BOOT] %s listening on %s:%d%n", mode, config.getHost(), handle.port());
            if (mode == Mode.HTTP_LISTEN) System.out.println("[BOOT] Plain HTTP only. TLS is not enabled.");
            return handle;
        } finally {
            if (handle.server == null) {
                handle.logger.bindFailed();
                handle.close();
            }
        }
    }

    public int port() { return ((InetSocketAddress) server.localAddress()).getPort(); }
    public String sessionId() { return logger.sessionId(); }
    public CaptureStats stats() { return logger.stats(); }
    public long events() { return logger.events(); }
    public long bytes() { return logger.bytes(); }
    public long droppedEvents() { return logger.droppedEvents(); }

    public void awaitClose() throws InterruptedException {
        server.closeFuture().sync();
    }

    /** Blocking CLI lifecycle. GUI callers should use bind() and close() on their worker thread. */
    public void runUntilStopped() throws InterruptedException {
        Thread hook = new Thread(this::close, "openthedoor-shutdown");
        try (this) {
            Runtime.getRuntime().addShutdownHook(hook);
            awaitClose();
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException shuttingDown) {
                // Already shutting down.
            }
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (server != null) server.close().awaitUninterruptibly();
        group.shutdownGracefully(0, 5, TimeUnit.SECONDS).awaitUninterruptibly();
        if (mockReaders != null) mockReaders.shutdownGracefully(0, 5, TimeUnit.SECONDS).awaitUninterruptibly();
        logger.close();
    }
}
