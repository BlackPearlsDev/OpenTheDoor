package openthedoor.network;

import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import openthedoor.network.ListenerApplication.ReplyPort;
import io.netty.channel.*;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.DatagramPacket;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioDatagramChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.TooLongFrameException;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslHandshakeCompletionEvent;
import io.netty.handler.ssl.SslHandshakeTimeoutException;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import io.netty.util.concurrent.ImmediateEventExecutor;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Owns one listening socket and its channels. Bind and close run outside the event loops. */
public final class NettyTransport implements AutoCloseable {
    private final ListenerConfig config;
    private final TransportEvents events;
    private final SSLContext tls;
    private final NioEventLoopGroup workers;
    private final ThreadPoolExecutor files;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicInteger active = new AtomicInteger();
    private final ChannelGroup children = new DefaultChannelGroup(ImmediateEventExecutor.INSTANCE, true);
    private Channel server;

    private NettyTransport(ListenerConfig config, SSLContext tls, TransportEvents events) {
        this.config = Objects.requireNonNull(config);
        this.events = Objects.requireNonNull(events);
        this.tls = config.transport().secure() ? Objects.requireNonNull(tls, "TLS") : null;
        workers = new NioEventLoopGroup(config.transport() == Transport.UDP ? 1 : 2,
                Thread.ofPlatform().name("otd-" + config.transport() + "-", 0).factory());
        files = config.transport().http() && !config.mockDir().isBlank()
                ? new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(16),
                    Thread.ofPlatform().name("otd-mock-", 0).daemon().factory(), new ThreadPoolExecutor.AbortPolicy())
                : null;
    }

    public static NettyTransport bind(ListenerConfig config, SSLContext tls, TransportEvents events) throws Exception {
        var handle = new NettyTransport(config, tls, events);
        boolean bound = false;
        try {
            var address = new InetSocketAddress(config.host(), config.port());
            ChannelFuture future = config.transport() == Transport.UDP ? handle.datagrams(address) : handle.streams(address);
            handle.server = future.channel();
            future.sync();
            handle.server.closeFuture().addListener(f -> {
                if (!handle.stopping.get()) events.closed();
            });
            bound = true;
            return handle;
        } finally {
            if (!bound) handle.close();
        }
    }

    public int port() { return ((InetSocketAddress) server.localAddress()).getPort(); }

    private ChannelFuture streams(InetSocketAddress address) {
        return new ServerBootstrap().group(workers).channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 128)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.RCVBUF_ALLOCATOR,
                        new FixedRecvByteBufAllocator(Math.min(16384, config.maxBytes())))
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override protected void initChannel(SocketChannel child) {
                        if (stopping.get()) { child.close(); return; }
                        if (active.incrementAndGet() > config.maxConnections()) {
                            active.decrementAndGet();
                            events.error(0, "LIMIT");
                            child.close();
                            return;
                        }
                        child.closeFuture().addListener(f -> active.decrementAndGet());
                        children.add(child);
                        if (!child.isOpen()) return;
                        var link = new StreamLink(events);
                        var p = child.pipeline();
                        p.addLast(link, new ReadTimeoutHandler(config.timeoutSeconds()),
                                new WriteTimeoutHandler(config.timeoutSeconds()));
                        if (config.transport() == Transport.TCP) {
                            p.addLast(new TcpReader(link, config.echo()));
                        } else {
                            p.addLast(new Preface(link, tls != null));
                            if (tls != null) {
                                var engine = tls.createSSLEngine();
                                engine.setUseClientMode(false);
                                engine.setEnabledProtocols(config.tlsVersion().equals("AUTO")
                                        ? new String[]{"TLSv1.3", "TLSv1.2"} : new String[]{config.tlsVersion()});
                                var ssl = new SslHandler(engine);
                                ssl.setHandshakeTimeout(Math.min(15, config.timeoutSeconds()), TimeUnit.SECONDS);
                                p.addLast(ssl);
                            }
                            HttpTransport.install(p, config, link, files);
                        }
                        p.addLast(new Errors(link, config.transport().websocket()));
                    }
                }).bind(address);
    }

    private ChannelFuture datagrams(InetSocketAddress address) {
        // Receive the whole UDP payload before applying the application limit. A shorter receive
        // buffer could silently turn an oversized datagram into a valid-looking prefix.
        return new Bootstrap().group(workers).channel(NioDatagramChannel.class)
                .option(ChannelOption.RCVBUF_ALLOCATOR, new FixedRecvByteBufAllocator(65535))
                .option(ChannelOption.SO_RCVBUF, 1 << 20)
                .option(ChannelOption.SO_BROADCAST, false)
                .handler(new Datagrams()).bind(address);
    }

    @Override public synchronized void close() {
        if (!stopping.compareAndSet(false, true)) return;
        try {
            if (server != null) server.close().awaitUninterruptibly();
            children.close().awaitUninterruptibly();
        } finally {
            if (files != null) {
                files.shutdownNow();
                try { files.awaitTermination(2, TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            workers.shutdownGracefully(0, 5, TimeUnit.SECONDS).awaitUninterruptibly();
        }
    }

    static byte[] snapshot(ByteBuf buffer) {
        byte[] copy = new byte[buffer.readableBytes()];
        buffer.getBytes(buffer.readerIndex(), copy);
        return copy;
    }

    /** Per-channel state stays on its event loop. Recheck pressure without blocking it. */
    static final class StreamLink extends ChannelInboundHandlerAdapter {
        final TransportEvents events;
        final ListenerApplication app;
        final AssemblyBudget budget = new AssemblyBudget(this);
        long id;
        boolean readingFile, upgraded;
        private boolean retry, failed;

        StreamLink(TransportEvents events) { this.events = events; app = events.application(); }

        void connect(ChannelHandlerContext ctx, ReplyPort port) {
            if (app != null && !app.connected(id, port)) {
                fail("SESSION_LIMIT");
                ctx.close();
            }
        }

        void receive(ChannelHandlerContext ctx, byte[] bytes, boolean binary, ListenerApplication.Http http) {
            if (app != null && !app.receive(id, bytes, binary, http)) {
                fail("OVERLOAD");
                ctx.close();
            }
        }

        @Override public void channelActive(ChannelHandlerContext ctx) {
            var ch = ctx.channel();
            id = events.open(ch, (InetSocketAddress) ch.remoteAddress());
            if (id == 0) { ctx.close(); return; }
            pressure(ch);
            ctx.fireChannelActive();
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) {
            try { ctx.fireChannelInactive(); }
            finally { if (id != 0) events.close(id); }
        }

        @Override public void channelReadComplete(ChannelHandlerContext ctx) {
            pressure(ctx.channel());
            ctx.fireChannelReadComplete();
        }

        @Override public void channelWritabilityChanged(ChannelHandlerContext ctx) {
            pressure(ctx.channel());
            ctx.fireChannelWritabilityChanged();
        }

        void pressure(Channel ch) {
            if (!ch.isActive()) return;
            boolean ready = !readingFile && ch.isWritable() && !events.saturated() && (app == null || !app.busy(id));
            if (ch.config().isAutoRead() != ready) ch.config().setAutoRead(ready);
            if (!ready && !retry) {
                retry = true;
                ch.eventLoop().schedule(() -> { retry = false; pressure(ch); }, 10, TimeUnit.MILLISECONDS);
            }
        }

        void fail(String code) {
            if (!failed) events.error(id, code);
            failed = true;
        }

        void read(String kind, String detail, byte[] bytes) {
            events.data(id, false, kind, detail, bytes);
        }

        void sent(ChannelFuture future, String kind, String detail, byte[] bytes) {
            future.addListener((ChannelFutureListener) f -> {
                if (f.isSuccess()) events.data(id, true, kind, detail, bytes);
                else { fail("WRITE_FAILED"); f.channel().close(); }
            });
        }
    }

    private static final class TcpReader extends SimpleChannelInboundHandler<ByteBuf> {
        private final StreamLink link;
        private final boolean echo;
        TcpReader(StreamLink link, boolean echo) { this.link = link; this.echo = echo; }
        @Override public void channelActive(ChannelHandlerContext ctx) {
            if (link.app != null) link.connect(ctx, new ReplyPort(ctx.channel(), answer -> {
                var write = ctx.writeAndFlush(Unpooled.wrappedBuffer(answer.bytes()));
                link.sent(write, "TCP_FRAGMENT", "", answer.bytes());
                return write;
            }, ctx::close));
            ctx.fireChannelActive();
        }
        @Override protected void channelRead0(ChannelHandlerContext ctx, ByteBuf buf) {
            byte[] bytes = snapshot(buf);
            link.read("TCP_FRAGMENT", "", bytes);
            link.receive(ctx, bytes, true, null);
            if (echo) {
                byte[] sent = snapshot(buf);
                link.sent(ctx.writeAndFlush(buf.retain()), "TCP_FRAGMENT", "", sent);
            }
        }
    }

    /** Detect an immediately incompatible preface and discard it without logging any input. */
    private static final class Preface extends ByteToMessageDecoder {
        private final StreamLink link;
        private final boolean secure;
        Preface(StreamLink link, boolean secure) { this.link = link; this.secure = secure; }
        @Override protected void decode(ChannelHandlerContext ctx, ByteBuf buf, List<Object> out) {
            if (buf.readableBytes() < 5) return;
            int start = buf.readerIndex();
            boolean record = buf.getUnsignedByte(start) == 22 && buf.getUnsignedByte(start + 1) == 3;
            if (record != secure) {
                boolean http = secure && Set.of("GET ", "POST", "HEAD", "PUT ", "PATC", "DELE", "OPTI")
                        .contains(buf.toString(start, 4, java.nio.charset.StandardCharsets.US_ASCII));
                link.fail(secure ? http ? "HTTP_TO_TLS" : "TLS_HANDSHAKE" : "TLS_TO_HTTP");
                buf.skipBytes(buf.readableBytes());
                ctx.close();
            } else {
                // Removing a ByteToMessageDecoder forwards its unread cumulation once.
                ctx.pipeline().remove(this);
            }
        }
    }

    private static final class Errors extends ChannelInboundHandlerAdapter {
        private final StreamLink link;
        private final boolean websocket;
        Errors(StreamLink link, boolean websocket) { this.link = link; this.websocket = websocket; }
        @Override public void userEventTriggered(ChannelHandlerContext ctx, Object event) {
            if (event instanceof SslHandshakeCompletionEvent result) {
                if (result.isSuccess()) {
                    var session = ctx.pipeline().get(SslHandler.class).engine().getSession();
                    link.events.tls(link.id, session.getProtocol(), session.getCipherSuite());
                } else {
                    link.fail(result.cause() instanceof SslHandshakeTimeoutException ? "TLS_TIMEOUT" : "TLS_HANDSHAKE");
                    ctx.close();
                }
            }
            ctx.fireUserEventTriggered(event);
        }
        @Override public void exceptionCaught(ChannelHandlerContext ctx, Throwable ex) {
            Throwable cause = ex instanceof DecoderException && ex.getCause() != null ? ex.getCause() : ex;
            link.fail(cause instanceof io.netty.handler.timeout.TimeoutException ? "TIMEOUT"
                    : cause instanceof SslHandshakeTimeoutException ? "TLS_TIMEOUT"
                    : cause instanceof SSLException ? "TLS_HANDSHAKE"
                    : ex instanceof TooLongFrameException ? "SIZE_LIMIT"
                    : websocket && link.upgraded ? "WS_PROTOCOL"
                    : ex instanceof DecoderException ? "HTTP_INVALID" : "READ_FAILED");
            ctx.close();
        }
    }

    /** A datagram peer is a bounded, expiring endpoint entry. There is only one channel. */
    private final class Datagrams extends SimpleChannelInboundHandler<DatagramPacket> {
        private record Remote(long id, long last) {}
        private final Map<InetSocketAddress, Remote> peers = new LinkedHashMap<>();
        private ScheduledFuture<?> timer;
        @Override public void channelActive(ChannelHandlerContext ctx) {
            timer = ctx.executor().scheduleAtFixedRate(this::expire, 1, 1, TimeUnit.SECONDS);
        }
        private void expire() {
            long now = System.nanoTime();
            peers.values().removeIf(remote -> {
                if (now - remote.last() < TimeUnit.SECONDS.toNanos(config.timeoutSeconds())) return false;
                if (events.application() != null) events.error(remote.id(), "TIMEOUT");
                events.close(remote.id());
                return true;
            });
        }
        @Override protected void channelRead0(ChannelHandlerContext ctx, DatagramPacket datagram) {
            var sender = datagram.sender();
            var content = datagram.content();
            int bytes = content.readableBytes();
            if (bytes > config.maxBytes()) {
                events.rejected(0, bytes, "DATAGRAM_LIMIT");
                return;
            }
            Remote peer = peers.get(sender);
            if (peer == null && peers.size() >= config.maxConnections()) expire();
            long id = peer != null ? peer.id() : peers.size() >= config.maxConnections()
                    ? 0 : events.open(ctx.channel(), sender);
            if (id == 0) { events.rejected(0, bytes, "LIMIT"); return; }
            peers.put(sender, new Remote(id, System.nanoTime()));
            byte[] packet = snapshot(content);
            events.data(id, false, "UDP_DATAGRAM", "", packet);
            var app = events.application();
            if (app != null) {
                if (peer == null && !app.connected(id, udpPort(ctx, sender, id))) {
                    events.error(id, "SESSION_LIMIT");
                    remove(sender, id);
                } else if (!app.receive(id, packet, true, null)) {
                    events.error(id, "OVERLOAD");
                    remove(sender, id);
                }
                return;
            }
            if (config.echo()) {
                if (!ctx.channel().isWritable()) { events.error(id, "OVERLOAD"); return; }
                byte[] sent = snapshot(content);
                ctx.writeAndFlush(new DatagramPacket(content.retain(), sender)).addListener(f -> {
                    if (f.isSuccess()) events.data(id, true, "UDP_DATAGRAM", "", sent);
                    else events.error(id, "WRITE_FAILED");
                });
            }
        }
        private boolean current(InetSocketAddress sender, long id) {
            var peer = peers.get(sender);
            return peer != null && peer.id() == id;
        }
        private void remove(InetSocketAddress sender, long id) {
            if (current(sender, id)) {
                peers.remove(sender);
                events.close(id);
            }
        }
        private ReplyPort udpPort(ChannelHandlerContext ctx, InetSocketAddress sender, long id) {
            return new ReplyPort(ctx.channel(), answer -> {
                if (!current(sender, id) || answer.bytes().length > 65507)
                    return ctx.newFailedFuture(new IllegalStateException("DATAGRAM"));
                var write = ctx.writeAndFlush(new DatagramPacket(Unpooled.wrappedBuffer(answer.bytes()), sender));
                write.addListener(f -> {
                    if (f.isSuccess()) events.data(id, true, "UDP_DATAGRAM", "", answer.bytes());
                    else events.error(id, "WRITE_FAILED");
                });
                return write;
            }, () -> remove(sender, id));
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) {
            if (timer != null) timer.cancel(false);
            peers.values().forEach(p -> events.close(p.id()));
            peers.clear();
        }
        @Override public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            events.error(0, "READ_FAILED");
        }
    }
}
