package openthedoor.net.proxy;

import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.net.CaptureFlow;

public class TcpProxyBackendHandler extends ChannelInboundHandlerAdapter {
    private final Channel inboundChannel;
    private final SessionLogger logger;

    public TcpProxyBackendHandler(Channel inboundChannel, SessionLogger logger) {
        this.inboundChannel = inboundChannel;
        this.logger = logger;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        CaptureFlow.readWhenReady(ctx.channel(), logger);
    }

    @Override
    public void channelRead(final ChannelHandlerContext ctx, Object msg) {
        ByteBuf buf = (ByteBuf) msg;
        byte[] bytes = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), bytes);
        logger.tryLogPacket(CaptureFlow.id(inboundChannel), TrafficDirection.SERVER_TO_CLIENT,
                ctx.channel().remoteAddress(), inboundChannel.remoteAddress(), bytes);

        inboundChannel.writeAndFlush(buf).addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) CaptureFlow.readWhenReady(ctx.channel(), logger);
            else future.channel().close();
        });
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        TcpProxyFrontendHandler.closeOnFlush(inboundChannel);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        System.err.println("[PROXY] Backend exception: " + cause.getClass().getSimpleName());
        TcpProxyFrontendHandler.closeOnFlush(ctx.channel());
    }
}
