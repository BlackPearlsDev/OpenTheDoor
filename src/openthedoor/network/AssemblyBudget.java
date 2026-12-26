package openthedoor.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.handler.codec.http.*;
import io.netty.util.ReferenceCountUtil;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bound pending HTTP bodies, inbound WebSocket records and asynchronous response bodies across
 * listeners. The total is a protocol budget, not the memory footprint of Netty or the JVM.
 */
final class AssemblyBudget extends ChannelInboundHandlerAdapter {
    static final long LIMIT = 64L << 20;
    private static final AtomicLong IN_FLIGHT = new AtomicLong();
    private final NettyTransport.StreamLink link;
    private long held;

    AssemblyBudget(NettyTransport.StreamLink link) { this.link = link; }

    private static boolean acquire(long bytes) {
        long current;
        do {
            current = IN_FLIGHT.get();
            if (bytes > LIMIT - current) return false;
        } while (!IN_FLIGHT.compareAndSet(current, current + bytes));
        return true;
    }

    /** Caller owns the message and releases it on rejection. */
    static boolean trackWrite(int bytes, ChannelPromise promise) {
        if (bytes == 0) return true;
        if (!acquire(bytes)) return false;
        promise.addListener(f -> IN_FLIGHT.addAndGet(-bytes));
        return true;
    }

    private boolean hold(int bytes) {
        if (!acquire(bytes)) return false;
        held += bytes;
        return true;
    }

    void release(long bytes) {
        long released = Math.min(held, bytes);
        held -= released;
        IN_FLIGHT.addAndGet(-released);
    }

    @Override public void channelInactive(ChannelHandlerContext ctx) {
        try { ctx.fireChannelInactive(); }
        finally { release(held); }
    }

    @Override public void handlerRemoved(ChannelHandlerContext ctx) { release(held); }

    // Before the HTTP codec, and after any TLS processing. The WS decoder may wait for
    // all bytes of a single frame, so charge inbound bytes before passing them to that decoder.
    @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (link.upgraded && msg instanceof ByteBuf bytes && !hold(bytes.readableBytes())) {
            ReferenceCountUtil.release(msg);
            link.fail("OVERLOAD");
            ctx.close();
            return;
        }
        ctx.fireChannelRead(msg);
    }

    ChannelHandler httpBodies() {
        return new ChannelInboundHandlerAdapter() {
            @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
                if (!(msg instanceof HttpContent content)) {
                    ctx.fireChannelRead(msg);
                    return;
                }
                if (!hold(content.content().readableBytes())) {
                    ReferenceCountUtil.release(content);
                    link.fail("OVERLOAD");
                    var failure = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.SERVICE_UNAVAILABLE);
                    HttpUtil.setContentLength(failure, 0);
                    HttpUtil.setKeepAlive(failure, false);
                    ctx.writeAndFlush(failure).addListener(ChannelFutureListener.CLOSE);
                    return;
                }
                try { ctx.fireChannelRead(msg); }
                finally { if (msg instanceof LastHttpContent) release(held); }
            }
        };
    }
}
