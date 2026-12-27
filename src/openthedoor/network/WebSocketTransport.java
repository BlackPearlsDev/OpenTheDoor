package openthedoor.network;

import io.netty.channel.*;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.util.ReferenceCountUtil;

import static openthedoor.network.NettyTransport.*;

/** Store one payload per complete message. Frame records describe boundaries without duplicating payloads. */
final class WebSocketTransport extends SimpleChannelInboundHandler<WebSocketFrame> {
    private static final byte[] EMPTY = new byte[0];
    private final StreamLink link;
    private final boolean echo;
    private boolean closing;

    private WebSocketTransport(StreamLink link, boolean echo) {
        this.link = link;
        this.echo = echo;
    }

    static void connected(ChannelHandlerContext ctx, StreamLink link) {
        if (link.app != null) link.connect(ctx, new ListenerApplication.ReplyPort(ctx.channel(), answer -> {
            var body = Unpooled.wrappedBuffer(answer.bytes());
            return write(link, ctx, answer.binary() ? new BinaryWebSocketFrame(body) : new TextWebSocketFrame(body));
        }, () -> {
            if (ctx.channel().isActive())
                write(link, ctx, new CloseWebSocketFrame(1000, "")).addListener(ChannelFutureListener.CLOSE);
        }));
    }

    static void install(ChannelHandlerContext ctx, StreamLink link, ListenerConfig config) {
        var p = ctx.pipeline();
        p.addAfter(ctx.name(), "ws-frames", new FrameObserver(link, config.maxBytes()));
        p.addAfter("ws-frames", "ws-utf8", new Utf8FrameValidator());
        p.addAfter("ws-utf8", "ws-assembly", new WebSocketFrameAggregator(config.maxBytes()));
        p.addAfter("ws-assembly", "ws-messages", new WebSocketTransport(link, config.echo()));
    }

    private static String kind(WebSocketFrame frame) {
        if (frame instanceof TextWebSocketFrame) return "WS_TEXT";
        if (frame instanceof BinaryWebSocketFrame) return "WS_BINARY";
        if (frame instanceof PingWebSocketFrame) return "WS_PING";
        if (frame instanceof PongWebSocketFrame) return "WS_PONG";
        if (frame instanceof CloseWebSocketFrame) return "WS_CLOSE";
        return "WS_CONTINUATION";
    }

    private static String describe(WebSocketFrame frame) {
        return kind(frame) + " fin=" + frame.isFinalFragment() + " length=" + frame.content().readableBytes();
    }

    private static final class FrameObserver extends ChannelInboundHandlerAdapter {
        private final StreamLink link;
        private final int limit;
        private int fragments;
        private int total;
        private long wire;
        FrameObserver(StreamLink link, int limit) { this.link = link; this.limit = limit; }
        @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof WebSocketFrame frame) {
                link.read("WS_FRAME", describe(frame), EMPTY);
                int length = frame.content().readableBytes();
                // Client masking is mandatory. Account separately for interleaved control frames.
                long frameBytes = length + 6L + (length < 126 ? 0 : length < 65536 ? 2 : 8);
                long consumed;
                if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame
                        || frame instanceof ContinuationWebSocketFrame) {
                    total += length;
                    wire += frameBytes;
                    if (total > limit || ++fragments > 1024) {
                        ReferenceCountUtil.release(msg);
                        link.fail("SIZE_LIMIT");
                        write(link, ctx, new CloseWebSocketFrame(1009, "")).addListener(ChannelFutureListener.CLOSE);
                        return;
                    }
                    consumed = frame.isFinalFragment() ? wire : 0;
                    if (frame.isFinalFragment()) {
                        wire = 0;
                        fragments = 0;
                        total = 0;
                    }
                } else consumed = frameBytes;
                try { ctx.fireChannelRead(msg); }
                finally { link.budget.release(consumed); }
                return;
            }
            ctx.fireChannelRead(msg);
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) {
            if (fragments > 0) link.fail("WS_PROTOCOL");
            ctx.fireChannelInactive();
        }
    }

    @Override protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
        if (closing) return;
        byte[] bytes = snapshot(frame.content());
        link.read(kind(frame), "", bytes);
        if (frame instanceof CloseWebSocketFrame) {
            closing = true;
            write(link, ctx, frame.retain()).addListener(ChannelFutureListener.CLOSE);
        } else if (frame instanceof PingWebSocketFrame) {
            write(link, ctx, new PongWebSocketFrame(frame.content().retain()));
        } else if (link.app != null && (frame instanceof BinaryWebSocketFrame || frame instanceof TextWebSocketFrame)) {
            link.receive(ctx, bytes, frame instanceof BinaryWebSocketFrame, null);
        } else if (echo && (frame instanceof BinaryWebSocketFrame || frame instanceof TextWebSocketFrame)) {
            write(link, ctx, frame.retain());
        }
    }

    private static ChannelFuture write(StreamLink link, ChannelHandlerContext ctx, WebSocketFrame frame) {
        String kind = kind(frame);
        String meta = describe(frame);
        var result = ctx.newPromise();
        if (!AssemblyBudget.trackWrite(frame.content().readableBytes(), result)) {
            frame.release();
            link.fail("OVERLOAD");
            ctx.close();
            return result.setFailure(new java.util.concurrent.RejectedExecutionException("WebSocket response limit"));
        }
        byte[] sent = snapshot(frame.content());
        ctx.writeAndFlush(frame, result);
        link.sent(result, "WS_FRAME", meta, EMPTY);
        link.sent(result, kind, "", sent);
        return result;
    }
}
