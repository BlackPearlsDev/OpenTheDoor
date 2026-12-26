package openthedoor.network;

import io.netty.channel.Channel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.*;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.*;

/** A separate JSSE client trusts only the public DER file. No use of OpenTheDoor's test client. */
@Timeout(35)
final class TlsTransportTest {
    @TempDir static Path temp;
    private static Path file;
    private static X509Certificate leaf;
    private static SSLContext server;
    private static final char[] PASSWORD="Loopback-Only-17".toCharArray();
    private static final String LOCAL="127.0.0.1";
    private static final byte[] REQUEST={0,42,(byte)255,1,13,10};
    private static final byte[] REPLY={0,1,2,3,(byte)128,0};
    private static final Duration WAIT=Duration.ofSeconds(6);

    @BeforeAll static void identity() throws Exception {
        file=temp.resolve("server.p12");
        Path der=temp.resolve("server.cer");
        Certificates.generate(file,"Listener",PASSWORD);
        Certificates.export(file,PASSWORD,der);
        try(var in=Files.newInputStream(der)){
            leaf=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        server=Certificates.server(file,PASSWORD);
    }

    private record Data(boolean sent,String kind,String metadata,byte[] body) {}
    private record Tls(String protocol,String suite) {}

    private static final class Events implements TransportEvents {
        final BlockingQueue<Tls> negotiated=new LinkedBlockingQueue<>();
        final BlockingQueue<Data> observations=new LinkedBlockingQueue<>();
        final BlockingQueue<String> errors=new LinkedBlockingQueue<>();
        final BlockingQueue<Long> closed=new LinkedBlockingQueue<>();
        final AtomicLong ids=new AtomicLong();
        public long open(Channel channel,InetSocketAddress remote){return ids.incrementAndGet();}
        public void close(long connection){closed.add(connection);}
        public void data(long connection,boolean sent,String kind,String meta,byte[] payload){
            observations.add(new Data(sent,kind,meta,payload));
        }
        public void tls(long connection,String version,String cipher){negotiated.add(new Tls(version,cipher));}
        public void error(long connection,String code){errors.add(code);}
        public boolean saturated(){return false;}
    }

    private static NettyTransport bind(Transport transport,String version,int seconds,Events events) throws Exception {
        var route=new MockRoute("POST","/probe",201,"application/octet-stream",Map.of(),REPLY);
        var config=new ListenerConfig(UUID.randomUUID().toString(),"tls","",transport,LOCAL,0,
                seconds,8,8192,true,"/ws",List.of(route),404,"",file.toString(),version);
        return NettyTransport.bind(config,transport.secure()?server:null,events);
    }

    private static <T> T get(BlockingQueue<T> q) throws InterruptedException {
        T result=q.poll(WAIT.toMillis(),TimeUnit.MILLISECONDS);
        assertNotNull(result,"Missing transport observation");
        return result;
    }

    private static SSLContext trust(X509Certificate certificate) throws Exception {
        var keys=KeyStore.getInstance("PKCS12");
        keys.load(null,null);
        keys.setCertificateEntry("explicit-local-leaf",certificate);
        var tm=TrustManagerFactory.getInstance("PKIX");
        tm.init(keys);
        var context=SSLContext.getInstance("TLS");
        context.init(null,tm.getTrustManagers(),null);
        return context;
    }

    private static HttpClient client(SSLContext trusted){
        return HttpClient.newBuilder().sslContext(trusted).proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(WAIT).version(HttpClient.Version.HTTP_1_1).build();
    }

    private static Socket socket(int port) throws IOException {
        var socket=new Socket(Proxy.NO_PROXY);
        socket.connect(new InetSocketAddress(LOCAL,port),(int)WAIT.toMillis());
        socket.setSoTimeout((int)WAIT.toMillis());
        return socket;
    }

    private static void handshake(int port,SSLContext trusted,String peerName,String version) throws IOException {
        // The socket always reaches 127.0.0.1. Only the name passed to the verifier changes.
        try(var raw=socket(port);
            var ssl=(SSLSocket)trusted.getSocketFactory().createSocket(raw,peerName,port,true)){
            var params=ssl.getSSLParameters();
            params.setEndpointIdentificationAlgorithm("HTTPS");
            params.setProtocols(new String[]{version});
            ssl.setSSLParameters(params);
            ssl.startHandshake();
        }
    }

    private static HttpResponse<byte[]> post(int port,boolean secure) throws Exception {
        var uri=URI.create((secure?"https":"http")+"://"+LOCAL+":"+port+"/probe?token=hidden-value");
        var request=HttpRequest.newBuilder(uri).timeout(WAIT)
                .header("Authorization","Bearer private-marker")
                .POST(HttpRequest.BodyPublishers.ofByteArray(REQUEST)).build();
        try(var http=client(trust(leaf))){
            return http.send(request,HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    @ParameterizedTest
    @ValueSource(strings={"HTTP","TLSv1.2","TLSv1.3"})
    void realHttpBodiesAndNegotiationAreSeparate(String version) throws Exception {
        var events=new Events();
        boolean secure=!version.equals("HTTP");
        try(var listener=bind(secure?Transport.HTTPS:Transport.HTTP,secure?version:"AUTO",10,events)){
            var reply=post(listener.port(),secure);
            assertEquals(201,reply.statusCode());
            assertArrayEquals(REPLY,reply.body());
            var received=get(events.observations);
            var sent=get(events.observations);
            assertFalse(received.sent());
            assertTrue(sent.sent());
            assertEquals("HTTP_REQUEST",received.kind());
            assertEquals("HTTP_RESPONSE",sent.kind());
            assertArrayEquals(REQUEST,received.body());
            assertArrayEquals(REPLY,sent.body());
            assertFalse(received.metadata().contains("hidden-value"));
            assertFalse(received.metadata().contains("private-marker"));
            if(secure){
                var session=reply.sslSession().orElseThrow();
                assertEquals(version,session.getProtocol());
                assertEquals(leaf,session.getPeerCertificates()[0]);
                assertEquals(new Tls(version,session.getCipherSuite()),get(events.negotiated));
            }else{
                assertTrue(reply.sslSession().isEmpty());
                assertTrue(events.negotiated.isEmpty());
            }
            assertTrue(events.errors.isEmpty(),events.errors::toString);
        }
    }

    @Test void cannotNegotiateOutsideSelectedVersion() throws Exception {
        var events=new Events();
        try(var listener=bind(Transport.HTTPS,"TLSv1.3",10,events)){
            assertThrows(SSLHandshakeException.class,()->handshake(listener.port(),trust(leaf),LOCAL,"TLSv1.2"));
            assertEquals("TLS_HANDSHAKE",get(events.errors));
            assertTrue(events.observations.isEmpty());
            assertTrue(events.negotiated.isEmpty());
            assertEquals(201,post(listener.port(),true).statusCode());
        }
    }

    @Test void wrongTrustAndWrongNameFailBeforeApplicationData() throws Exception {
        var events=new Events();
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var now=Instant.now();
        var unrelated=LoopbackCertificate.issue(generator.generateKeyPair(),"Unrelated",now.minusSeconds(60),now.plusSeconds(600));
        var selected=Certificates.client(file,PASSWORD);
        try(var listener=bind(Transport.HTTPS,"AUTO",10,events)){
            int port=listener.port();
            assertThrows(SSLHandshakeException.class,()->handshake(port,trust(unrelated),LOCAL,"TLSv1.2"));
            get(events.closed);
            assertThrows(SSLHandshakeException.class,()->handshake(port,trust(leaf),"127.0.0.2","TLSv1.3"));
            get(events.closed);
            assertThrows(SSLHandshakeException.class,()->handshake(port,selected,"127.0.0.2","TLSv1.3"));
            get(events.closed);
            assertTrue(events.observations.isEmpty());
            assertTrue(events.negotiated.isEmpty());
            handshake(port,selected,LOCAL,"TLSv1.3");
            assertEquals("TLSv1.3",get(events.negotiated).protocol());
            assertEquals(201,post(port,true).statusCode());
        }
    }

    @Test void incompatiblePrefacesNeverCapturePlaintextOrClientHello() throws Exception {
        var plain=new Events();
        var secure=new Events();
        try(var http=bind(Transport.HTTP,"AUTO",10,plain);
            var https=bind(Transport.HTTPS,"AUTO",10,secure)){
            assertThrows(IOException.class,()->handshake(http.port(),trust(leaf),LOCAL,"TLSv1.2"));
            assertEquals("TLS_TO_HTTP",get(plain.errors));
            try(var client=socket(https.port())){
                client.getOutputStream().write("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(US_ASCII));
                assertEquals("HTTP_TO_TLS",get(secure.errors));
                get(secure.closed);
            }
            assertTrue(plain.observations.isEmpty());
            assertTrue(secure.observations.isEmpty());
            assertTrue(secure.negotiated.isEmpty());
            assertEquals(201,post(http.port(),false).statusCode());
            assertEquals(201,post(https.port(),true).statusCode());
        }
    }

    @Test void abandonedAndIdleHandshakesAreClosedAndReported() throws Exception {
        var events=new Events();
        try(var listener=bind(Transport.HTTPS,"AUTO",2,events)){
            try(var client=socket(listener.port())){
                client.getOutputStream().write(new byte[]{22,3,3,0,100,1,0});
            }
            get(events.closed);
            assertEquals("TLS_HANDSHAKE",get(events.errors));
            try(var idle=socket(listener.port())){
                assertTrue(idle.isConnected());
                get(events.closed);
                assertTrue(Set.of("TIMEOUT","TLS_TIMEOUT").contains(get(events.errors)));
            }
            assertTrue(events.observations.isEmpty());
            assertTrue(events.negotiated.isEmpty());
            assertEquals(201,post(listener.port(),true).statusCode());
        }
    }

    @Test void independentWssClientRoundTripsBinaryAndObservesTheUpgrade() throws Exception {
        var events=new Events();
        var binary=new CompletableFuture<byte[]>();
        var closed=new CompletableFuture<Integer>();
        var inbox=new WebSocket.Listener(){
            public CompletionStage<?> onBinary(WebSocket socket,ByteBuffer bytes,boolean last){
                byte[] result=new byte[bytes.remaining()];
                bytes.get(result);
                binary.complete(result);
                socket.request(1);
                return null;
            }
            public CompletionStage<?> onClose(WebSocket socket,int status,String reason){
                closed.complete(status);
                return null;
            }
            public void onError(WebSocket socket,Throwable error){
                binary.completeExceptionally(error);
                closed.completeExceptionally(error);
            }
        };
        try(var listener=bind(Transport.WSS,"TLSv1.3",10,events);var http=client(trust(leaf))){
            var uri=URI.create("wss://"+LOCAL+":"+listener.port()+"/ws");
            var ws=http.newWebSocketBuilder().connectTimeout(WAIT).buildAsync(uri,inbox).get(6,TimeUnit.SECONDS);
            try {
                assertEquals("TLSv1.3",get(events.negotiated).protocol());
                ws.sendBinary(ByteBuffer.wrap(REQUEST),true).get(6,TimeUnit.SECONDS);
                assertArrayEquals(REQUEST,binary.get(6,TimeUnit.SECONDS));
                ws.sendClose(1000,"ok").get(6,TimeUnit.SECONDS);
                assertEquals(1000,closed.get(6,TimeUnit.SECONDS));
                get(events.closed);
                assertTrue(events.observations.stream().anyMatch(d->d.sent() && d.kind().equals("HTTP_RESPONSE") &&
                        d.metadata().contains("101")));
                var messages=events.observations.stream().filter(d->d.kind().equals("WS_BINARY")).toList();
                assertEquals(2,messages.size());
                assertFalse(messages.getFirst().sent());
                assertTrue(messages.getLast().sent());
                for(var message:messages)assertArrayEquals(REQUEST,message.body());
            } finally {ws.abort();}
        }
    }
}
