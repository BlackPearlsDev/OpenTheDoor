package openthedoor.storage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import com.google.gson.*;
import openthedoor.lab.LabService;
import openthedoor.lab.LabWorkbench;
import openthedoor.lab.Protocol.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class LabShareTest {
    private static final String MARKER="CanaryStudy99";
    @TempDir Path temp;

    private static Map<String,JsonElement> inspect(Path path,String... excluded)throws Exception{
        var contents=new HashMap<String,JsonElement>();
        try(var zip=new ZipFile(path.toFile())){
            assertEquals(63,zip.size());
            for(var key:List.of("PROTOCOL_PROFILES","PROTOCOL_DEFINITIONS","MESSAGE_STRUCTURES","FIELD_DEFINITIONS",
                    "FRAMING_VALIDATION","DECODING_PIPELINES","PROTOCOL_TEST_RESULTS","PROTOCOL_EVIDENCE",
                    "SEQUENCE_ANALYSIS","PROFILE_VERSION_DIFF"))assertNotNull(zip.getEntry(key+".json"));
            assertNotNull(zip.getEntry("PROTOCOL_HYPOTHESES.md"));
            assertNotNull(zip.getEntry("PROTOCOL_LIMITATIONS.md"));
            for(var e:Collections.list(zip.entries())){
                var text=new String(zip.getInputStream(e).readAllBytes(),UTF_8);
                for(String marker:excluded)assertFalse(text.contains(marker),e.getName()+" leaked "+marker);
                if(e.getName().endsWith(".json"))assertNull(contents.put(e.getName(),JsonParser.parseString(text)));
            }
        }
        assertEquals("openthedoor.codex/7",contents.get("MANIFEST.json").getAsJsonObject().get("schema").getAsString());
        return contents;
    }
    private static List<JsonObject> rows(Map<String,JsonElement> files,String name){
        return files.get(name+".json").getAsJsonArray().asList().stream().map(JsonElement::getAsJsonObject).toList();
    }

    @Test void allVersionsOutcomesAndOriginsUseConsistentPrivateAliases()throws Exception{
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(MARKER,MARKER);
            var lab=new LabService(store,project);
            var p=lab.installDemo();
            var samples=lab.db.samples(p.id());
            var trial=new LabWorkbench(lab).run(p,1,samples,MARKER,MARKER,()->false,n->{}).report();
            var hidden=new Field(MARKER,"ASCII",-1,MARKER.length(),"BE","","",1,"",MARKER,"","","",0,Map.of(),MARKER,List.of());
            Profile privateProfile=new Profile(p.format(),UUID.randomUUID().toString(),MARKER,MARKER,MARKER,1,MARKER,
                    Framing.single(),List.of(new Message(MARKER,MARKER,"A",List.of(hidden))),List.of(new Step("ASCII",0,-1,"")));
            lab.db.save(privateProfile);
            var payload=MARKER.getBytes(UTF_8);
            lab.db.add(privateProfile.id(),new Sample(0,MARKER,"DEVELOPMENT",MARKER,"A",-1,"COMPLETE",null,payload));
            var service=new InspectionService(store,project);
            var source=service.demo();
            var first=service.entry(source,1);
            var origin=new InspectionService.Slice(source,1,first.flow(),first.reverse(),false,0,10);
            var linked=lab.db.add(privateProfile.id(),lab.selection(origin,()->false));
            lab.db.archive(privateProfile.id(),true);
            Path file=temp.resolve("v7.zip");
            ShareArchive.codexV7(store,project,file);
            var files=inspect(file,MARKER,source.id(),linked.anchor().proof(),p.id(),p.name(),privateProfile.id(),project.id(),
                    "Beacon","Véga","nameLength",trial.outcomes().getFirst().proof(),
                    HexFormat.of().formatHex(payload),Base64.getEncoder().encodeToString(payload));
            var manifest=files.get("MANIFEST.json").getAsJsonObject().getAsJsonObject("protocol_lab");
            assertEquals(2,manifest.get("profiles").getAsJsonArray().size());
            assertEquals(1,manifest.get("counterexamples").getAsInt());
            assertEquals(3,manifest.get("revisions").getAsInt());
            assertEquals(1,manifest.get("comparisons").getAsInt());
            assertEquals(samples.size(),manifest.get("distinct_samples_tested").getAsInt());
            assertEquals(1,manifest.get("origins").getAsJsonObject().get("CAPTURE").getAsInt());
            var evidence=rows(files,"PROTOCOL_EVIDENCE");
            var sequence=rows(files,"SEQUENCE_ANALYSIS");
            var results=rows(files,"PROTOCOL_TEST_RESULTS");
            assertEquals(samples.size()+2,evidence.size());
            assertEquals(evidence.size(),sequence.size());
            assertEquals(samples.size(),results.size());
            var changes=rows(files,"PROFILE_VERSION_DIFF").getFirst();
            assertTrue(changes.get("message_changes").getAsJsonObject().asMap().containsValue(new JsonPrimitive("ADDED")));
            for(int i=0;i<results.size();i++){
                var result=results.get(i);
                assertEquals(trial.outcomes().get(i).status(),result.get("status").getAsString());
                assertEquals(1,result.get("other_version").getAsInt());
                assertEquals(changes.get("report"),result.get("report"));
                assertTrue(evidence.stream().anyMatch(x->x.get("sample").equals(result.get("sample"))));
                assertTrue(sequence.stream().anyMatch(x->x.get("sample").equals(result.get("sample"))));
            }
            var capture=rows(files,"CAPTURE_SUMMARY").getFirst().get("capture");
            assertTrue(evidence.stream().anyMatch(x->capture.equals(x.getAsJsonObject("range").get("source"))));
            var fields=rows(files,"FIELD_DEFINITIONS");
            var ref=fields.stream().filter(x->x.has("length_from")).findFirst().orElseThrow().get("length_from");
            assertTrue(fields.stream().anyMatch(x->ref.equals(x.get("field"))));
            var second=temp.resolve("second.zip");
            ShareArchive.codexV7(store,project,second);
            assertNotEquals(changes.get("profile"),rows(inspect(second,MARKER),"PROFILE_VERSION_DIFF").getFirst().get("profile"));
            assertThrows(IOException.class,()->ShareArchive.codexV7(store,project,file));
            assertThrows(IOException.class,()->ShareArchive.codexV7(store,project,temp.resolve("wrong.pdf")));
        }
    }

    @Test void emptyProjectAndInterruptedProofNeverExposePartialPrivateOutput()throws Exception{
        try(var store=new ProjectStore(temp.resolve("workspace"))){
            var project=store.create(MARKER,MARKER);
            var file=temp.resolve("empty.zip");
            ShareArchive.codexV7(store,project,file);
            assertTrue(rows(inspect(file,MARKER),"PROTOCOL_PROFILES").isEmpty());
            new LabStore(store,project).save(LabService.blank());
            store.write(project,db->Database.execute(db,"UPDATE lab_versions SET definition=?",MARKER));
            var invalid=temp.resolve("invalid.zip");
            assertThrows(IllegalArgumentException.class,()->ShareArchive.codexV7(store,project,invalid));
            assertFalse(Files.exists(invalid));
            try(var files=Files.list(temp)){
                assertTrue(files.noneMatch(f->f.getFileName().toString().startsWith(".otd-")));
            }
        }
    }
}
