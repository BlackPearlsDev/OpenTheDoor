package openthedoor.storage;

import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import openthedoor.discovery.CaptureService;
import openthedoor.network.ListenerConfig;
import openthedoor.network.NetworkService;
import openthedoor.network.Transport;
import openthedoor.scan.Analysis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static openthedoor.storage.GuidedInvestigation.*;

/** Synthetic files and owned loopback only. No native capture, external analyzers or client execution. */
@Timeout(30)
class GuidedInvestigationTest {
    @TempDir Path temp;

    private Path android(String name) throws IOException {
        Path input=temp.resolve(name);
        try(var zip=new ZipOutputStream(Files.newOutputStream(input))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write("""
                    <manifest package="org.example.synthetic" xmlns:android="http://schemas.android.com/apk/res/android"
                       android:versionName="2.3"><application android:label="Fixture"/></manifest>
                    """.getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("assets/config.json"));
            zip.write("{\"api\":\"https://game.example.org/api\"}".getBytes(StandardCharsets.UTF_8));
        }
        return input;
    }

    private ProjectStore open() { return new ProjectStore(temp.resolve("workspace")); }

    @Test void headersAndArchiveLayoutTakePrecedenceOverSuffix() throws Exception {
        var apk=android("wrong.exe");
        var before=Files.readAllBytes(apk);
        assertEquals(new Preview("wrong.exe",before.length,"APK","Android"),preview(apk));
        assertArrayEquals(before,Files.readAllBytes(apk));

        var image=ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        image.putShort(0,(short)0x5a4d).putInt(60,64).putInt(64,0x4550).putShort(68,(short)0x8664);
        image.putShort(70,(short)1).putShort(84,(short)112).putShort(86,(short)2).putShort(88,(short)0x20b);
        var exe=Files.write(temp.resolve("wrong.apk"),image.array());
        assertEquals(new Preview("wrong.apk",512,"EXE","Windows"),preview(exe));
        try(var store=open()) {
            var research=new Research(store,store.create("Synthetic",""));
            var game=describe(research.analyze(exe,Analysis.Options.DEFAULT,v->{}));
            assertEquals(List.of("x86-64"),game.architectures());
            assertEquals("Windows",game.platform());
            assertEquals("wrong.apk",game.name());
        }
        Files.writeString(exe,"MZ");
        assertEquals("",preview(exe).platform());
        Files.writeString(exe,"PK\003\004");
        assertEquals("ZIP",preview(exe).format());
    }

    @Test void foldersSuggestDirectFilesOnlyAndNeverExecuteAnything() throws Exception {
        var nested=Files.createDirectory(temp.resolve("other"));
        Files.writeString(nested.resolve("not-selected.exe"),"synthetic");
        Files.writeString(temp.resolve("uninstall.exe"),"synthetic");
        for(int i=0;i<20;i++) Files.writeString(temp.resolve("text"+i+".txt"),"synthetic");
        var game=android("game.apk");
        assertEquals("DIRECTORY",assertThrows(IOException.class,()->preview(temp)).getMessage());
        assertEquals(12,suggest(temp).size());
        assertEquals(game,suggest(temp).getFirst());
        Files.writeString(game,"");
        assertEquals("EMPTY",assertThrows(IOException.class,()->preview(game)).getMessage());
    }

    @Test void pinnedRunSurvivesCacheHitsRelinkingAndMissingInput() throws Exception {
        var file=android("client.apk");
        String id;
        long pinned;
        try(var store=open()) {
            var project=store.create("Synthetic","");
            id=project.id();
            var guide=new GuidedInvestigation(store,project);
            assertEquals(1,guide.load().step());
            guide.save(2,file,0,false,"","","");
            assertEquals(file,guide.load().file());
            var research=new Research(store,project);
            var first=research.analyze(file,Analysis.Options.DEFAULT,v->{});
            pinned=first.id();
            var result=describe(first);
            assertEquals("Fixture",result.name());
            assertEquals("2.3",result.version());
            assertEquals("Android",result.platform());
            assertTrue(result.important().contains("assets/config.json"));
            assertEquals(3,result.files());
            assertTrue(result.endpoints().stream().anyMatch(e->e.domain().equals("game.example.org")));
            guide.save(4,file,pinned,false,"","","IMPORT");
            assertTrue(research.analyze(file,Analysis.Options.DEFAULT,v->{}).cached());
            assertNotEquals(pinned,research.analyze(null,Analysis.Options.DEFAULT,v->{}).id());
            var moved=Files.move(file,temp.resolve("relinked.apk"));
            store.relink(project,store.artifacts(project).getFirst().id(),moved);
            assertEquals(moved,guide.load().file());
            Files.delete(moved);
        }
        try(var store=open()) {
            var project=store.open(id);
            var guide=new GuidedInvestigation(store,project);
            assertEquals(4,guide.load().step());
            assertEquals(pinned,guide.load().run());
            assertEquals("Fixture",describe(new Research(store,project).load(pinned)).name());
            assertTrue(store.integrity(project));
        }
    }

    @Test void privateBoundedHistoryIsNotExportedAndRemainsInPrivateBackup() throws Exception {
        try(var store=open()) {
            var project=store.create("Synthetic","");
            var guide=new GuidedInvestigation(store,project);
            guide.save(2,android("PRIVATE_CLIENT.apk"),0,false,"","","");
            for(int i=0;i<29;i++) guide.attempt("PRIVATE_TRIAL",String.valueOf(i));
            var state=guide.load();
            assertEquals(24,state.history().size());
            assertEquals("28",state.history().getFirst().outcome());
            assertTrue(new Inquiries(store,project).history(0).isEmpty());
            assertThrows(IllegalArgumentException.class,()->guide.attempt("invalid/token","ok"));
            assertThrows(IllegalArgumentException.class,()->guide.save(4,null,42,false,"","",""));
            assertEquals(state,guide.load());
            var config=temp.resolve("settings.json");
            store.exportConfig(project,config);
            assertFalse(Files.readString(config).contains("PRIVATE_"));
            var share=temp.resolve("share.zip");
            ShareArchive.codexV8(store,project,share);
            try(var zip=new ZipFile(share.toFile())) {
                for(var entry:zip.stream().toList()) try(var stream=zip.getInputStream(entry)) {
                    assertFalse(new String(stream.readAllBytes(),StandardCharsets.UTF_8).contains("PRIVATE_"));
                }
            }
            var backup=temp.resolve("private.sqlite");
            store.backup(project,backup);
            var restored=store.restore(backup,"Restored");
            assertEquals(state,new GuidedInvestigation(store,restored).load());
            store.delete(project);
            assertTrue(store.integrity(restored));
        }
    }

    @Test void malformedBookmarkCannotSelectAnExternalFileOrPreventReopening() throws Exception {
        try(var store=open()) {
            var project=store.create("Synthetic","");
            var guide=new GuidedInvestigation(store,project);
            guide.save(2,android("client.apk"),0,false,"","","");
            for(String document:List.of("x".repeat(65537),"{","null",
                    """
                    {"step":3,"file":"../outside","run":0,"demo":false,"session":"","capture":"","method":"","history":[]}
                    """,
                    """
                    {"step":3,"file":"","run":0,"demo":false,"session":"","capture":"","method":"","history":[{}]}
                    """)) {
                store.write(project,db->Database.execute(db,"UPDATE research_history SET detail=? WHERE kind='GUIDE'",document));
                assertEquals(1,guide.load().step());
                assertNull(guide.load().file());
            }
            assertTrue(store.integrity(project));
        }
    }

    @Test void selectedCaptureAndRealLoopbackSessionStayProjectScoped() throws Exception {
        try(var store=open()) {
            var project=store.create("Synthetic","");
            var guide=new GuidedInvestigation(store,project);
            var other=new GuidedInvestigation(store,store.create("Different",""));
            var run=new Research(store,project).analyze(null,Analysis.Options.DEFAULT,v->{}).id();
            try(var service=new CaptureService(store,project)) {
                var demo=service.demo().await();
                assertTrue(demo.stored()>0);
                String capture=demo.id();
                guide.save(6,null,run,true,"",capture,"TEST");
                assertTrue(guide.load().demo());
                assertEquals(capture,guide.attempt("TEST","OK").history().getFirst().capture());
                assertThrows(IllegalArgumentException.class,()->other.save(6,null,0,true,"",capture,"TEST"));
                service.data().delete(capture);
                assertEquals("",guide.load().capture());
                assertEquals(4,guide.load().step());
            }
            String session;
            byte[] binary={0,42,-1,0,10};
            try(var net=new NetworkService(store,project)) {
                var cfg=ListenerConfig.local(Transport.TCP,0);
                net.save(cfg);
                net.start(cfg.id(),true,new char[0]);
                var listener=net.listener(cfg.id());
                session=listener.session();
                guide.save(5,null,run,true,session,"","LOCAL");
                try(var client=new Socket("127.0.0.1",listener.port())) {
                    client.setSoTimeout(5000);
                    client.getOutputStream().write(binary);
                    assertArrayEquals(binary,client.getInputStream().readNBytes(binary.length));
                }
                net.stop(cfg.id());
            }
            var state=guide.attempt("LOCAL","STOPPED");
            assertEquals(session,state.session());
            assertEquals(run,state.history().getFirst().run());
            assertThrows(IllegalArgumentException.class,()->other.save(5,null,0,false,session,"","LOCAL"));
            assertEquals(state,guide.load());
            new Sessions(project).delete(session);
            assertEquals("",guide.load().session());
            assertEquals(run,guide.load().run());
            assertTrue(store.integrity(project));
        }
    }
}
