package openthedoor.network;

import io.netty.channel.Channel;
import java.net.InetSocketAddress;

/** Callbacks own their byte snapshots. No disk or UI work on an event loop. */
public interface TransportEvents {
    long open(Channel channel, InetSocketAddress remote);
    void close(long connection);
    void data(long connection,boolean sent,String kind,String metadata,byte[] payload);
    void tls(long connection,String version,String cipher);
    void error(long connection,String code);
    boolean saturated();
    default ListenerApplication application(){return null;}
    default void closed() {}
    default void rejected(long connection,int bytes,String code){error(connection,code);}
}
