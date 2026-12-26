package openthedoor.network;

import java.net.*;
import java.net.http.*;
import java.nio.*;
import java.nio.file.Path;
import java.io.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Explicitly limited to one running local listener generation. Never follows redirects or system proxies. */
public final class LocalTestClient implements AutoCloseable {
    private static final int TIMEOUT=5000;
    private static final Duration WAIT=Duration.ofMillis(TIMEOUT);
    public record Response(byte[] body,int status,long micros,boolean replied){}
    private final NetworkService service;
    private final ListenerView target;
    private final ListenerConfig config;
    private final String origin;
    private final Inbox inbox=new Inbox();
    private Socket tcp;
    private DatagramSocket udp;
    private HttpClient http;
    private WebSocket ws;
    private volatile boolean closed;

    public LocalTestClient(NetworkService service,String id,char[] password)throws Exception{
        this.service=service;
        target=service.listener(id);
        config=target.config();
        check();
        var addr=InetAddress.getByName(config.host());
        if(!NetworkService.available(addr))throw new IOException("INTERFACE");
        if(addr.isAnyLocalAddress())addr=InetAddress.getByName(addr instanceof Inet6Address?"::1":"127.0.0.1");
        var local=new InetSocketAddress(addr,target.port());
        String host=addr.getHostAddress();
        origin=config.transport().name().toLowerCase(java.util.Locale.ROOT)+"://"
                +(addr instanceof Inet6Address?"["+host+"]":host)+":"+target.port();
        try{
            switch(config.transport()){
                case TCP -> {
                    tcp=new Socket(Proxy.NO_PROXY);
                    tcp.connect(local,TIMEOUT);
                    tcp.setTcpNoDelay(true);tcp.setSoTimeout(TIMEOUT);
                }
                case UDP -> {
                    udp=new DatagramSocket();
                    udp.connect(local);udp.setSoTimeout(TIMEOUT);
                }
                default -> {
                    var builder=HttpClient.newBuilder().connectTimeout(WAIT).version(HttpClient.Version.HTTP_1_1)
                            .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER);
                    if(config.transport().secure())builder.sslContext(Certificates.client(Path.of(config.certificate()),password));
                    http=builder.build();
                    if(config.transport().websocket())
                        ws=http.newWebSocketBuilder().connectTimeout(WAIT).buildAsync(URI.create(origin+config.route()),inbox)
                            .get(TIMEOUT+500L,TimeUnit.MILLISECONDS);
                }
            }
        } catch(Exception failure){close();throw failure;}
    }
    private void check()throws IOException {
        var current=service.listener(config.id());
        if(closed || current.state()!=State.RUNNING || !current.session().equals(target.session()))throw new IOException("CLOSED");
    }
    public Response send(byte[] payload,boolean binary,String method,String path)throws Exception{
        return send(payload,binary,method,path,false);
    }
    private final java.util.concurrent.locks.ReentrantLock requests=new java.util.concurrent.locks.ReentrantLock();
    public Response send(byte[] payload,boolean binary,String method,String path,boolean json)throws Exception{
        requests.lockInterruptibly();
        try{return exchange(payload,binary,method,path,json);}
        finally{requests.unlock();}
    }
    private Response exchange(byte[] payload,boolean binary,String method,String path,boolean json)throws Exception{
        check();
        if(payload.length>config.maxBytes())throw new IllegalArgumentException("SIZE_LIMIT");
        long start=System.nanoTime();
        byte[] result=null;
        int status=0;
        switch(config.transport()){
            case TCP -> {
                if(payload.length==0)throw new IllegalArgumentException("EMPTY");
                var write=CompletableFuture.runAsync(()->{
                    try{tcp.getOutputStream().write(payload);}
                    catch(IOException e){throw new CompletionException(e);}
                },Thread::startVirtualThread);
                try{write.get(TIMEOUT,TimeUnit.MILLISECONDS);}
                catch(Exception e){close();throw e;}
                if(config.echo()){
                    result=tcp.getInputStream().readNBytes(payload.length);
                    if(result.length!=payload.length)throw new EOFException("CLOSED");
                }
            }
            case UDP -> {
                if(payload.length>65507)throw new IllegalArgumentException("SIZE_LIMIT");
                udp.send(new DatagramPacket(payload,payload.length));
                if(config.echo()){
                    var packet=new DatagramPacket(new byte[65535],65535);
                    udp.receive(packet);
                    result=java.util.Arrays.copyOf(packet.getData(),packet.getLength());
                }
            }
            case WS,WSS -> {
                if(binary)ws.sendBinary(ByteBuffer.wrap(payload),true).get(TIMEOUT,TimeUnit.MILLISECONDS);
                else ws.sendText(UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)),true).get(TIMEOUT,TimeUnit.MILLISECONDS);
                if(config.echo()){
                    result=inbox.queue.poll(TIMEOUT,TimeUnit.MILLISECONDS);
                    if(result==null)throw new SocketTimeoutException("TIMEOUT");
                }
            }
            case HTTP,HTTPS -> {
                if(!MockRoute.METHODS.contains(method) || !path.startsWith("/") || path.startsWith("//")
                        || path.length()>2048 || path.indexOf('#')>=0)throw new IllegalArgumentException("ROUTE");
                var request=HttpRequest.newBuilder(URI.create(origin+path)).timeout(WAIT)
                        .header("Content-Type",binary?"application/octet-stream":json?"application/json":"text/plain; charset=utf-8")
                        .method(method,HttpRequest.BodyPublishers.ofByteArray(payload)).build();
                var reply=http.sendAsync(request,ignored->new LimitedBody(config.maxBytes()));
                try{
                    var response=reply.get(TIMEOUT+500L,TimeUnit.MILLISECONDS);
                    result=response.body();status=response.statusCode();
                }catch(Exception e){reply.cancel(true);throw e;}
            }
        }
        return new Response(result==null?new byte[0]:result,status,(System.nanoTime()-start)/1000,result!=null);
    }
    public void close(){
        closed=true;
        if(tcp!=null)try{tcp.close();}catch(IOException ignored){}
        if(udp!=null)udp.close();
        if(ws!=null){
            try{ws.sendClose(WebSocket.NORMAL_CLOSURE,"").get(500,TimeUnit.MILLISECONDS);}
            catch(Exception ignored){}
            ws.abort();
        }
        if(http!=null)http.shutdownNow();
    }
    private final class Inbox implements WebSocket.Listener {
        final BlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(2);
        final ByteArrayOutputStream message=new ByteArrayOutputStream();
        private CompletionStage<?> part(WebSocket socket,ByteBuffer data,boolean last){
            if(data.remaining()>config.maxBytes()-message.size()){socket.abort();return null;}
            byte[] bytes=new byte[data.remaining()];
            data.get(bytes);message.writeBytes(bytes);
            if(last){
                if(!queue.offer(message.toByteArray()))socket.abort();
                message.reset();
            }
            socket.request(1);return null;
        }
        public CompletionStage<?> onBinary(WebSocket socket,ByteBuffer bytes,boolean last){return part(socket,bytes,last);}
        public CompletionStage<?> onText(WebSocket socket,CharSequence text,boolean last){return part(socket,UTF_8.encode(text.toString()),last);}
    }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        final CompletableFuture<byte[]> result=new CompletableFuture<>();
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        final int limit;
        Flow.Subscription sub;
        LimitedBody(int limit){this.limit=limit;}
        public CompletionStage<byte[]> getBody(){return result;}
        public void onSubscribe(Flow.Subscription s){sub=s;s.request(1);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buf:buffers){
                if(buf.remaining()>limit-bytes.size()){
                    sub.cancel();onError(new IOException("SIZE_LIMIT"));return;
                }
                byte[] b=new byte[buf.remaining()];buf.get(b);bytes.writeBytes(b);
            }
            sub.request(1);
        }
        public void onError(Throwable error){result.completeExceptionally(error);}
        public void onComplete(){result.complete(bytes.toByteArray());}
    }
}
