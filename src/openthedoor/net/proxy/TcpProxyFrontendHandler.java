package openthedoor.net.proxy;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.channel.socket.nio.NioSocketChannel;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.net.CaptureFlow;

public class TcpProxyFrontendHandler extends ChannelInboundHandlerAdapter {
    private final ServerConfig config;
    private final SessionLogger logger;
    private final EventLoopGroup workerGroup;
    private Channel outboundChannel;

    public TcpProxyFrontendHandler(ServerConfig config, SessionLogger logger, EventLoopGroup workerGroup) {
        this.config = config;
        this.logger = logger;
        this.workerGroup = workerGroup;
    }

    @Override
    public void channelActive(final ChannelHandlerContext ctx) {
        final Channel inboundChannel = ctx.channel();
        System.out.println("[PROXY] Client connected");

        Bootstrap b = new Bootstrap();
        b.group(workerGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.AUTO_READ, false)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10000)
                .handler(new TcpProxyBackendHandler(inboundChannel, logger));

        ChannelFuture f = b.connect(config.getTargetHost(), config.getTargetPort());
        outboundChannel = f.channel();
        f.addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                if (!inboundChannel.isActive()) {
                    future.channel().close();
                } else {
                    System.out.println("[PROXY] Connected to target");
                    CaptureFlow.readWhenReady(inboundChannel, logger);
                }
            } else {
                System.err.println("[PROXY] Target connection failed: " + future.cause().getClass().getSimpleName());
                inboundChannel.close();
            }
        });
    }

    @Override
    public void channelRead(final ChannelHandlerContext ctx, Object msg) {
        if (outboundChannel == null || !outboundChannel.isActive()) {
            ((ByteBuf) msg).release();
            return;
        }

        ByteBuf buf = (ByteBuf) msg;
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        logger.tryLogPacket(CaptureFlow.id(ctx.channel()), TrafficDirection.CLIENT_TO_SERVER,
                ctx.channel().remoteAddress(), outboundChannel.remoteAddress(), bytes);

        outboundChannel.writeAndFlush(buf).addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) CaptureFlow.readWhenReady(ctx.channel(), logger);
            else future.channel().close();
        });
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        System.out.println("[PROXY] Client disconnected");
        closeOnFlush(outboundChannel);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        System.err.println("[PROXY] Frontend exception: " + cause.getClass().getSimpleName());
        closeOnFlush(ctx.channel());
    }

    static void closeOnFlush(Channel ch) {
        if (ch == null) return;
        if (ch.isActive()) ch.writeAndFlush(io.netty.buffer.Unpooled.EMPTY_BUFFER).addListener(ChannelFutureListener.CLOSE);
        else ch.close();
    }
}
