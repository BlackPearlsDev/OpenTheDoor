package openthedoor.scan.signals;

import openthedoor.scan.Analysis.*;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.*;
import static org.junit.jupiter.api.Assertions.*;

final class SignalsTest {
    private final Signals scanner=new Signals();

    private List<Fact> scan(String path,byte[] bytes,Options options) throws IOException {
        var facts=new ArrayList<Fact>();
        var input=new ByteArrayInputStream(bytes);
        scanner.extract(path,input,options,facts::add);
        assertEquals(0,input.available());
        return facts;
    }

    private List<Fact> scan(String text) throws IOException {
        return scan("data.txt",text.getBytes(UTF_8),Options.DEFAULT);
    }

    private List<Endpoint> classify(List<Fact> facts) {
        return scanner.classify(List.copyOf(facts),Options.DEFAULT,facts::add);
    }

    private static Fact find(List<Fact> facts,String kind,String value) {
        return facts.stream().filter(f->f.kind().equals(kind) && f.value().equals(value)).findFirst()
                .orElseThrow(() -> new AssertionError(kind+" "+value+" absent"));
    }

    private static Endpoint endpoint(List<Endpoint> found,String value) {
        return found.stream().filter(e -> e.value().equals(value)).findFirst()
                .orElseThrow(()->new AssertionError(value+" absent"));
    }

    private static Set<String> protocols(List<Fact> facts) {
        return facts.stream().filter(f -> f.kind().equals("PROTOCOL")).map(Fact::key).collect(Collectors.toSet());
    }

    @Test void embeddedAdjacentEncodingsKeepDistinctSpansAndTerminators() throws Exception {
        var bytes=new java.io.ByteArrayOutputStream();
        bytes.write("narrow\0réseau\0".getBytes(UTF_8));
        int left=bytes.size();
        bytes.write("wideLE\0".getBytes(UTF_16LE));
        int right=bytes.size();
        bytes.write("wideBE\0".getBytes(UTF_16BE));
        var facts=scan("combined",bytes.toByteArray(),Options.DEFAULT);
        assertEquals(0,find(facts,"STRING","narrow").offset());
        assertEquals(7,find(facts,"STRING","réseau").offset());
        assertEquals(left,find(facts,"STRING","wideLE").offset());
        assertEquals(right,find(facts,"STRING","wideBE").offset());
        assertEquals("UTF-16BE",find(facts,"STRING","wideBE").encoding());
    }

    @Test void oddZeroFilledReadLengthsDoNotOverrunLookahead() throws Exception {
        var bytes=("\0".repeat(90001)+"wss://last.example.test").getBytes(UTF_8);
        var input=new ByteArrayInputStream(bytes) {
            @Override public int read(byte[] b,int off,int len) { return super.read(b,off,Math.min(131,len)); }
        };
        var facts=new ArrayList<Fact>();
        scanner.extract("test",input,Options.DEFAULT,facts::add);
        assertEquals(90001,find(facts,"ENDPOINT","wss://last.example.test").offset());
    }

    @Test void completeUriCanSupplyAnOtherwiseAmbiguousHostName() throws Exception {
        var endpoints=classify(scan("https://cdn.example.newsuffix/a http://intranet:7070/ http://8080/"));
        endpoint(endpoints,"cdn.example.newsuffix");
        assertEquals(7070,endpoint(endpoints,"http://intranet:7070/").port());
        assertEquals(3,endpoints.size());
    }

    @Test void repetitiveStringsShareOneSampleButEndpointsKeepSeparateOccurrences() throws Exception {
        var facts=scan("api.test\0".repeat(12));
        assertEquals(1,facts.stream().filter(f->f.kind().equals("STRING")).count());
        assertEquals(12,facts.stream().filter(f->f.kind().equals("ENDPOINT")).count());
        assertEquals(1,classify(facts).size());
        assertFalse(classify(facts).getFirst().reason().contains("MULTIPLE_SOURCES"));
    }

    @Test void streamsPast256MiBWithoutMaterializingLargeInputs() throws Exception {
        long padded=(256L<<20)+32758;
        String link="wss://last.example.test/all";
        var end=(link+"\0").getBytes(UTF_16LE);
        var input=new java.io.InputStream() {
            long remaining=padded;
            final ByteArrayInputStream tail=new ByteArrayInputStream(end);
            @Override public int read() { throw new AssertionError("bulk reads expected"); }
            @Override public int read(byte[] b,int off,int len) {
                if (remaining==0) return tail.read(b,off,len);
                int n=(int)Math.min(remaining,len);
                java.util.Arrays.fill(b,off,off+n,(byte)0);
                remaining-=n;
                return n;
            }
        };
        var facts=new ArrayList<Fact>();
        scanner.extract("large.dat",input,Options.DEFAULT,facts::add);
        var address=find(facts,"ENDPOINT",link);
        assertEquals(padded,address.offset());
        assertEquals("UTF-16LE",address.encoding());
        assertEquals(link.length()*2,address.length());
        assertEquals(0,input.tail.available());
    }

    @Test void fragmentedCharactersHaveByteAccurateSpans() throws Exception {
        String url="https://api.example.test/v2", run="Eté 日本 🦆 "+url;
        for (Charset charset:List.of(UTF_8,UTF_16LE,UTF_16BE)) {
            var bytes=(run+"\0").getBytes(charset);
            var input=new ByteArrayInputStream(bytes) {
                @Override public int read(byte[] b,int off,int len) { return super.read(b,off,Math.min(1,len)); }
            };
            var facts=new ArrayList<Fact>();
            scanner.extract("bundle!inner/resource.bin",input,Options.DEFAULT,facts::add);
            Fact string=find(facts,"STRING",run);
            assertEquals(charset.name(),string.encoding());
            assertEquals(run.getBytes(charset).length,string.length());
            assertEquals("NUL",string.context());
            assertEquals("bundle!inner/resource.bin",string.path());
            Fact address=find(facts,"ENDPOINT",url);
            assertEquals("Eté 日本 🦆 ".getBytes(charset).length,address.offset());
            assertEquals(url.getBytes(charset).length,address.length());
            assertEquals("CONFIRMED",address.status());
        }
    }

    @Test void bomAllowsNonLatinWideTextAndSurrogates() throws Exception {
        for (Charset charset:List.of(UTF_16LE,UTF_16BE)) {
            var facts=scan("text",("\ufeff你好星球\0早安星球 🚀").getBytes(charset),Options.DEFAULT);
            assertEquals(2,find(facts,"STRING","你好星球").offset());
            assertEquals(12,find(facts,"STRING","早安星球 🚀").offset());
        }
    }

    @Test void embeddedStringWhenAnOddNumberOfBytesPrecedeWideText() throws Exception {
        for (Charset charset:List.of(UTF_16LE,UTF_16BE)) {
            String content="socket=ws://localhost:9000/events";
            var bytes=content.getBytes(charset);
            var prefixed=new byte[bytes.length+3];
            java.util.Arrays.fill(prefixed,0,3,(byte)1);
            System.arraycopy(bytes,0,prefixed,3,bytes.length);
            var string=find(scan("x",prefixed,Options.DEFAULT),"STRING",content);
            assertEquals(3,string.offset());
            assertEquals(charset.name(),string.encoding());
            assertEquals(bytes.length,string.length());
        }
    }

    @Test void paddedTextPreservesAddressesAcrossDecoderAndWindowBoundaries() throws Exception {
        String url="wss://zone.test:5555/play";
        for (int pad:List.of(6072,6078,6080,8184,32760,131070)) {
            var facts=scan("X".repeat(pad)+url+"\0");
            assertEquals(pad,find(facts,"ENDPOINT",url).offset());
            assertEquals(1,facts.stream().filter(f -> f.kind().equals("ENDPOINT") && f.value().equals(url)).count());
            assertEquals(1,facts.stream().filter(f -> f.kind().equals("ENDPOINT") && f.value().equals("zone.test")).count());
        }
    }

    @Test void invalidUtf8SeparatesRunsAndPreservesOffsets() throws Exception {
        var facts=scan("data",HexFormat.of().parseHex("61626364c080eda080ff61626364656600"),Options.DEFAULT);
        assertEquals(0,find(facts,"STRING","abcd").offset());
        assertEquals(10,find(facts,"STRING","abcdef").offset());
    }

    @Test void legacySampleKeepsThreeUrlsAndThreeDomains() throws Exception {
        var facts=scan("""
                {"api":"https://api.example.org/v1/config.json","socket":"wss://play.example.org/session"}
                backup.example.net
                http://localhost:8080/default.json
                """);
        assertEquals(3,facts.stream().filter(f -> f.key().equals("URL")).count());
        assertEquals(3,facts.stream().filter(f -> f.key().equals("DOMAIN")).count());
        var endpoints=classify(facts);
        assertEquals(6,endpoints.size());
        var local=endpoint(endpoints,"http://localhost:8080/default.json");
        assertEquals("LOCAL",local.category());
        assertEquals(8080,local.port());
    }

    @Test void addressesAreValidatedWithoutGuessingPortsOrRoles() throws Exception {
        var facts=scan("host:example.test:1555 10.1.2.3:7777 2001:db8::1 [::1]:80 127.0.0.1 localhost"
                +" udp://[2001:db8::5]:1300 route=/v2/lobbies /api/account /graphql/players");
        var endpoints=classify(facts);
        assertEquals(1555,endpoint(endpoints,"example.test:1555").port());
        assertEquals(7777,endpoint(endpoints,"10.1.2.3:7777").port());
        assertNull(endpoint(endpoints,"2001:db8::1").port());
        assertEquals("LOCAL",endpoint(endpoints,"[::1]:80").category());
        assertEquals("LOCAL",endpoint(endpoints,"127.0.0.1").category());
        assertEquals("LOCAL",endpoint(endpoints,"localhost").category());
        assertEquals("UDP",endpoint(endpoints,"udp://[2001:db8::5]:1300").transport());
        assertEquals("API",endpoint(endpoints,"/v2/lobbies").category());
        assertEquals("API",endpoint(endpoints,"/api/account").category());
        assertEquals("API",endpoint(endpoints,"/graphql/players").category());
        assertTrue(endpoints.stream().noneMatch(e -> e.status().equals("CONFIRMED")));
    }

    @Test void rejectFilesMisleadingWordsVersionsAndInvalidAddresses() throws Exception {
        var facts=scan("""
                443 8080 65535 /tmp/config.xml /api/data.json C:\\game\\api\\config
                file=/v2/players assets/api/login myasset.js libtest.so controller.cs android.net package="com.demo.app"
                com.google.android.gms.ads version=1.2.3.4 name@example.test server.test:0 invalid.example:65536
                300.1.2.3 192.168.01.01 http://localhost:65536/ http://example.test:abc/path
                invalid..example bad_1.test [::gg]:22 wss://test.invalid:0 http://a..com/
                """);
        assertEquals(List.of(),classify(facts));
    }

    @Test void secretComponentsDoNotBecomeIndependentAddressesOrRawStrings() throws Exception {
        var facts=scan("endpoint=https:\\/\\/user:private@example.test:4444\\/token\\/sample?redirect=secret.test#fragment");
        var endpoints=classify(facts);
        assertEquals(2,endpoints.size());
        endpoint(endpoints,"https://example.test:4444/token/REDACTED");
        for (String secret:List.of("private","sample","redirect","secret.test","fragment"))
            assertFalse(facts.toString().contains(secret));
    }

    @Test void rolesUseFieldsSignaturesAndIndependentSources() throws Exception {
        var facts=scan("""
                backend.test login.example.test zone.example.test https://assets.test/files
                https://cdn.test/other http://sample.test/update ws://example.test/config
                https://api.test/v1/login analytics.example.test ads.example.test
                https://example.test/docs/version telemetry.example.test https://example.test/api
                https://www.facebook.com/user unknown.example.test api=other.example.test
                """);
        var endpoints=classify(facts);
        assertEquals("BACKEND",endpoint(endpoints,"backend.test").category());
        assertEquals("LOGIN",endpoint(endpoints,"login.example.test").category());
        assertEquals("SIMULATION",endpoint(endpoints,"zone.example.test").category());
        assertEquals("CONTENT",endpoint(endpoints,"https://assets.test/files").category());
        assertEquals("CDN",endpoint(endpoints,"https://cdn.test/other").category());
        assertEquals("UPDATE",endpoint(endpoints,"http://sample.test/update").category());
        assertEquals("CONFIG",endpoint(endpoints,"ws://example.test/config").category());
        assertEquals("LOGIN",endpoint(endpoints,"https://api.test/v1/login").category());
        assertEquals("ANALYTICS",endpoint(endpoints,"analytics.example.test").category());
        assertEquals("ADS",endpoint(endpoints,"ads.example.test").category());
        assertEquals("REFERENCE",endpoint(endpoints,"https://example.test/docs/version").category());
        assertEquals("TELEMETRY",endpoint(endpoints,"telemetry.example.test").category());
        assertEquals("THIRD_PARTY",endpoint(endpoints,"https://www.facebook.com/user").category());
        assertEquals("API",endpoint(endpoints,"https://example.test/api").category());
        assertEquals("API",endpoint(endpoints,"other.example.test").category());
        assertEquals("UNKNOWN",endpoint(endpoints,"unknown.example.test").status());
        facts.addAll(scan("settings.cfg","analytics.example.test".getBytes(UTF_8),Options.DEFAULT));
        facts.add(new Fact("NAMESPACE","dex.typeId","com.example.analytics","data.txt",12,4,"STRUCTURED","","CONFIRMED"));
        Endpoint analytics=endpoint(classify(facts),"analytics.example.test");
        assertTrue(analytics.reason().contains("CONFIG_FILE"));
        assertTrue(analytics.reason().contains("MULTIPLE_SOURCES"));
        assertTrue(analytics.reason().contains("LIBRARY"));
        assertEquals("HIGH",analytics.confidence());
    }

    @Test void customRulesAreLiteralScopedAndDeterministic() throws Exception {
        var facts=scan("api.test api9test.example");
        var options=new Options(Options.DEFAULT.limits(),256,5,true,true,true,"api.test=CONTENT\nAPI.TEST=LOGIN");
        var results=scanner.classify(List.copyOf(facts),options,facts::add);
        assertEquals("CONTENT",endpoint(results,"api.test").category());
        assertEquals("UNKNOWN",endpoint(results,"api9test.example").category());
        assertEquals("API",endpoint(classify(facts),"api.test").category());
        assertThrows(IllegalArgumentException.class,()->new Options(Options.DEFAULT.limits(),256,4,true,true,true,".*=API"));
    }

    @Test void keywordHintsAreNeverConfirmedProtocolUse() throws Exception {
        var facts=scan("TCP UDP HTTP TLS WebSocket MQTT AMF gRPC JSON XML Protocol Buffers MessagePack BSON CBOR"
                +" GZIP ZLIB DEFLATE LZ4 Zstandard");
        assertEquals(19,protocols(facts).size());
        assertTrue(facts.stream().filter(f->f.kind().equals("PROTOCOL")).allMatch(f->f.status().equals("POSSIBLE")));
        assertEquals(Set.of(),protocols(scan("notgrpc textgzip deflated httpstuff mqttish jsonp")));
        assertEquals(Set.of("TCP","UDP"),protocols(scan("System.Net.Sockets")));
    }

    @Test void fieldsAndLibraryHintsRetainTheirOwnSourceSpans() {
        var facts=new ArrayList<>(List.of(
                new Fact("METADATA","android.package","com.example.app","manifest",0,10,"STRUCTURED","AXML","CONFIRMED"),
                new Fact("METADATA","android.domain","play.example.test","manifest",10,8,"STRUCTURED","AXML","CONFIRMED"),
                new Fact("CLASS","dex.class","com.google.protobuf.MessageLite","dex",50,4,"STRUCTURED","DEX","CONFIRMED"),
                new Fact("ASSEMBLY","cli.assembly","Newtonsoft.Json","dll",24,12,"STRUCTURED",".NET","CONFIRMED"),
                new Fact("METHOD","dex.method","MqttClient::connect","dex",55,8,"STRUCTURED","DEX","CONFIRMED")));
        assertEquals(1,classify(facts).size());
        assertEquals(10,find(facts,"ENDPOINT","play.example.test").offset());
        assertEquals(50,find(facts,"PROTOCOL","google.protobuf").offset());
        assertEquals("ASSEMBLY",find(facts,"PROTOCOL","Newtonsoft.Json").context());
        assertEquals(Set.of("Protocol Buffers","MQTT","JSON"),protocols(facts));
        assertTrue(facts.stream().filter(f->f.kind().equals("PROTOCOL")).noneMatch(f->f.status().equals("CONFIRMED")));
    }

    @Test void headerHintsHandleCompressionWrappersAndFragments() throws Exception {
        assertEquals(Set.of("GZIP","DEFLATE"),markers("1f8b0800000000000000"));
        assertEquals(Set.of("ZLIB","DEFLATE"),markers("789c030000000001"));
        assertEquals(Set.of("Zstandard"),markers("28b52ffd"));
        assertEquals(Set.of("LZ4"),markers("04224d18"));
        assertEquals(Set.of(),markers("1f8b"));
        assertEquals(Set.of(),markers("1f8b08ff000000000000"));
        assertEquals(Set.of(),markers("789d030000000001"));
        assertTrue(protocols(scan("{\"hello\":12}\n<?xml version=\"1.0\"?>")).containsAll(Set.of("JSON","XML")));
    }

    private Set<String> markers(String hex) throws IOException {
        return protocols(scan("blob",HexFormat.of().parseHex(hex),Options.DEFAULT));
    }

    @Test void scannerContinuesAfterStringLimitAndCanDisableProtocolHints() throws Exception {
        var bytes=("prefix\0".repeat(4)+"\0".repeat(130000)+"https://late.test\n").getBytes(UTF_8);
        var facts=new ArrayList<Fact>();
        var input=new ByteArrayInputStream(bytes);
        scanner.extract("test",input,Options.DEFAULT,f->!f.kind().equals("STRING") && facts.add(f));
        assertEquals(0,input.available());
        find(facts,"ENDPOINT","https://late.test");
        assertTrue(protocols(facts).containsAll(Set.of("HTTP","TLS")));
        var none=new Options(Options.DEFAULT.limits(),0,10,true,true,false,"");
        var filtered=scan("test",bytes,none);
        assertEquals(2,scanner.classify(List.copyOf(filtered),none,filtered::add).size());
        assertTrue(filtered.stream().allMatch(f->f.kind().equals("ENDPOINT")));
    }

    @Test void cancellationDoesNotConsumeDataOrClearInterruptFlag() {
        Thread.currentThread().interrupt();
        try {
            var input=new ByteArrayInputStream(new byte[64]);
            assertThrows(InterruptedIOException.class,()->scanner.extract("test",input,Options.DEFAULT,f->true));
            assertEquals(64,input.available());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
    }
}
