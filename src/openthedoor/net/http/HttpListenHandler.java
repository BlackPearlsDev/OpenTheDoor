package openthedoor.net.http;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.*;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;
import openthedoor.log.TrafficDirection;
import openthedoor.net.CaptureFlow;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

public class HttpListenHandler extends SimpleChannelInboundHandler<FullHttpRequest> {
    private static final Set<String> METHODS = Set.of("GET", "POST", "HEAD", "PUT", "DELETE", "PATCH", "OPTIONS");
    private final MockFiles mocks;
    private final SessionLogger logger;

    public HttpListenHandler(ServerConfig config, SessionLogger logger) {
        this.mocks = new MockFiles(config);
        this.logger = logger;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) {
        String method = METHODS.contains(request.method().name()) ? request.method().name() : "OTHER";
        int size = request.content().readableBytes();
        // Keep only a synthetic request line and the length. Credentials can occur in any URI or header.
        String header = method + " /[redacted] " + request.protocolVersion().text() + "\r\nContent-Length: " + size;
        long connection = CaptureFlow.id(ctx.channel());
        logger.logHttp(connection, TrafficDirection.HTTP_REQUEST, ctx.channel().remoteAddress(), ctx.channel().localAddress(),
                dump(header, request.content()), size, "HTTP " + method);

        boolean valid = request.decoderResult().isSuccess();
        MockFiles.Reply mock = valid ? mocks.resolve(request.uri()) : MockFiles.Reply.error(400);
        boolean noBody = mock.status() == 204 || mock.status() == 205 || mock.status() == 304;
        boolean head = request.method().equals(HttpMethod.HEAD);
        boolean keepAlive = valid && HttpUtil.isKeepAlive(request);
        FullHttpResponse response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                HttpResponseStatus.valueOf(mock.status()),
                noBody || head ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(mock.body()));
        response.headers().set(HttpHeaderNames.CONTENT_TYPE, mock.contentType());
        if (!noBody) HttpUtil.setContentLength(response, mock.body().length);
        if (mock.status() == 205) HttpUtil.setContentLength(response, 0);
        response.headers().set(HttpHeaderNames.CONNECTION, keepAlive ? HttpHeaderValues.KEEP_ALIVE : HttpHeaderValues.CLOSE);

        StringBuilder headers = new StringBuilder("HTTP/1.1 ").append(response.status());
        response.headers().forEach(h -> headers.append("\r\n").append(h.getKey()).append(": ").append(h.getValue()));
        int bodyBytes = response.content().readableBytes();
        byte[] responseDump = dump(headers.toString(), response.content());
        ChannelFuture write = ctx.writeAndFlush(response);
        write.addListener(future -> {
            if (future.isSuccess()) {
                logger.logHttp(connection, TrafficDirection.HTTP_RESPONSE, ctx.channel().localAddress(), ctx.channel().remoteAddress(),
                        responseDump, bodyBytes, "HTTP " + mock.status());
            } else {
                System.err.println("[HTTP] Response write failed");
                ctx.close();
            }
        });
        if (!keepAlive) write.addListener(ChannelFutureListener.CLOSE);
    }

    private byte[] dump(String headers, ByteBuf body) {
        if (!logger.recording()) return null;
        byte[] prefix = logger.managed() ? new byte[0] : (headers + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1);
        byte[] data = Arrays.copyOf(prefix, prefix.length + body.readableBytes());
        body.getBytes(body.readerIndex(), data, prefix.length, body.readableBytes());
        return data;
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        System.err.println("[HTTP] " + cause.getClass().getSimpleName());
        ctx.close();
    }
}
