package openthedoor.storage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import openthedoor.capture.CaptureTarget;
import openthedoor.config.ServerConfig;
import openthedoor.discovery.decode.InspectionFrames;
import openthedoor.log.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.InspectionService.*;
import static org.junit.jupiter.api.Assertions.*;

class InspectionShareTest {
    @TempDir Path temp;
    private static final String PRIVATE="PrivateCanary77";
    private static final Set<String> EXTRA=Set.of("STREAM_INVENTORY.json","STREAM_INTEGRITY.json",
            "RECONSTRUCTION_REPORT.md","PACKET_ANALYSIS.json","PROTOCOL_HYPOTHESES.json","FRAMING_HYPOTHESES.json",
            "MESSAGE_GROUPS.json","BINARY_COMPARISONS.json","PACKET_ANNOTATIONS.json","DECODER_CAPABILITIES.json",
            "INSPECTION_LIMITATIONS.md");

    private static Map<String,JsonElement> inspect(Path archive,String... forbidden)throws IOException{
        var output=new HashMap<String,JsonElement>();
        try(var zip=new ZipFile(archive.toFile())){
            assertEquals(51,zip.size());
            for(String file:EXTRA)assertNotNull(zip.getEntry(file),file);
            for(var entry:Collections.list(zip.entries())){
                String name=entry.getName();
                assertTrue(name.endsWith(".json")||name.endsWith(".md"));
                String text=new String(zip.getInputStream(entry).readAllBytes(),UTF_8);
                for(String marker:forbidden)assertFalse(text.contains(marker),name);
                if(name.endsWith(".json"))assertNull(output.put(name,JsonParser.parseString(text)));
            }
        }
        assertEquals("openthedoor.codex/6",output.get("MANIFEST.json").getAsJsonObject().get("schema").getAsString());
        return output;
    }
    private static List<JsonObject> rows(Map<String,JsonElement> files,String name){
        return files.get(name+".json").getAsJsonArray().asList().stream().map(JsonElement::getAsJsonObject).toList();
    }

    @Test void inspectionUsesSharedAliasesForOriginsHypothesesAndDerivedRanges()throws Exception{
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(PRIVATE,PRIVATE);
            var service=new InspectionService(store,project);
            var book=new InspectionBook(service);
            var source=service.demo();
            long flow=service.entry(source,1).flow();
            int n=InspectionFrames.request(1).length();
            var a=new Slice(source,0,flow,false,true,0,n);
            var b=new Slice(source,0,flow,false,true,n,n);
            var compared=book.compare(book.anchor(a,()->false),book.anchor(b,()->false),true,()->false);
            assertEquals(1,compared.diff().modified());
            var group=book.group(0,PRIVATE,PRIVATE);
            book.add(group,List.of(a,b),()->false);
            book.group(0,PRIVATE,"");
            book.annotate(a,"MESSAGE",PRIVATE,PRIVATE,"POSSIBLE");
            book.profile(PRIVATE,"DELIMITER",0,"DEADBEEF");
            service.record(a,"HTTP","VALID");
            service.record(a,"FRAME/FIXED","HYPOTHESIS");
            service.record(b,"FRAME/"+PRIVATE,PRIVATE);
            service.record(b,"ZIP/"+PRIVATE,PRIVATE);
            service.record(b,PRIVATE,PRIVATE);
            var gap=service.entry(source,17);
            try(var engine=service.follow(source,gap.flow(),()->false,k->{})){
                assertEquals(5,engine.summary(false).missing());
            }
            var config=new Properties();
            config.setProperty("savePackets","true");
            var cfg=ServerConfig.from(config);
            cfg.setCapture(new CaptureTarget(project.database(),project.id(),project.quotaBytes()));
            String session;
            try(var logger=new SessionLogger(cfg,"tcp-listen")){
                logger.logPacket(TrafficDirection.CLIENT_TO_LISTENER,PRIVATE,PRIVATE,PRIVATE.getBytes(UTF_8));
                session=logger.sessionId();
            }
            var listener=new Source(false,session);
            var e=service.entry(listener,1);
            service.record(new Slice(listener,e.seq(),e.flow(),e.reverse(),false,0,PRIVATE.length()),"ASCII","VALID");
            var file=temp.resolve("v6.zip");
            ShareArchive.codexV6(store,project,file);
            var files=inspect(file,PRIVATE,"DEADBEEF",source.id(),session,project.id(),compared.a().proof(),
                    compared.b().proof(),"api.game.example","198.51.100.42","/move","192.0.2.10");
            var overview=files.get("MANIFEST.json").getAsJsonObject().getAsJsonObject("inspection");
            assertEquals(4,overview.get("directions").getAsInt());
            assertEquals(1,overview.get("profiles").getAsInt());
            assertEquals(0,overview.get("unreadable_anchors").getAsInt());
            assertEquals(2,overview.get("format_candidates").getAsInt());
            var capture=rows(files,"CAPTURE_SUMMARY").getFirst().get("capture");
            var flows=rows(files,"NETWORK_FLOWS");
            var inventory=rows(files,"STREAM_INVENTORY");
            var integrity=rows(files,"STREAM_INTEGRITY");
            assertEquals(4,inventory.size());assertEquals(4,integrity.size());
            for(var stream:inventory){
                assertEquals(capture,stream.get("source"));
                assertTrue(stream.get("flow").getAsString().startsWith("flow-"));
                assertTrue(stream.get("flow_first").getAsString().startsWith("packet-"));
                assertTrue(flows.stream().anyMatch(x->stream.get("flow").equals(x.get("flow"))));
                assertTrue(integrity.stream().anyMatch(x->stream.get("stream").equals(x.get("stream"))));
            }
            assertTrue(integrity.stream().anyMatch(x->x.get("state").getAsString().equals("GAPPED")
                    && x.get("missing").getAsInt()==5));
            assertTrue(integrity.stream().anyMatch(x->x.get("coverage").isJsonNull()));
            var findings=rows(files,"PACKET_ANALYSIS");
            var event=findings.stream().filter(x->"ASCII".equals(x.get("format").getAsString())).findFirst()
                    .orElseThrow().getAsJsonObject("range");
            assertEquals(rows(files,"SESSION_SUMMARY").getFirst().get("alias"),event.get("source"));
            assertTrue(event.get("observation").getAsString().startsWith("event-"));
            var note=rows(files,"PACKET_ANNOTATIONS").getFirst();
            assertEquals("hypothesis-1",note.get("hypothesis").getAsString());
            assertEquals("POSSIBLE",note.get("verdict").getAsString());
            var diff=rows(files,"BINARY_COMPARISONS").getFirst();
            assertEquals(note.get("range"),diff.get("a"));
            assertEquals(n,diff.getAsJsonObject("b").get("offset").getAsInt());
            assertEquals(1,diff.get("modified").getAsInt());
            var groups=rows(files,"MESSAGE_GROUPS");
            assertEquals(2,groups.size());
            assertEquals(2,groups.getFirst().getAsJsonArray("members").size());
            assertTrue(groups.getLast().getAsJsonArray("members").isEmpty());
            assertTrue(groups.getFirst().get("hypothesis_present").getAsBoolean());
            assertTrue(rows(files,"FRAMING_HYPOTHESES").stream().anyMatch(x->"FIXED".equals(x.get("format").getAsString())));
            assertTrue(rows(files,"PROTOCOL_HYPOTHESES").stream().allMatch(x->
                    findings.stream().anyMatch(f->f.get("analysis").equals(x.get("analysis")))));
            var second=temp.resolve("other.zip");
            ShareArchive.codexV6(store,project,second);
            assertNotEquals(capture,rows(inspect(second,PRIVATE),"CAPTURE_SUMMARY").getFirst().get("capture"));
            assertThrows(IOException.class,()->ShareArchive.codexV6(store,project,file));
            assertTrue(store.integrity(project));
        }
    }

    @Test void emptyAndMalformedEvidenceStayExplicitAndPrivate()throws Exception{
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(PRIVATE,PRIVATE);
            var empty=temp.resolve("empty.zip");
            ShareArchive.codexV6(store,project,empty);
            var first=inspect(empty,PRIVATE);
            assertTrue(rows(first,"STREAM_INTEGRITY").isEmpty());
            assertTrue(rows(first,"PACKET_ANALYSIS").isEmpty());
            var group=new InspectionBook(new InspectionService(store,project)).group(0,PRIVATE,PRIVATE);
            store.write(project,db->Database.execute(db,"INSERT INTO inspection_members VALUES(?,?,?,?)",group,PRIVATE,PRIVATE,0));
            var file=temp.resolve("corrupt.zip");
            ShareArchive.codexV6(store,project,file);
            var second=inspect(file,PRIVATE);
            assertEquals(1,second.get("MANIFEST.json").getAsJsonObject().getAsJsonObject("inspection")
                    .get("unreadable_anchors").getAsInt());
            var ref=rows(second,"MESSAGE_GROUPS").getFirst().getAsJsonArray("members").get(0);
            assertEquals("UNREADABLE",ref.getAsJsonObject().get("basis").getAsString());
        }
    }
}
