package openthedoor.scan.formats;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.Detection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.nio.*;
import java.util.*;
import java.util.concurrent.CancellationException;

import static java.nio.charset.StandardCharsets.*;
import static openthedoor.scan.formats.FixturesTestData.*;
import static org.junit.jupiter.api.Assertions.*;

final class FormatsTest {
    private final Formats reader=new Formats();
    private final List<Fact> facts=new ArrayList<>();
    private final List<Artifact> files=new ArrayList<>();
    private Detection add(String path,byte[] b,String... children) {
        Detection d=reader.inspect(path,b,b.length,List.of(children),facts::add);
        files.add(new Artifact(path,d.format(),d.category(),d.support(),d.cpu(),b.length,-1,"","","",false));
        return d;
    }
    private Detection text(String text) { return add("@",text.getBytes(UTF_8)); }
    private Fact get(String key) {
        return facts.stream().filter(f->f.key().equals(key)).findFirst()
                .orElseThrow(()->new AssertionError("Missing "+key+" in "+facts));
    }
    private void engines() { reader.engines(files,List.copyOf(facts),facts::add); }
    private Fact engine(String key) {
        Fact entry=get(key);
        assertEquals("ENGINE",entry.kind());
        return entry;
    }
    private static ByteBuffer mutable(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }

    @Test void managedCliTablesAssemblyOwnerAndUtf16Literal() {
        Detection d=add("Data/Managed/Assembly-CSharp.dll",cli());
        assertEquals(".NET",d.format());
        assertEquals("STRUCTURE",d.support());
        assertEquals("AnyCPU",d.cpu());
        assertEquals("2.5.0.0",get("cli.assemblyVersion").value());
        assertEquals("System.Net.Http",get("cli.assemblyRef").value());
        assertEquals("Example",get("cli.namespace").value());
        assertEquals("Example.Messenger",get("cli.type").value());
        assertEquals("Example.Messenger::Send",get("cli.method").value());
        Fact literal=get("CLI_LITERAL");
        assertEquals("UTF-16LE",literal.encoding());
        assertEquals("https://example.test/config",literal.value());
        assertEquals(literal.value(),new String(cli(),(int)literal.offset(),literal.length(),UTF_16LE));
        add("lib/arm64-v8a/libmonobdwgc-2.0.so",elf());
        engines();
        assertEquals("LIKELY",engine("Unity Mono").status());
        assertTrue(engine(".NET").value().contains("CIL"));
    }

    @Test void brokenSectionMappingDoesNotProduceAssembly() {
        byte[] pe=cli();
        mutable(pe).putInt(360,0x5000);
        assertEquals("PARTIAL",add("hello.exe",pe).support());
        assertEquals("WARNING",get("PE_RVA").kind());
        engines();
        assertEquals("UNKNOWN",engine("Unknown").status());
    }

    @Test void executableAndSharedImageFromFlagsEvenWithWrongName() {
        byte[] pe=cli();
        mutable(pe).putInt(360,0);
        assertEquals("DLL",add("a.txt",pe).format());
        mutable(pe).putShort(150,(short)2);
        assertEquals("EXE",add("b.txt",pe).format());
        assertEquals("SO",add("c.txt",elf()).format());
    }

    @ParameterizedTest @ValueSource(ints={27,29,31})
    void metadataImagesMethodsLiteralOffsetsAndCpu(int version) {
        byte[] data=il2cpp(version);
        Detection d=add("global-metadata.dat",data);
        assertEquals("IL2CPP",d.format());
        assertEquals("STRUCTURE",d.support());
        assertEquals(Integer.toString(version),get("il2cpp.version").value());
        assertEquals("Assembly-CSharp.dll",get("il2cpp.image").value());
        assertEquals("Example.Chat",get("il2cpp.type").value());
        assertEquals("Example.Chat::ReadMessage",get("il2cpp.method").value());
        Fact literal=get("IL2CPP_LITERAL");
        assertEquals("wss://example.test/play",literal.value());
        assertEquals(literal.value(),new String(data,(int)literal.offset(),literal.length(),UTF_8));
        add("lib/arm64-v8a/libil2cpp.so",elf());
        engines();
        Fact unity=engine("Unity IL2CPP");
        assertEquals("LIKELY",unity.status());
        assertTrue(unity.value().contains("ARM64"));
        assertTrue(facts.stream().anyMatch(f->f.key().equals("Unity IL2CPP") && f.path().equals("global-metadata.dat")));
    }

    @Test void unsupportedAndMalformedMetadataAreExplicit() {
        assertEquals("RECOGNIZED",add("a",il2cpp(24)).support());
        assertEquals("WARNING",get("UNSUPPORTED_IL2CPP_VERSION").kind());
        byte[] data=il2cpp(29);
        mutable(data).putInt(160,Integer.MAX_VALUE);
        assertEquals("PARTIAL",add("b",data).support());
        assertEquals("WARNING",get("INVALID_STRUCTURE").kind());
        assertTrue(facts.stream().noneMatch(f->f.kind().equals("CLASS")));
        engines();
        assertEquals("UNKNOWN",engine("Unknown").status());
    }

    @Test void truncatedWindowProducesWarningWithoutSeeking() {
        byte[] data=il2cpp(29);
        Detection d=reader.inspect("@",Arrays.copyOf(data,300),data.length,List.of(),facts::add);
        assertEquals("PARTIAL",d.support());
        assertEquals("WARNING",get("OUT_OF_WINDOW").kind());
        assertEquals("wss://example.test/play",get("IL2CPP_LITERAL").value());
        assertTrue(facts.stream().noneMatch(f->f.kind().equals("METHOD")));
    }

    @Test void dexIdReferencesRemainDistinctFromClassDefinitions() {
        byte[] b=dex();
        assertEquals("STRUCTURE",add("example",b).support());
        assertEquals("okhttp3.Client",get("dex.classDef").value());
        assertEquals("okhttp3.Client::send",get("dex.methodId").value());
        assertEquals("POSSIBLE",get("dex.package").status());
        Fact literal=facts.stream().filter(f->f.value().contains("example.test")).findFirst().orElseThrow();
        assertEquals("MUTF-8",literal.encoding());
        assertEquals("https://example.test/é",new String(b,(int)literal.offset(),literal.length(),UTF_8));
        engines();
        assertEquals("DEX",engine("Android").context());
        assertTrue(facts.stream().noneMatch(f->f.key().equals("Java")));
    }

    @Test void noAssumptionForDexContainers() {
        byte[] data=dex();
        data[5]='4';
        data[6]='1';
        assertEquals("RECOGNIZED",add("@",data).support());
        assertEquals("WARNING",get("UNSUPPORTED_DEX_VERSION").kind());
        assertTrue(facts.stream().noneMatch(f->f.kind().equals("CLASS")));
    }

    @ParameterizedTest @ValueSource(booleans={false,true})
    void androidBinaryXmlUtf8AndUtf16TypedAttributes(boolean utf8) {
        Detection d=add("AndroidManifest.xml",binaryManifest(utf8));
        assertEquals("AXML",d.format());
        assertEquals("MANIFEST",d.category());
        assertEquals("STRUCTURE",d.support());
        assertEquals("test.synthetic",get("android.package").value());
        assertEquals("42",get("android.versionCode").value());
        assertEquals("Synthétique",get("android.label").value());
        assertEquals("@0x7f10001",get("android.networkSecurityConfig").value());
        assertTrue(get("android.label").offset()>0);
    }

    @Test void manifestTextAndNetworkDeclarations() {
        Detection d=text("""
                <manifest package='test.local' xmlns:android='http://schemas.android.com/apk/res/android'
                    android:versionCode='12' android:versionName='3.7'>
                  <uses-sdk android:minSdkVersion='22' android:targetSdkVersion='34'/>
                  <uses-permission android:name='android.permission.INTERNET'/>
                  <application android:label='Example' android:networkSecurityConfig='@xml/network'>
                    <service android:name='.DemoService'/><activity android:name='.Menu'/>
                  </application>
                </manifest>""");
        assertEquals("MANIFEST",d.category());
        assertEquals("3.7",get("android.versionName").value());
        assertEquals("22",get("android.minSdkVersion").value());
        assertEquals("34",get("android.targetSdkVersion").value());
        assertEquals("android.permission.INTERNET",get("android.permission").value());
        assertEquals(".DemoService",get("android.service").value());
        assertEquals(".Menu",get("android.activity").value());
        assertEquals("@xml/network",get("android.networkSecurityConfig").value());
        text("<network-security-config><domain-config cleartextTrafficPermitted='false'><domain>api.example.test</domain></domain-config></network-security-config>");
        assertEquals("false",get("android.cleartextTrafficPermitted").value());
        assertEquals("api.example.test",get("android.domain").value());
    }

    @Test void externalDeclarationsRefused() {
        assertEquals("PARTIAL",text("<!DOCTYPE manifest [<!ENTITY x SYSTEM 'urn:test:never'>]><manifest>&x;</manifest>").support());
        assertEquals("WARNING",get("UNSUPPORTED_XML").kind());
    }

    @ParameterizedTest @CsvSource(delimiter='|',value={
            "JSON|{\"demo\":true}", "XML|<config/>", "PROPERTIES|host=example.test",
            "HTML|<!DOCTYPE html><html></html>", "TEXT|simple text"
    }) void formatsFromSyntaxDespiteWrongSuffix(String format,String data) {
        assertEquals(format,add("false.apk",data.getBytes(UTF_16LE)).format());
    }

    @Test void configHeuristicsAndUnknownBytes() {
        assertEquals("INI",text("[demo]\nhost=example.test").format());
        assertEquals("YAML",text("host: example.test\nport: 42").format());
        assertEquals("TEXT",text("{broken}").format());
        assertEquals("UNSUPPORTED",add("GameAssembly.dll",new byte[]{0,0,1,2,3}).support());
    }

    private Detection zip(String path,String... children) {
        return add(path,"PK\3\4".getBytes(US_ASCII),children);
    }

    @Test void archiveLayoutAndAmbiguity() {
        assertEquals("APK",zip("@","AndroidManifest.xml").format());
        assertEquals("APKM",zip("@","info.json","base.apk").format());
        assertEquals("XAPK",zip("@","manifest.json","base.apk").format());
        assertEquals("APKS",zip("@","toc.pb","splits/one.apk").format());
        assertEquals("AAB",zip("@","BundleConfig.pb","base/manifest/AndroidManifest.xml").format());
        assertEquals("JAR",zip("@","META-INF/MANIFEST.MF","com/demo/Example.class").format());
        assertEquals("ZIP",zip("fake.apk","file.txt").format());
        assertEquals("OBB",zip("main.1.test.obb","x").format());
        assertEquals("WARNING",get("ZIP_OBB_HINT").kind());
    }

    @Test void optionalObbFooterIsRecognizedIndependentlyOfFilename() {
        byte[] pkg="test.synthetic".getBytes(UTF_8);
        var b=little(128);
        b.position(b.capacity()-32-pkg.length).putInt(1).putInt(42).putInt(0).putLong(0);
        b.putInt(pkg.length).put(pkg).putInt(24+pkg.length).putInt(0x01059983);
        assertEquals("OBB",add("@",b.array()).format());
        assertEquals("test.synthetic",get("android.package").value());
        assertEquals("42",get("android.versionCode").value());
    }

    @ParameterizedTest @ValueSource(booleans={true,false})
    void crossSplitOnlyForCompatiblePackages(boolean compatible) {
        zip("@","manifest.json","base.apk","config.apk");
        zip("base.apk","AndroidManifest.xml","assets/global-metadata.dat");
        zip("config.apk","AndroidManifest.xml","lib/arm64-v8a/libil2cpp.so");
        add("base.apk!/AndroidManifest.xml",binaryManifest(true));
        String split="<manifest package='test.synthetic' versionCode='"+(compatible?"42":"43")+"' split='config.arm64_v8a'/>";
        add("config.apk!/AndroidManifest.xml",split.getBytes(UTF_8));
        add("base.apk!/assets/global-metadata.dat",il2cpp(29));
        add("config.apk!/lib/arm64-v8a/libil2cpp.so",elf());
        engines();
        assertEquals(compatible?2:0,facts.stream().filter(f->f.key().equals("android.splitGroup")).count());
        assertEquals(compatible?"LIKELY":"POSSIBLE",engine("Unity IL2CPP").status());
        assertEquals("libil2cpp.so",get("android.nativeLibrary").value());
        assertEquals("arm64-v8a",get("android.abi").value());
        assertTrue(engine("Android native").value().contains("ARM64"));
    }

    @Test void bytecodeAirAndFlashMayCoexist() {
        zip("@","META-INF/AIR/application.xml","main.swf");
        add("META-INF/AIR/application.xml","<application xmlns='http://ns.adobe.com/air/application/3.2'/>".getBytes(UTF_8));
        byte[] swf=little(16).put("FWS".getBytes(US_ASCII)).put((byte)9).putInt(16).put((byte)8).array();
        assertEquals("SWF",add("main.swf",swf).format());
        assertEquals("CLASS",add("Other",javaClass()).format());
        engines();
        assertEquals("LIKELY",engine("Flash").status());
        assertEquals("LIKELY",engine("Adobe AIR").status());
        assertEquals("LIKELY",engine("Java").status());
    }

    @Test void jvmConstantPoolMembersAndLiteralProvenance() {
        var b=javaClass();
        assertEquals("STRUCTURE",add("test.bin",b).support());
        assertEquals("demo.Test",get("jvm.class").value());
        assertEquals("demo.Test::open",get("jvm.method").value());
        var literal=get("JVM_LITERAL");
        assertEquals("https://example.test/",literal.value());
        assertEquals(literal.value(),new String(b,(int)literal.offset(),literal.length(),US_ASCII));
    }

    @ParameterizedTest @CsvSource({"true,true","true,false","false,true","false,false"})
    void elfNeededFollowsProgramHeadersAndMappedStringTable(boolean wide,boolean bigEndian) {
        assertEquals("STRUCTURE",add("lib.so",linkedElf(wide,bigEndian)).support());
        assertEquals("libsample.so",get("elf.needed").value());
        assertEquals(289,get("elf.needed").offset());
        assertEquals(bigEndian?"BE":"LE",get("elf.endian").value());
    }

    @Test void secondaryHintsRequireStructureAndKeepUncertainty() {
        text("UnityPlayer.dll version 2026.1");
        add("lib/arm/libUE4.so",elf());
        add("lib/arm/libcocos2dcpp.so",elf());
        add("assets/data.pck",little(24).putInt(0x43504447).putInt(2).putInt(4).putInt(3).putInt(2).array());
        text("<html></html>");
        byte[] pe=cli();
        mutable(pe).putInt(360,0).putShort(150,(short)2);
        add("example.exe",pe);
        add("resources/app.asar",new byte[22]);
        add("resources.pak",new byte[22]);
        engines();
        for(String key:List.of("Unreal Engine","Cocos2d","Godot","HTML5","Electron"))
            assertEquals("POSSIBLE",engine(key).status());
        assertTrue(facts.stream().noneMatch(f->f.key().startsWith("Unity")));
    }

    @Test void badLengthAndTruncationNeverEscapeTheReader() {
        var random=new Random(2719);
        for(byte[] sample:List.of(cli(),il2cpp(31),elf(),linkedElf(true,false),javaClass(),binaryManifest(false),binaryManifest(true),dex())) {
            for(int i=0;i<sample.length;i+=7) {
                Detection d=reader.inspect("@",Arrays.copyOf(sample,i),sample.length,List.of(),f->true);
                assertNotNull(d);
            }
            for(int i=0;i<128;i++) {
                byte[] copy=sample.clone();
                mutable(copy).putInt(random.nextInt(copy.length-3),random.nextInt());
                assertNotNull(reader.inspect("@",copy,copy.length,List.of(),f->true));
            }
        }
    }

    @Test void cancellationAndBudgetAreObserved() {
        assertEquals("PARTIAL",reader.inspect("@",cli(),2048,List.of(),f->false).support());
        Thread.currentThread().interrupt();
        try { assertThrows(CancellationException.class,()->add("@",dex())); }
        finally { Thread.interrupted(); }
    }
}
