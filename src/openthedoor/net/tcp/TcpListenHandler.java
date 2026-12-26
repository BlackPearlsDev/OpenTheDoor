package openthedoor.net.tcp;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.net.CaptureFlow;

public class TcpListenHandler extends SimpleChannelInboundHandler<ByteBuf> {
    private final SessionLogger logger;

    public TcpListenHandler(ServerConfig config, SessionLogger logger) {
        this.logger = logger;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        System.out.println("[TCP] Client connected");
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        System.out.println("[TCP] Client disconnected");
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) {
        byte[] bytes = new byte[msg.readableBytes()];
        msg.getBytes(msg.readerIndex(), bytes);
        logger.tryLogPacket(CaptureFlow.id(ctx.channel()), TrafficDirection.CLIENT_TO_LISTENER,
                ctx.channel().remoteAddress(), ctx.channel().localAddress(), bytes);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        System.err.println("[TCP] " + cause.getClass().getSimpleName());
        ctx.close();
    }
}
