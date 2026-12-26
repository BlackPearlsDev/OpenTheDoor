package openthedoor.scan.signals;

import openthedoor.scan.Analysis.Endpoint;
import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Analysis.Options;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

final class SignalsAccuracyTest {
    private final Signals scanner=new Signals();

    private List<Fact> scan(byte[] input) throws IOException {
        var facts=new ArrayList<Fact>();
        scanner.extract("test.bin",new ByteArrayInputStream(input),Options.DEFAULT,facts::add);
        return facts;
    }

    private Map<String,Endpoint> classify(List<Fact> facts) {
        return scanner.classify(List.copyOf(facts),Options.DEFAULT,facts::add).stream()
                .collect(Collectors.toMap(Endpoint::value,Function.identity()));
    }

    private Map<String,Endpoint> classify(String text) throws IOException {
        return classify(scan(text.getBytes(UTF_8)));
    }

    @Test void systemAndSdkRulesUseDomainBoundariesAndPriority() throws Exception {
        var expected=Map.ofEntries(
                Map.entry("player-auth.services.api.unity.com","UNITY"),
                Map.entry("playintegrity.googleapis.com","ANDROID_SDK"),
                Map.entry("docs.unity3d.com","REFERENCE"),
                Map.entry("www.msftconnecttest.com","SYSTEM"),
                Map.entry("connectivitycheck.gstatic.com","SYSTEM"),
                Map.entry("firebasecrashlytics.googleapis.com","CRASH"),
                Map.entry("o7.ingest.sentry.io","CRASH"),
                Map.entry("www.googleapis.com","THIRD_PARTY"),
                Map.entry("playintegrity.googleapis.com.example.test","UNKNOWN"),
                Map.entry("notmsftconnecttest.com","UNKNOWN"));
        var actual=classify(String.join("\n",expected.keySet()));
        assertEquals(expected.keySet(),actual.keySet());
        expected.forEach((v,role)->{
            Endpoint e=actual.get(v);
            assertEquals(role,e.category(),v);
            assertNotEquals("CONFIRMED",e.status());
            if (!role.equals("UNKNOWN")) assertEquals("SIGNATURE",e.reason());
        });
    }

    @Test void genericGameLabelsNeedEvidenceForBackendAndRoutesDisambiguate() throws Exception {
        var weak=classify("play.example.test game.example.test proxy.example.test");
        assertEquals(3,weak.size());
        for (Endpoint e:weak.values()) {
            assertEquals("UNKNOWN",e.category());
            assertEquals("WEAK_CONTEXT",e.reason());
        }
        var actual=classify("server_url=play.example.test:3000 https://backend.example.test/login");
        assertEquals("LOGIN",actual.get("https://backend.example.test/login").category());
        Endpoint server=actual.get("play.example.test:3000");
        assertEquals("BACKEND",server.category());
        assertEquals("FIELD PORT",server.reason());
        assertEquals("POSSIBLE",server.status());
    }

    @Test void addressLikeCodeRemainsEvidenceWhileExplicitHostFieldsTakePriority() throws Exception {
        var facts=scan("System.Net android.net namespace sample.test client.test() host=android.com".getBytes(UTF_8));
        assertEquals(Set.of("android.com"),classify(facts).keySet());
        var fragments=facts.stream().filter(f->f.kind().equals("FRAGMENT")).toList();
        assertEquals(4,fragments.size());
        assertTrue(fragments.stream().allMatch(f->f.context().equals("CODE_SYMBOL") && f.status().equals("UNKNOWN")));
    }

    @Test void invalidAddressesDoNotYieldNestedLiterals() throws Exception {
        assertEquals(Map.of(),classify("""
                badhttps://fake.example.org/api xyz-ws://hidden.test:80/ grpcs://[::1]:000999
                https://example.test:0/ https://:8080/example.test [::1]:oops [::1]:65536
                300.1.1.1 ::ffff:192.168.01.1 [::ffff:192.168.001.1] [::1 2001:db8::1%scope
                path=/api/asset file=/v3/local url=script.js api=data.json /v2/data\\assets C:\\api\\service local/api/resource
                éhidden.org é/v2/game hidden.testé version=1.2.3.4
                """));
        assertEquals(Set.of("::ffff:192.168.1.1","[2001:db8::1]:65535","/api/asset","x.ua","::1"),
                classify("::ffff:192.168.1.1 [2001:db8::1]:65535 route=/api/asset x.ua ::1").keySet());
    }

    @Test void windowEdgesPreserveFieldsAndRejectedPrefixes() throws Exception {
        for (int pad:List.of(6068,6074,6076,6079,6080,6082)) {
            String prefix=" ".repeat(pad);
            assertEquals("BACKEND",classify(prefix+"server=alpha.example.test"+" ".repeat(3000)).get("alpha.example.test").category());
            assertTrue(classify(prefix+"version=1.2.3.4"+" ".repeat(3000)).isEmpty());
            assertTrue(classify(prefix+"badhttps://invalid.example.test"+" ".repeat(3000)).isEmpty());
        }
    }

    @Test void structuredFieldsCanCorroborateButDoNotDuplicateAnOccurrence() {
        var facts=new ArrayList<>(List.of(
                new Fact("ENDPOINT","DOMAIN","play.example.test","resources.arsc",120,17,"ASCII","","CONFIRMED"),
                new Fact("STRING","ARSC_STRING","play.example.test","resources.arsc",120,17,"UTF-8","","CONFIRMED"),
                new Fact("METADATA","android.resource","play.example.test","resources.arsc",120,17,
                        "UTF-8","0x7f0100ff string/server_url default text @128","CONFIRMED"),
                new Fact("METADATA","android.resource","ignore.test","resources.arsc",160,11,
                        "UTF-8","0x7f010123 drawable/image default text @170","CONFIRMED"),
                new Fact("METADATA","cli.assemblyVersion","1.2.3.4","Assembly.dll",400,8,"STRUCTURED","","CONFIRMED")));
        var found=classify(facts);
        assertEquals(1,found.size());
        assertEquals("BACKEND",found.get("play.example.test").category());
        assertEquals("FIELD STRUCTURE",found.get("play.example.test").reason());
        assertEquals(1,facts.stream().filter(f->f.kind().equals("ENDPOINT")).count());
    }

    @Test void nearbyMalformedBytesOnlyDemoteBareAmbiguousPatterns() throws Exception {
        byte[] binary={(byte)0x80,(byte)0xc1,1,2,3,(byte)0xff,(byte)0xfa};
        var bytes=new ByteArrayOutputStream();
        for (String token:List.of("x.ua","::","6::ad","/api/items","ab.test\0","ip=::1","b.sg:8080","https://x.io",
                "api.example.org","203.0.113.11","2001:db8::1","\"a.ua\"")) {
            bytes.write(binary);
            bytes.write(token.getBytes(UTF_8));
        }
        var facts=scan(bytes.toByteArray());
        var fragments=facts.stream().filter(f->f.kind().equals("FRAGMENT")).toList();
        assertEquals(List.of("x.ua","::","6::ad","/api/items"),fragments.stream().map(Fact::value).toList());
        assertEquals(binary.length,fragments.getFirst().offset());
        assertTrue(fragments.stream().allMatch(f->f.context().equals("BINARY_BOUNDARY") && f.status().equals("UNKNOWN")));
        assertEquals(Set.of("ab.test","::1","b.sg:8080","https://x.io","x.io","api.example.org",
                "203.0.113.11","2001:db8::1","a.ua"),classify(facts).keySet());
        assertEquals(Set.of("x.ua","::"),classify("x.ua\0::").keySet());
    }
}
