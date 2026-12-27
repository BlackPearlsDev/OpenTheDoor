package openthedoor.network;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Optional loopback-only consumer. Inbound snapshots are read-only and have already been observed.
 * Callbacks must only enqueue work. Each ReplyPort can address just its original peer.
 */
public interface ListenerApplication {
    boolean connected(long id, ReplyPort port);
    boolean receive(long id, byte[] bytes, boolean binary, Http http);
    void disconnected(long id, String error);
    void refused(String error);
    boolean busy(long id);

    record Http(String method, String path, Map<String,String> query, Map<String,String> headers,
                int failure, ReplyPort port) {}
    record Answer(byte[] bytes, boolean binary, int status, String contentType, boolean closing) {}

    final class ReplyPort {
        private final Channel channel;
        private final Function<Answer, ChannelFuture> writer;
        private final Runnable closer;

        ReplyPort(Channel channel, Function<Answer, ChannelFuture> writer, Runnable closer) {
            this.channel = channel;
            this.writer = writer;
            this.closer = closer;
        }

        public CompletableFuture<Boolean> send(Answer answer) {
            var result = new CompletableFuture<Boolean>();
            channel.eventLoop().execute(() -> {
                try {
                    if (!channel.isActive() || !channel.isWritable()) result.complete(false);
                    else writer.apply(answer).addListener(f -> result.complete(f.isSuccess()));
                } catch (RuntimeException ex) { result.completeExceptionally(ex); }
            });
            return result;
        }

        public void close() { channel.eventLoop().execute(closer); }
    }
}
