package openthedoor.network;

import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.handler.codec.http.*;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.util.ReferenceCountUtil;
import openthedoor.net.http.MockFiles;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static openthedoor.network.NettyTransport.*;

/** HTTP/1.1 endpoint and RFC 6455 upgrade. File I/O is ordered per connection and never uses an event loop. */
final class HttpTransport extends SimpleChannelInboundHandler<FullHttpRequest> {
    private static final byte[] EMPTY = new byte[0];
    private static final Set<String> TYPES = Set.of("application/json", "application/xml", "application/octet-stream",
            "text/plain", "text/html", "application/x-www-form-urlencoded", "multipart/form-data", "text/xml");
    private static final Set<String> PARAMETERS = Set.of("page", "limit", "offset", "lang", "format", "version", "q");
    private static final List<String> HEADERS = List.of("Host", "Content-Type", "Content-Length", "Upgrade", "Accept",
            "Connection", "User-Agent", "Transfer-Encoding", "Content-Encoding", "Origin");
    private final ListenerConfig config;
    private final StreamLink link;
    private final Executor files;
    private final Deque<Request> queue = new ArrayDeque<>();
    private boolean closing;

    private record Request(String method, String path, String target, boolean keepAlive, int failure) {}
    private record Response(int status, String type, Map<String, String> headers, byte[] body) {
        static Response empty(int status) { return new Response(status, "application/octet-stream", Map.of(), EMPTY); }
        static Response file(MockFiles.Reply reply) {
            return new Response(reply.status(), reply.contentType(), Map.of(), reply.body());
        }
    }

    private HttpTransport(ListenerConfig config, StreamLink link, Executor files) {
        this.config = config;
        this.link = link;
        this.files = files;
    }

    static void install(ChannelPipeline p, ListenerConfig config, StreamLink link, Executor files) {
        var decoder = new HttpDecoderConfig().setStrictLineParsing(true).setValidateHeaders(true)
                .setAllowDuplicateContentLengths(false).setUseRfc9112TransferEncoding(true)
                .setMaxHeaderSize(8192).setMaxInitialLineLength(4096);
        p.addLast(link.budget, new HttpServerCodec(decoder, 16));
        // Also sees interim responses, invalid requests rejected by the aggregator and the 101 upgrade.
        p.addLast(new ChannelOutboundHandlerAdapter() {
            @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                if (msg instanceof FullHttpResponse response) {
                    var tracked = promise.unvoid();
                    if (!AssemblyBudget.trackWrite(response.content().readableBytes(), tracked)) {
                        ReferenceCountUtil.release(response);
                        tracked.tryFailure(new RejectedExecutionException("HTTP response limit"));
                        link.fail("OVERLOAD");
                        ctx.close();
                        return;
                    }
                    String meta = "HTTP/1.1 " + response.status().code() + " " + headers(response.headers());
                    link.sent(tracked, "HTTP_RESPONSE", meta, snapshot(response.content()));
                    ctx.write(msg, tracked);
                } else ctx.write(msg, promise);
            }
        });
        p.addLast(link.budget.httpBodies());
        p.addLast(new HttpObjectAggregator(config.maxBytes(), true) {
            @Override protected void handleOversizedMessage(ChannelHandlerContext ctx, HttpMessage message)
                    throws Exception {
                link.fail("SIZE_LIMIT");
                super.handleOversizedMessage(ctx, message);
            }
        });
        p.addLast(new HttpTransport(config, link, files));
    }

    private static String headers(HttpHeaders headers) {
        String type = headers.get(HttpHeaderNames.CONTENT_TYPE, "").split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        String known = String.join(",", HEADERS.stream().filter(headers::contains).toList());
        return "headers=" + headers.size() + " [" + known + "] type=" + (TYPES.contains(type) ? type : "-");
    }

    private String details(FullHttpRequest request, String path, String method) {
        // Only allowlisted field names and counts. Even a seemingly harmless URI segment can be a secret.
        String target = request.uri();
        int q = target.indexOf('?');
        String[] parts = q < 0 || q + 1 == target.length() ? new String[0] : target.substring(q+1).split("&", -1);
        Set<String> names = new LinkedHashSet<>();
        for (String part : parts) {
            String name = part.split("=", 2)[0];
            if (PARAMETERS.contains(name)) names.add(name);
        }
        String route = "/".equals(path) ? "/" : "other";
        if (config.transport().websocket() && config.route().equals(path)) route = "upgrade";
        for (int i = 0; i < config.mocks().size(); i++) {
            var rule = config.mocks().get(i);
            if (rule.path().equals(path) && rule.method().equals(method)) { route = "mock-" + (i + 1); break; }
        }
        return method + " " + route + " query=" + parts.length + " [" + String.join(",", names) + "] "
                + headers(request.headers());
    }

    @Override protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest request) {
        if (closing || link.upgraded) { link.fail("HTTP_INVALID"); ctx.close(); return; }
        String method = request.method().name();
        if (!MockRoute.METHODS.contains(method)) method = "OTHER";
        String path = method.equals("OPTIONS") && request.uri().equals("*") ? "*" : MockFiles.path(request.uri());
        link.read("HTTP_REQUEST", details(request, path, method), snapshot(request.content()));
        int failure = 0;
        if (!request.decoderResult().isSuccess() || path == null) failure = 400;
        else if (!HttpVersion.HTTP_1_1.equals(request.protocolVersion())) failure = 505;
        else if (request.headers().getAll(HttpHeaderNames.HOST).size() != 1
                || request.headers().get(HttpHeaderNames.HOST).isBlank()) failure = 400;
        else if (method.equals("OTHER")) failure = 405;
        if (failure != 0) link.fail("HTTP_INVALID");
        if (config.transport().websocket() && failure == 0) {
            upgrade(ctx, request, path);
            return;
        }
        if (queue.size() >= 16 || !ctx.channel().isWritable()) { link.fail("OVERLOAD"); ctx.close(); return; }
        boolean keep = failure == 0 && HttpUtil.isKeepAlive(request);
        if (!keep) closing = true;
        queue.addLast(new Request(method, path, path == null ? "" : request.uri().split("\\?", 2)[0], keep, failure));
        if (queue.size() == 1) next(ctx);
    }

    private void next(ChannelHandlerContext ctx) {
        var request = queue.getFirst();
        if (request.failure() != 0) {
            respond(ctx, Response.empty(request.failure()));
            return;
        }
        var rule = configured(request.method(), request.path());
        if (rule == null && request.method().equals("HEAD")) rule = configured("GET", request.path());
        if (rule != null) {
            respond(ctx, new Response(rule.status(), rule.contentType(), rule.headers(), rule.body()));
            return;
        }
        if (files == null || request.path().equals("*")) {
            respond(ctx, Response.empty(config.fallback()));
            return;
        }
        link.readingFile = true;
        link.pressure(ctx.channel());
        try {
            files.execute(() -> {
                var reply = MockFiles.resolve(config.mockDir(), request.target(), config.maxBytes());
                try {
                    ctx.executor().execute(() -> {
                        if (!ctx.channel().isActive()) return;
                        if (reply.status() == 500 || reply.status() == 403) link.events.error(link.id, "MOCK_ERROR");
                        respond(ctx, reply.status() == 404 ? Response.empty(config.fallback()) : Response.file(reply));
                    });
                } catch (RejectedExecutionException stopped) { /* event loop already stopped */ }
            });
        } catch (RejectedExecutionException busy) {
            link.events.error(link.id, "OVERLOAD");
            respond(ctx, Response.empty(503));
        }
    }

    private MockRoute configured(String method, String path) {
        for (var rule : config.mocks())
            if (rule.method().equals(method) && rule.path().equals(path)) return rule;
        return null;
    }

    private void respond(ChannelHandlerContext ctx, Response result) {
        Request request = queue.removeFirst();
        boolean noBody = result.status() == 204 || result.status() == 205 || result.status() == 304;
        byte[] body = result.body().length <= config.maxBytes() ? result.body() : EMPTY;
        var response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(result.status()),
                noBody || request.method().equals("HEAD") ? Unpooled.EMPTY_BUFFER : Unpooled.wrappedBuffer(body));
        try {
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, result.type());
            result.headers().forEach(response.headers()::set);
            if (!noBody) HttpUtil.setContentLength(response, body.length);
            if (result.status() == 205) HttpUtil.setContentLength(response, 0);
            if (result.status() == 405) response.headers().set(HttpHeaderNames.ALLOW, String.join(", ", MockRoute.METHODS));
            HttpUtil.setKeepAlive(response, request.keepAlive());
        } catch (RuntimeException invalid) {
            response.release();
            link.fail("MOCK_ERROR");
            ctx.close();
            return;
        }
        var write = ctx.writeAndFlush(response);
        if (!request.keepAlive()) { write.addListener(ChannelFutureListener.CLOSE); return; }
        if (!queue.isEmpty()) next(ctx);
        else if (link.readingFile) {
            link.readingFile = false;
            link.pressure(ctx.channel());
        }
    }

    private void upgrade(ChannelHandlerContext ctx, FullHttpRequest request, String path) {
        int failure = 0;
        var h = request.headers();
        if (!config.route().equals(path)) failure = 404;
        else if (!request.method().equals(HttpMethod.GET) || request.content().isReadable()
                || !h.containsValue(HttpHeaderNames.CONNECTION, "Upgrade", true)
                || !h.contains(HttpHeaderNames.UPGRADE, "websocket", true)
                || h.getAll(HttpHeaderNames.SEC_WEBSOCKET_KEY).size() != 1
                || !validKey(h.get(HttpHeaderNames.SEC_WEBSOCKET_KEY))) failure = 400;
        else if (!"13".equals(h.get(HttpHeaderNames.SEC_WEBSOCKET_VERSION))) failure = 426;
        if (failure != 0) {
            link.fail("WS_HANDSHAKE");
            closing = true;
            var response = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(failure));
            if (failure == 426) response.headers().set(HttpHeaderNames.SEC_WEBSOCKET_VERSION, "13");
            HttpUtil.setContentLength(response, 0);
            HttpUtil.setKeepAlive(response, false);
            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
            return;
        }
        var decoder = WebSocketDecoderConfig.newBuilder().allowExtensions(false).allowMaskMismatch(false)
                .expectMaskedFrames(true).maxFramePayloadLength(Math.max(125, config.maxBytes()))
                .closeOnProtocolViolation(true).build();
        var factory = new WebSocketServerHandshakerFactory((config.transport().secure() ? "wss" : "ws")
                + "://localhost" + config.route(), null, decoder);
        var handshaker = factory.newHandshaker(request);
        link.upgraded = true;
        WebSocketTransport.install(ctx, link, config);
        handshaker.handshake(ctx.channel(), request).addListener(f -> {
            if (!f.isSuccess()) { link.fail("WS_HANDSHAKE"); ctx.close(); }
        });
    }

    private static boolean validKey(String key) {
        if (key == null || key.length() != 24) return false;
        try { return Base64.getDecoder().decode(key).length == 16; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    @Override public void channelInactive(ChannelHandlerContext ctx) {
        if (!queue.isEmpty()) link.fail("WRITE_FAILED");
        queue.clear();
        ctx.fireChannelInactive();
    }
}
