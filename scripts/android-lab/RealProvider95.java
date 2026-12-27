package openthedoor.android;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.CRC32;
import openthedoor.android.AndroidDevices.*;
import openthedoor.discovery.*;
import openthedoor.discovery.nativecap.NoxWindows;
import openthedoor.inspection.stream.Frames;
import openthedoor.scan.*;
import openthedoor.storage.*;
import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Developer-only test. No installation, launch of a test APK, VPN confirmation or external server.
 * The only device command outside the product is the fixed NAT route check and challenge.
 * Nothing arbitrary from a packet, socket, device or application is printed.
 */
public final class RealProvider95 {
    private static final String SERIAL = "127.0.0.1:62001", HOST = "172.16.75.2";
    private static final int PORT = 49392, MAX_FRAMES = 2048;
    private static final String REPLY = "OTD_READY\nOK\n";
    private static final String LOCAL = "127.0.0.1";
    private static final Discovery.Options OPTIONS = new Discovery.Options(true, false, 65535, 300, 2<<20, 1<<20);

    private enum AppTest {
        Game("159d7bb9bc5c705ac51a1de7dbc2b627de2985501ddf4420397604fc6d2f0f46"),
        Other("254ac96ce1142bb80f932697e8d683d291d63a4a5c38bc24e53deba3ec001ed9");
        final String digest;
        AppTest(String digest){ this.digest = digest; }
        AppTest control(){ return this == Game ? Other : Game; }
        String id(){ return "org.openthedoor.lab." + name().toLowerCase(Locale.ROOT); }
        String marker(){ return "LAB_" + name().toUpperCase(Locale.ROOT) + "\n"; }
        String display(){ return "OTD Lab " + name(); }
        AndroidPlan.Game checkApk() throws IOException {
            Path path = Path.of("out/android-lab/nox/Lab" + name() + ".apk");
            var opts = new Analysis.Options(new ScanLimits(1<<20, 2<<20, 128, 2, 2048),1024,4,true,true,true,"");
            require(path.toAbsolutePath().normalize().equals(path.toRealPath()) &&
                    Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) < (1<<20) &&
                    digest.equals(UniversalAnalyzer.fingerprint(path,opts,n->{})), "APK de référence différent");
            var game = AndroidPlan.game(new UniversalAnalyzer().analyze(path,opts,n->{}));
            require(game.installable() && id().equals(game.packageName()) && game.code()==1 &&
                    "1.0".equals(game.version()) && digest.equals(game.sha256()), "Identité du fichier");
            return game;
        }
    }

    // Only the harness's fixed messages may reach the console.
    private static final class TestFailure extends RuntimeException {
        TestFailure(String reason){super(reason);}
    }

    private static void require(boolean valid, String reason){
        if(!valid) throw new TestFailure(reason);
    }

    private static Device checkDevice(AndroidDevices api, AndroidPlan.Game game) throws IOException {
        require(NoxWindows.ownsPort(62001),"Ouvrez Nox sur le transport local de référence");
        var device = api.inspect(SERIAL,game.packageName());
        require(device.online() && device.label().equals("NoxPlayer") && NoxWindows.ownsPort(62001)
                && device.sdk()==25 && device.android().equals("7.1.2"), "Instance de laboratoire absente ou différente");
        var provider = device.provider();
        require(provider.installed() && provider.version().equals("2.0.5") && provider.code()==98 &&
                provider.uid()>=0 && !provider.sharedUid(), "Vérifier PCAPdroid 2.0.5 code 98");
        var app = device.game();
        require(app.installed() && app.code()==game.code() && app.version().equals(game.version()) &&
                !app.sharedUid() && app.uid()>=10000 && app.uid()!=provider.uid(),
                "Installer les deux APK de référence dans le profil principal, puis contrôler leurs versions");
        return device;
    }

    /** Verify that the lab route really reaches the bound Windows endpoint, before asking for a VPN. */
    private static void bridge(ServerSocket server) throws Exception {
        var adb = new AdbClient();
        var route = adb.shell(SERIAL,"ip route list table wlan0");
        require(route.lines().anyMatch(s->s.matches("default via 172\\.16\\.75\\.2 dev wlan0( .*)?")),
                "Passerelle de laboratoire absente");
        String nonce = UUID.randomUUID().toString();
        var read = new FutureTask<>(()->adb.shell(SERIAL,"toybox nc -w 2 172.16.75.2 49392"));
        Thread.startVirtualThread(read);
        server.setSoTimeout(3500);
        try(var socket = server.accept()){
            require(socket.getInetAddress().isLoopbackAddress(),"Source non locale");
            socket.getOutputStream().write(("\n\n"+nonce+"\n").getBytes(US_ASCII));
            socket.shutdownOutput();
            require(read.get(5,TimeUnit.SECONDS).strip().equals(nonce),"Réponse de la passerelle différente");
        } finally { read.cancel(true); }
        System.out.println("PASS liaison de test vers le serveur local");
    }

    // Same three fixed lines as Exchange. Two writes do not in themselves prove segmentation.
    private static boolean exchange(Socket peer, AppTest expected) throws Exception {
        try(peer){
            require(peer.getInetAddress().isLoopbackAddress(),"Source non locale");
            peer.setSoTimeout(3000);
            peer.setTcpNoDelay(true);
            var out = peer.getOutputStream();
            out.write("OTD_".getBytes(US_ASCII));
            Thread.sleep(1200);
            out.write("READY\n".getBytes(US_ASCII));
            byte[] marker = expected.marker().getBytes(US_ASCII);
            if(!Arrays.equals(peer.getInputStream().readNBytes(marker.length),marker)) return false;
            out.write("OK\n".getBytes(US_ASCII));
            return true;
        }
    }

    private static boolean localFrame(Frames.Frame f){
        return "TCP".equals(f.transport()) && (f.sport()==PORT && f.source().equals(HOST)
                || f.dport()==PORT && f.destination().equals(HOST));
    }

    /** A second framing check before the product's UID gate. One record at a time, no second capture file. */
    private static final class WireCheck {
        final int targetUid, controlUid;
        final List<String> labFrames = new ArrayList<>();
        final Set<Integer> ports = new HashSet<>();
        final byte[] scratch = new byte[65535];
        private int size=24, filled, original, link, snapshot;
        private int frameCount, uidMatch, uidMissing, uidControl, uidDifferent, extensionBad, segmented;
        private boolean invalid;
        private enum State { GLOBAL, HEADER, BODY }
        private State state = State.GLOBAL;

        WireCheck(int targetUid,int controlUid){ this.targetUid = targetUid; this.controlUid = controlUid; }

        void update(byte[] bytes,int start,int length){
            // A rejected diagnostic record must not interrupt or replace the production reader.
            while(length>0 && !invalid){
                int n = Math.min(length,size-filled);
                System.arraycopy(bytes,start,scratch,filled,n);
                filled+=n; start+=n; length-=n;
                if(filled==size){
                    try { advance(); }
                    catch(RuntimeException malformed){ invalid=true; }
                    Arrays.fill(scratch,0,filled,(byte)0);
                    filled=0;
                }
            }
        }

        private void advance(){
            var b=ByteBuffer.wrap(scratch).order(ByteOrder.LITTLE_ENDIAN);
            switch(state){
                case GLOBAL -> {
                    snapshot=b.getInt(16); link=b.getInt(20);
                    invalid=b.getInt(0)!=0xa1b2c3d4 || b.getShort(4)!=2 || b.getShort(6)!=4 ||
                            snapshot<=0 || snapshot>65535 || (link!=1 && link!=101);
                    state=State.HEADER; size=16;
                }
                case HEADER -> {
                    size=b.getInt(8); original=b.getInt(12);
                    invalid=size<=0 || size>snapshot || size>original;
                    state=State.BODY;
                }
                case BODY -> {
                    if(++frameCount>MAX_FRAMES) { invalid=true; return; }
                    var packet=Arrays.copyOf(scratch,size);
                    var f=Frames.parse(link,packet,original);
                    if(localFrame(f)){
                        labFrames.add(InspectionService.proof(packet));
                        ports.add(f.dport()==PORT?f.sport():f.dport());
                        int ipEnd=14+Short.toUnsignedInt(b.order(ByteOrder.BIG_ENDIAN).getShort(16));
                        var crc=new CRC32();
                        crc.update(packet,0,size-4);
                        if(link!=1 || size!=original || size<66 || b.getShort(12)!=0x0800 ||
                                size-32<ipEnd || size-32>ipEnd+3 || b.getInt(size-32)!=0x01072021 ||
                                Integer.reverseBytes(b.getInt(size-4))!=(int)crc.getValue()){
                            extensionBad++;
                        }else{
                            int uid=b.getInt(size-28);
                            if(uid==targetUid) uidMatch++;
                            else if(uid==controlUid) uidControl++;
                            else if(uid==-1) uidMissing++;
                            else uidDifferent++;
                        }
                        if(f.sport()==PORT && f.payloadLength()>=2 && f.payloadLength()<10 &&
                                f.payloadOffset()>=0 && Arrays.equals(packet,f.payloadOffset(),
                                f.payloadOffset()+f.payloadLength(),REPLY.getBytes(US_ASCII),0,f.payloadLength())) segmented++;
                    }
                    state=State.HEADER; size=16;
                }
            }
        }

        InputStream tap(InputStream input){
            return new FilterInputStream(input){
                @Override public int read(byte[] b,int off,int len)throws IOException{
                    int n=in.read(b,off,len);
                    if(n>0)update(b,off,n);
                    return n;
                }
                @Override public int read()throws IOException{
                    int value=in.read();
                    if(value>=0)update(new byte[]{(byte)value},0,1);
                    return value;
                }
            };
        }

        boolean complete(){return !invalid && filled==0 && state==State.HEADER;}
    }

    private record Check(int packets,int flows,int text,int attributed,int correlated,int directions,int server,
                         int exactStreams,boolean preserved,List<String> evidence){
        boolean passed(){
            return packets>0 && flows==2 && exactStreams==2 && text==4 && attributed==4 &&
                    directions==4 && server==4 && preserved;
        }
    }

    private static Check review(ProjectStore store, Project project, Discovery.Progress progress,
                                AppTest selected, Device device, WireCheck wire) throws Exception {
        var source = new InspectionService.Source(true,progress.id());
        var inspector = new InspectionService(store,project);
        var frames = new ArrayList<String>();
        var flows = new TreeSet<Long>();
        long seq=0;
        require(progress.stored()<=MAX_FRAMES,"Trop de trames pour ce contrôle");
        while(seq<progress.stored()){
            var page=inspector.page(source,0,seq,256);
            require(!page.isEmpty(),"Trames persistées introuvables");
            for(var entry:page){
                require(entry.seq()==seq+1,"Séquence manquante dans le stockage");
                seq=entry.seq();
                var raw=inspector.frameBytes(entry);
                var frame=Frames.parse(raw.link(),raw.content(),raw.original());
                if(!localFrame(frame))continue;
                frames.add(InspectionService.proof(raw.content()));
                flows.add(entry.flow());
            }
        }

        // Test the same projection as the simple UI, without applying the display filter.
        var projection=new AutoMessages(store,project,source);
        var rows=new ArrayList<AutoMessages.Row>();
        long cursor=0;
        while(true){
            var page=projection.page(false,cursor);
            for(var row:page.rows())if(flows.contains(row.flow()))rows.add(row);
            if(!page.earlier())break;
            require(page.oldest()>0 && (cursor==0 || page.oldest()<cursor),"Curseur bloqué");
            cursor=page.oldest();
        }
        int text=0, attributed=0, correlated=0, directions=0, server=0, exact=0;
        for(var flow:flows){
            if(flow<=0 || flows.size()>4)break;
            // Expected values are known from the local server. No secret or arbitrary text leaves the lab.
            try(var tcp=inspector.follow(source,flow,()->false,n->{})){
                boolean ok=true;
                for(boolean reverse:List.of(false,true)){
                    var s=tcp.summary(reverse);
                    String value=reverse?REPLY:selected.marker();
                    if(s.unique()!=value.length() || s.gaps()!=0 || s.conflicts()!=0 ||
                            !Arrays.equals(tcp.read(reverse,0,64),value.getBytes(US_ASCII)))ok=false;
                    var matches=rows.stream().filter(r->r.flow()==flow && r.category().equals("READABLE")
                            && r.content().equals(value) && r.size()==value.length()).toList();
                    if(matches.size()!=1)continue;
                    text++;
                    var row=matches.getFirst();
                    var identity=row.identity();
                    if(identity.uid()==device.game().uid() && identity.group().equals("GAME") &&
                            identity.packageName().equals(selected.id()) && identity.display().equals(selected.display()) &&
                            identity.instance().equals(device.pseudonym())){
                        if(identity.origin().equals("PCAPDROID_UID") && identity.confidence().equals("HIGH"))attributed++;
                        if(identity.origin().equals("ANDROID_SOCKET") && identity.confidence().equals("MEDIUM"))correlated++;
                    }
                    if(row.direction().equals(reverse?"RECEIVED":"SENT"))directions++;
                    if(row.destination().equals(HOST+":"+PORT))server++;
                }
                if(ok)exact++;
            }
        }
        return new Check(frames.size(),flows.size(),text,attributed,correlated,directions,server,exact,
                !frames.isEmpty() && frames.equals(wire.labFrames),List.copyOf(frames));
    }

    private static boolean compare(Path root, ProjectStore store, Project project, AppTest selected,
                                   Device device, Discovery.Progress p, WireCheck wire, boolean both) throws Exception {
        System.out.printf("PCAP snaplen=%d liaison=%d trames=%d reçues=%d acceptées=%d rejetées=%d stockées=%d tronquées=%d pertes=%s%n",
                wire.snapshot,wire.link,wire.frameCount,p.delivered(),p.accepted(),p.rejected(),p.stored(),p.truncated(),
                p.dropped()==null?"inconnues":p.dropped().toString());
        System.out.printf("Avant filtre, serveur de test uniquement. Trames=%d ports clients=%d UID cible=%d témoin=%d absent=%d différent=%d extension invalide=%d%n",
                wire.labFrames.size(),wire.ports.size(),wire.uidMatch,wire.uidControl,wire.uidMissing,wire.uidDifferent,wire.extensionBad);
        boolean intact=wire.complete() && wire.frameCount>0 && wire.frameCount==p.delivered()
                && p.accepted()+p.rejected()==p.delivered()
                && p.accepted()==p.stored() && p.incomplete()==0 && p.truncated()==0 &&
                p.pressure()==0 && (p.dropped()==null || p.dropped()==0);
        result("Comptage du flux reçu et stockage",intact);
        if(!both || !intact || p.stored()==0){
            System.out.println("NOT TESTED attribution croisée, vérifiez l'envoi des deux applications et la liaison");
            return false;
        }
        var check=review(store,project,p,selected,device,wire);
        result("Trames du laboratoire identiques au flux avant filtrage",check.preserved());
        result("Comparaison des deux allers-retours TCP avec le serveur",check.exactStreams()==2);
        boolean split=wire.segmented>0 && check.exactStreams()==2;
        if(wire.segmented==0)System.out.println("NOT TESTED aucune coupure de la salutation observée");
        else result("Reconstruction de la salutation fragmentée",split);
        result("Texte automatique dans les deux sens",check.text()==4);
        System.out.printf("Messages attribués par UID PCAPdroid=%d par corrélation de socket Android=%d sur 4%n",
                check.attributed(),check.correlated());
        result("Attribution directe par UID, nom, package et instance",check.attributed()==4);
        boolean allTagged=check.packets()>0 && wire.uidMatch==check.packets();
        result("UID cible explicite sur toutes les trames enregistrées du serveur de test",allTagged);
        result("Direction et serveur",check.directions()==4 && check.server()==4);
        boolean isolated=check.flows()==2 && wire.ports.size()==2 && wire.uidControl==0 &&
                wire.uidDifferent==0 && wire.extensionBad==0 && check.preserved() && check.exactStreams()==2;
        result("Absence du témoin dans les échanges reçus du serveur de test",isolated);

        var id=project.id();
        store.close();
        try(var reopened=new ProjectStore(root)){
            var saved=reopened.open(id);
            var original=new DiscoveryStore(reopened,saved).summary(p.id());
            boolean persistent=original.filter().equals(selected.id()) && original.keepBytes()
                    && original.progress().stored()==p.stored() && reopened.integrity(saved)
                    && check.equals(review(reopened,saved,p,selected,device,wire));
            result("Réouverture, intégrité des trames et résultats inchangés",persistent);
            return persistent && check.passed() && isolated && split && allTagged;
        }
    }

    private static void result(String title,boolean ok){ System.out.println((ok?"PASS ":"FAIL ")+title); }

    private static boolean listen(ServerSocket server, AndroidLive live, CaptureJob job, AppTest selected)throws Exception {
        while(live.phase()!=AndroidLive.Phase.CONNECTED){
            if(!job.progress().active() || live.phase()==AndroidLive.Phase.CLOSED)return false;
            Thread.sleep(100);
        }
        System.out.println("Liaison établie. Dans chaque application indiquée, touchez Envoyer un message de test une fois.");
        server.setSoTimeout(500);
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(150);
        for(var app:List.of(selected,selected.control(),selected)){
            System.out.println("Maintenant, ouvrez "+app.display()+" et envoyez une fois.");
            while(true){
                if(!job.progress().active() || System.nanoTime()>=end)return false;
                Socket peer;
                try { peer=server.accept(); } catch(SocketTimeoutException wait){continue;}
                if(!exchange(peer,app))return false;
                System.out.println("PASS serveur local, marqueur attendu reçu pour "+app.display());
                break;
            }
        }
        // Give the provider time to flush the last data. A timeout does not imply absence.
        Thread.sleep(4500);
        return job.progress().active();
    }

    private static boolean real(Path root, AppTest selected, ServerSocket server) throws Exception {
        var game=selected.checkApk();
        var witness=selected.control().checkApk();
        var api=new AndroidDevices();
        var device=checkDevice(api,game);
        var other=checkDevice(api,witness);
        require(device.provider().equals(other.provider()) && device.game().uid()!=other.game().uid(),
                "Identités ambiguës");
        System.out.println("PASS Nox, versions et UID distincts. Cible "+selected.display());
        if(!server.isBound()){
            server.setReuseAddress(false);
            server.bind(new InetSocketAddress(InetAddress.getByName(LOCAL),PORT),4);
        }
        try(var store=new ProjectStore(root)){
            bridge(server);
            var project=store.create("Contrôle Nox "+selected.name(),"");
            var live=new AndroidLive(api,device,game);
            var wire=new WireCheck(device.game().uid(),other.game().uid());
            var feed=new AndroidPcap.WithResolver(){
                public InputStream call() throws IOException { return wire.tap(live.call()); }
                public AndroidResolver resolver(){ return live.resolver(); }
            };
            System.out.println("Vérifiez la demande PCAPdroid et le VPN dans Nox. Aucun accord automatique du script.");
            boolean both;
            Discovery.Progress end;
            try(var service=new CaptureService(store,project)){
                var job=service.android(device.pseudonym(),game.packageName(),OPTIONS,feed);
                var shutdown=new Thread(()->{job.stop();job.await();});
                Runtime.getRuntime().addShutdownHook(shutdown);
                try { both=listen(server,live,job,selected); }
                finally {
                    job.stop();
                    end=job.await();
                    Arrays.fill(wire.scratch,(byte)0);
                    Runtime.getRuntime().removeShutdownHook(shutdown);
                    System.out.println("Arrêt demandé. Vérifiez la fin du VPN dans Nox. État de fermeture "+live.cleanup());
                }
            }
            result("Envois cible, témoin, cible pendant le direct",both);
            if(end.issue().matches("ANDROID_[A-Z_]{1,48}"))System.out.println("Code de collecte "+end.issue());
            result("Fin de session sans rejet ni avertissement",end.state().equals("COMPLETE") && end.rejected()==0);
            boolean correct=compare(root,store,project,selected,device,end,wire,both);
            require(live.cleanup()==AndroidLive.Cleanup.NONE,"Vérifiez l’arrêt PCAPdroid et la liaison avant un nouvel essai");
            return correct && end.state().equals("COMPLETE") && end.rejected()==0;
        }
    }

    // Generated fixture only. No ADB connection, VPN, native integration or existing project.
    private static byte[] example(AppTest app,int uid,int port,boolean inbound,int seq,int flags,String body){
        byte[] data = body.getBytes(US_ASCII);
        int n = 54+data.length;
        int len = ((n+3)&~3)+32;
        var b = ByteBuffer.allocate(len);
        int from=0x0ad7ad01, to=0xac104b02;
        b.putShort(12,(short)0x0800).put(14,(byte)0x45).putShort(16,(short)(n-14))
            .put(22,(byte)64).put(23,(byte)6).putInt(26,inbound?to:from).putInt(30,inbound?from:to)
            .putShort(34,(short)(inbound?PORT:port)).putShort(36,(short)(inbound?port:PORT))
            .putInt(38,seq).putInt(42,1).put(46,(byte)0x50).put(47,(byte)flags);
        b.position(54).put(data);
        b.position(len-32).putInt(0x01072021).putInt(uid).put(app.display().getBytes(US_ASCII));
        CRC32 crc=new CRC32();
        crc.update(b.array(),0,len-4);
        b.putInt(len-4,Integer.reverseBytes((int)crc.getValue()));
        return b.array();
    }

    private static byte[] exampleFile(AppTest selected,int uid) throws IOException {
        var out=new ByteArrayOutputStream();
        try(var writer=new openthedoor.discovery.pcap.PcapWriter(out,false)){
            var link=new Wire.Link(0,0,1,32768,6,0,"","");
            writer.link(link);
            long now=1700000000000000L;
            for(int port=52001;port<=52002;port++){
                for(var bytes:List.of(
                        example(selected,uid,port,false,1000,2,""),
                        example(selected,uid,port,true,5000,18,""),
                        example(selected,uid,port,true,5001,24,"OTD_"),
                        example(selected,uid,port,true,5005,24,"READY\n"),
                        example(selected,uid,port,false,1001,24,selected.marker()),
                        example(selected,uid,port,true,5011,24,"OK\n"),
                        example(selected,uid,port,false,1001+selected.marker().length(),17,""),
                        example(selected,uid,port,true,5014,17,""))){
                    writer.packet(new Wire.Packet(link,now++,bytes.length,-1,bytes));
                }
            }
        }
        return out.toByteArray();
    }

    private static void selfTest(Path root,AppTest selected) throws Exception {
        var device=new Device("lab-01-private","SIMULATION","device","7.1.2",25,
                new App(Presence.INSTALLED,"1.0",1,10606,false),
                new App(Presence.INSTALLED,"2.0.5",98,10607,false));
        var wire=new WireCheck(10606,10608);
        var bytes=exampleFile(selected,10606);
        var feed=new AndroidPcap.WithResolver(){
            public InputStream call(){
                return wire.tap(new ByteArrayInputStream(bytes){
                    @Override public int read(byte[] b,int off,int len){return super.read(b,off,Math.min(len,7));}
                });
            }
            public AndroidResolver resolver(){return AndroidResolver.forDevice(device,selected.id());}
        };
        Check check;
        Discovery.Progress end;
        String id;
        try(var store=new ProjectStore(root)){
            var project=store.create("Contrôle synthétique "+selected.name(),"");
            id=project.id();
            try(var service=new CaptureService(store,project)){
                end=service.android(device.pseudonym(),selected.id(),OPTIONS,feed).await();
            }
            require(wire.complete() && wire.uidMatch==16 && wire.segmented==2 && wire.ports.size()==2 &&
                    end.stored()==16 && end.state().equals("PARTIAL"),"Trames de l’autotest");
            var summary=new DiscoveryStore(store,project).summary(end.id());
            require(summary.filter().equals(selected.id()) && summary.keepBytes(),"Périmètre enregistré");
            check=review(store,project,end,selected,device,wire);
            require(check.passed(),"Lecture de l’autotest");
        }
        try(var store=new ProjectStore(root)){
            var project=store.open(id);
            require(store.integrity(project) && check.equals(review(store,project,end,selected,device,wire)),
                    "Persistance de l’autotest");
        }
        var control=new WireCheck(10608,10606);
        bytes[bytes.length-1]^=1;
        control.update(bytes,0,bytes.length-1);
        require(!control.complete(),"Troncature non signalée");
        control.update(bytes,bytes.length-1,1);
        require(control.complete() && control.uidControl==15 && control.extensionBad==1,
                "Détection du témoin et du CRC");
    }

    private static void testServer(AppTest app) throws Exception {
        var local=InetAddress.getByName(LOCAL);
        try(var listener=new ServerSocket(0,1,local);var client=new Socket(Proxy.NO_PROXY)){
            listener.setSoTimeout(2500);
            client.connect(new InetSocketAddress(local,listener.getLocalPort()),2500);
            client.setSoTimeout(2500);
            var read=new FutureTask<>(()->{
                var input=client.getInputStream();
                if(!Arrays.equals(input.readNBytes(10),"OTD_READY\n".getBytes(US_ASCII)))return false;
                client.getOutputStream().write(app.marker().getBytes(US_ASCII));
                return Arrays.equals(input.readNBytes(3),"OK\n".getBytes(US_ASCII));
            });
            Thread.startVirtualThread(read);
            require(exchange(listener.accept(),app) && read.get(4,TimeUnit.SECONDS),"Échange de boucle locale");
        }
    }

    public static void main(String[] args) {
        try {
            require(args.length==2 && args[1].matches("[a-f0-9]{32}"),"Utiliser Test-Real95.ps1");
            var parent=Path.of("out","real95-"+args[1]).toAbsolutePath().normalize();
            require(parent.equals(parent.toRealPath()) && Files.isDirectory(parent,LinkOption.NOFOLLOW_LINKS),
                    "Dossier de test local requis");
            var root=Files.createDirectory(parent.resolve("proof"));
            if(args[0].equals("--self-test")){
                for(var app:AppTest.values()){
                    if(Files.isRegularFile(Path.of("out/android-lab/nox/Lab"+app.name()+".apk")))app.checkApk();
                    testServer(app);
                    selfTest(root.resolve(app.name()),app);
                }
                System.out.println("PASS contrôles hors ligne sur trames générées. NOT TESTED PCAPdroid réel.");
                return;
            }
            var apps=switch(args[0]){
                case "--authorized-game" -> List.of(AppTest.Game);
                case "--authorized-other" -> List.of(AppTest.Other);
                case "--authorized-both" -> List.of(AppTest.Game,AppTest.Other);
                default -> throw new TestFailure("Autorisation requise");
            };
            require("3.0.0-dev.9.5".equals(CaptureService.class.getPackage().getImplementationVersion()),
                    "Générer la distribution OpenTheDoor 3.0.0-dev.9.5 avant le contrôle réel");
            // Keep exclusive ownership across both rounds. Each observation rechecks the route.
            try(var server=new ServerSocket()){
                for(var app:apps)
                    require(real(root.resolve(app.name()),app,server),"Contrôle incomplet ou en échec");
            }
            if(apps.size()==2)System.out.println("PASS relance de l’observation sur la seconde application");
        } catch(TestFailure failure){
            System.err.println("FAIL "+failure.getMessage());
            System.exit(1);
        } catch(Exception | LinkageError | AssertionError failure){
            System.err.println("FAIL contrôle interrompu ("+failure.getClass().getSimpleName()+")");
            System.exit(1);
        }
    }
}
