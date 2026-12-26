package openthedoor.net;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.AttributeKey;
import openthedoor.log.SessionLogger;

import java.util.concurrent.TimeUnit;

/** Attach one local ID per accepted client, including both directions of a proxy exchange. */
public final class CaptureFlow extends ChannelInboundHandlerAdapter {
    private static final AttributeKey<Long> CONNECTION = AttributeKey.valueOf(CaptureFlow.class, "connection");
    private final SessionLogger logger;
    private boolean automatic;

    public CaptureFlow(SessionLogger logger) { this.logger = logger; }

    public static long id(Channel channel) {
        Long value = channel.attr(CONNECTION).get();
        return value == null ? 0 : value;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        ctx.channel().attr(CONNECTION).set(logger.openConnection());
        automatic = ctx.channel().config().isAutoRead();
        pauseIfNeeded(ctx.channel());
        ctx.fireChannelActive();
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        long connection = id(ctx.channel());
        if (connection != 0) logger.closeConnection(connection);
        ctx.fireChannelInactive();
    }

    @Override
    public void channelReadComplete(ChannelHandlerContext ctx) {
        pauseIfNeeded(ctx.channel());
        ctx.fireChannelReadComplete();
    }

    private void pauseIfNeeded(Channel channel) {
        if (automatic && channel.config().isAutoRead() && logger.saturated()) {
            channel.config().setAutoRead(false);
            resume(channel, logger, true);
        }
    }

    /** The proxy already reads manually after successful forwarding. Retain that contract. */
    public static void readWhenReady(Channel channel, SessionLogger logger) {
        resume(channel, logger, false);
    }

    private static void resume(Channel channel, SessionLogger logger, boolean automatic) {
        if (!channel.isActive()) return;
        if (logger.saturated()) {
            channel.eventLoop().schedule(() -> resume(channel, logger, automatic), 10, TimeUnit.MILLISECONDS);
        } else if (automatic) {
            channel.config().setAutoRead(true);
        } else {
            channel.read();
        }
    }
}
