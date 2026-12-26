package openthedoor.net.http;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.util.concurrent.EventExecutorGroup;
import openthedoor.config.ServerConfig;
import openthedoor.log.SessionLogger;

public class HttpListenInitializer extends ChannelInitializer<SocketChannel> {
    private final ServerConfig config;
    private final SessionLogger logger;
    private final EventExecutorGroup mockReaders;

    public HttpListenInitializer(ServerConfig config, SessionLogger logger, EventExecutorGroup mockReaders) {
        this.config = config;
        this.logger = logger;
        this.mockReaders = mockReaders;
    }

    @Override
    protected void initChannel(SocketChannel ch) {
        ChannelPipeline pipeline = ch.pipeline();
        pipeline.addLast(new ReadTimeoutHandler(30));
        pipeline.addLast(new HttpServerCodec());
        pipeline.addLast(new HttpObjectAggregator(10 * 1024 * 1024));
        // A channel stays on the same executor, preserving pipelined response order.
        pipeline.addLast(mockReaders, "mocks", new HttpListenHandler(config, logger));
    }
}
