package openthedoor.scan.formats;

import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.*;
import openthedoor.scan.Coverage;
import openthedoor.scan.Modules.Detection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.*;
import java.util.*;
import java.util.concurrent.CancellationException;

import static java.nio.charset.StandardCharsets.*;
import static java.nio.ByteOrder.LITTLE_ENDIAN;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic chunks with known source positions, independent of any installed Android SDK. */
final class AndroidResourcesTest {
    private static final String TITLE="Café 🎮",NETWORK="res/xml/net.xml",URL="https://games.example.test/start";
    private static final String MANIFEST="""
            <manifest package="test.synthetic" versionCode="42" versionName="@string/build">
              <application label="@0x7f010001" networkSecurityConfig="@xml/net"/>
            </manifest>
            """;
    private final Formats reader=new Formats();
    private final List<Fact> facts=new ArrayList<>();
    private final List<Artifact> files=new ArrayList<>();

    private Detection add(String path,byte[] data,String... children) {
        Detection d=reader.inspect(path,data,data.length,List.of(children),facts::add);
        files.add(new Artifact(path,d.format(),d.category(),d.support(),d.cpu(),data.length,0,"","","",false));
        return d;
    }
    private void apk(String name,String xml) {
        add(name,new byte[]{80,75,3,4},"AndroidManifest.xml");
        add(name.equals("@")?"AndroidManifest.xml":name+"!/AndroidManifest.xml",xml.getBytes(UTF_8));
    }
    private Fact get(String key) {
        return facts.stream().filter(f->f.key().equals(key)).findFirst().orElseThrow(()->new AssertionError(key));
    }
    private void resolve() { reader.resolve(files,List.copyOf(facts),facts::add); }

    private String display(String format) {
        return Coverage.androidLabel(new Analysis("",format,files.size(),0,0,false,files,facts,List.of()),
                "test.synthetic",42);
    }

    private record Table(byte[] bytes,int title,int alias,int stringIndex,int stringChunk) {}

    private static int pool(ByteBuffer b,boolean utf8,String... strings) {
        int start=b.position(),data=start+28+4*strings.length;
        b.putShort((short)1).putShort((short)28).putInt(0).putInt(strings.length).putInt(0)
                .putInt(utf8?256:0).putInt(data-start).putInt(0).position(data);
        for(int i=0;i<strings.length;i++) {
            b.putInt(start+28+4*i,b.position()-data);
            String s=strings[i];
            if(utf8) {
                byte[] encoded=s.getBytes(UTF_8);
                b.put((byte)s.length()).put((byte)encoded.length).put(encoded).put((byte)0);
            } else b.putShort((short)s.length()).put(s.getBytes(UTF_16LE)).putShort((short)0);
        }
        while((b.position()&3)!=0) b.put((byte)0);
        b.putInt(start+4,b.position()-start);
        return data+2;
    }

    private static int type(ByteBuffer b,int type,int flags,boolean compact,int... triples) {
        int start=b.position(),count=triples.length/3,step=compact?8:16;
        int offset=(48+(flags==2?2:4)*count+3)&~3;
        b.putShort((short)0x201).putShort((short)48).putInt(offset+step*count)
                .put((byte)type).put((byte)flags).putShort((short)0).putInt(count).putInt(offset).putInt(28);
        b.position(start+48);
        for(int i=0;i<count;i++) {
            switch(flags) {
                case 1 -> b.putShort((short)i).putShort((short)(step*i/4));
                case 2 -> b.putShort((short)(step*i/4));
                default -> b.putInt(i*step);
            }
        }
        b.position(start+offset);
        for(int i=0;i<triples.length;i+=3) {
            if(compact) b.putShort((short)triples[i]).putShort((short)(8|triples[i+1]<<8));
            else b.putInt(8).putInt(triples[i]).putShort((short)8).put((byte)0).put((byte)triples[i+1]);
            b.putInt(triples[i+2]);
        }
        return start+offset;
    }

    private static Table table(int flags) {
        ByteBuffer b=ByteBuffer.allocate(4096).order(LITTLE_ENDIAN);
        b.putShort((short)2).putShort((short)12).putInt(0).putInt(1);
        int title=pool(b,flags!=1,TITLE,"3.1",NETWORK,URL,"Unused name","not-for-export");
        int pkg=b.position();
        b.putShort((short)0x200).putShort((short)288).putInt(0).putInt(127).put("test.synthetic".getBytes(UTF_16LE));
        b.putInt(pkg+268,288).position(pkg+288);
        pool(b,false,"string","xml","bool");
        b.putInt(pkg+276,b.position()-pkg);
        pool(b,true,"app_launcher_name","alias","build","net","service_url","allow","app_name","api_key");
        int chunk=b.position();
        int entries=type(b,1,flags,flags==2,0,3,0,1,1,0x7f010000,2,3,1,4,3,3,6,3,4,7,3,5);
        type(b,2,flags,flags==2,3,3,2);
        type(b,3,flags,flags==2,5,18,0);
        b.putInt(pkg+4,b.position()-pkg).putInt(4,b.position());
        return new Table(Arrays.copyOf(b.array(),b.position()),title,entries+(flags==2?12:28),chunk+48,chunk);
    }

    @ParameterizedTest @ValueSource(ints={0,1,2})
    void denseSparseAndCompactEntriesKeepTheActualEncodedLocation(int layout) {
        Table data=table(layout);
        apk("@",MANIFEST);
        add(NETWORK,"<network-security-config><base-config cleartextTrafficPermitted='@bool/allow'/></network-security-config>".getBytes(UTF_8));
        Detection d=add("resources.arsc",data.bytes);
        assertEquals("ARSC",d.format());
        assertEquals("CONFIG",d.category());
        resolve();
        Fact label=get("android.label.resolved");
        assertEquals(TITLE,label.value());
        assertEquals(TITLE,display("APK"));
        assertEquals("resources.arsc",label.path());
        assertEquals(data.title,label.offset());
        var charset=layout==1?UTF_16LE:UTF_8;
        assertEquals(charset.name(),label.encoding());
        assertEquals(TITLE,new String(data.bytes,(int)label.offset(),label.length(),charset));
        assertTrue(label.context().contains("@0x7f010001 → @0x7f010000"));
        assertEquals("@0x7f010001",get("android.label").value());
        assertEquals("3.1",get("android.versionName.resolved").value());
        assertEquals(NETWORK,get("android.networkSecurityConfig.resolved").value());
        assertEquals(NETWORK,get("android.networkSecurityXml").path());
        assertEquals("false",get("android.cleartextTrafficPermitted.resolved").value());
        assertTrue(facts.stream().anyMatch(f->f.key().equals("ARSC_STRING") && f.value().equals(URL)));
        assertFalse(facts.stream().anyMatch(f->f.value().contains("not-for-export")));
    }

    @Test void translatedVariantsNeverInventADefaultOrOverrideOne() {
        apk("base.apk",MANIFEST);
        apk("es.apk","<manifest package='test.synthetic' versionCode='42' split='config.es'/>");
        Table data=table(0);
        data.bytes[data.stringChunk+28]='e';
        data.bytes[data.stringChunk+29]='s';
        add("es.apk!/resources.arsc",data.bytes);
        resolve();
        assertTrue(facts.stream().anyMatch(f->f.value().equals(TITLE) && f.context().contains("lang-es@")));
        assertFalse(facts.stream().anyMatch(f->f.key().equals("android.label.resolved")));
        assertEquals("",display("XAPK"));
        assertTrue(facts.stream().anyMatch(f->f.key().equals("RESOURCE_UNRESOLVED") && f.context().equals("android.label")));
        add("base.apk!/resources.arsc",table(2).bytes);
        resolve();
        assertEquals("base.apk!/resources.arsc",get("android.label.resolved").path());
        assertEquals(TITLE,display("XAPK"));
    }

    @Test void displayRequiresAConfirmedLabelFromTheSelectedApk() {
        apk("@",MANIFEST);
        apk("nested.apk",MANIFEST.replace("@0x7f010001","Other"));
        resolve();
        assertEquals("",display("APK"));
        for(var entry:Map.of("package","test.synthetic","versionCode","42","label","A long name for a game").entrySet())
            facts.add(new Fact("METADATA","aapt2."+entry.getKey(),entry.getValue(),"@",-1,0,
                    "STRUCTURED","AAPT2_BADGING","CONFIRMED","aapt2","test"));
        assertEquals("A long name for a game",display("APK"));
        add("resources.arsc",table(0).bytes);
        resolve();
        assertEquals("",display("APK"));
    }

    @Test void untrustedNamesOrTwoBaseManifestsAreNeverTransferred() {
        apk("base.apk",MANIFEST.replace("@0x7f010001","Allowed"));
        apk("split.apk",MANIFEST.replace("@0x7f010001","Other"));
        assertEquals("",display("XAPK"));
        for(var unsafe:List.of("x".repeat(129),"bad\u202ename","@string/name","?attr/name","\uFFFD")) {
            files.clear();
            facts.clear();
            apk("@",MANIFEST.replace("@0x7f010001",unsafe));
            assertEquals("",display("APK"));
        }
    }

    @ParameterizedTest @ValueSource(strings={"42","43","duplicate","other-package","other-bundle"})
    void onlyOneCompatibleSplitCanSupplyAValue(String scenario) {
        apk("base.apk",MANIFEST);
        String version=scenario.equals("43")?"43":"42";
        String pkg=scenario.equals("other-package")?"other.app":"test.synthetic";
        String path=scenario.equals("other-bundle")?"other.xapk!/part.apk":"part.apk";
        String split="<manifest package='"+pkg+"' versionCode='"+version+"' split='feature'/>";
        apk(path,split);
        if(scenario.equals("duplicate")) apk("second.apk",split);
        add(path+"!/resources.arsc",table(0).bytes);
        resolve();
        if(scenario.equals("42")) {
            assertEquals("LIKELY",get("android.label.resolved").status());
            assertEquals("part.apk!/resources.arsc",get("android.label.resolved").path());
        } else assertFalse(facts.stream().anyMatch(f->f.key().endsWith(".resolved")));
    }

    @Test void cyclesAndUnrelatedNetworkXmlAreNotConfirmed() {
        Table data=table(2);
        ByteBuffer.wrap(data.bytes).order(LITTLE_ENDIAN).putInt(data.alias,0x7f010001);
        apk("@",MANIFEST);
        add("resources.arsc",data.bytes);
        add(NETWORK,"<resources/>".getBytes(UTF_8));
        add("res/xml/decoy.xml","<network-security-config/>".getBytes(UTF_8));
        resolve();
        assertEquals("android.label",get("RESOURCE_CYCLE").context());
        assertEquals("android.networkSecurityConfig",get("RESOURCE_UNRESOLVED").context());
        assertFalse(facts.stream().anyMatch(f->Set.of("android.label.resolved","android.networkSecurityXml").contains(f.key())));
    }

    @Test void collidingDefaultsAcrossPartsStayAmbiguous() {
        apk("base.apk",MANIFEST);
        apk("part.apk","<manifest package='test.synthetic' versionCode='42' split='feature'/>");
        add("part.apk!/resources.arsc",table(1).bytes);
        add("base.apk!/resources.arsc",table(2).bytes);
        resolve();
        assertTrue(facts.stream().anyMatch(f->f.key().equals("RESOURCE_AMBIGUOUS") && f.context().equals("android.label")));
        assertFalse(facts.stream().anyMatch(f->f.key().endsWith(".resolved")));
    }

    @Test void aCorruptIndexCannotPublishPartiallyValidatedValues() {
        Table data=table(0);
        ByteBuffer.wrap(data.bytes).order(LITTLE_ENDIAN).putInt(data.stringIndex+4,Integer.MAX_VALUE);
        assertEquals("PARTIAL",add("resources.arsc",data.bytes).support());
        assertEquals("WARNING",get("INVALID_STRUCTURE").kind());
        assertFalse(facts.stream().anyMatch(f->f.key().equals("android.resource")));
        Table valid=table(1);
        for(int n=8;n<valid.bytes.length;n+=17) {
            facts.clear();
            reader.inspect("@",Arrays.copyOf(valid.bytes,n),valid.bytes.length,List.of(),facts::add);
            assertEquals("WARNING",get("OUT_OF_WINDOW").kind());
        }
        int[] seen={0};
        reader.inspect("@",valid.bytes,valid.bytes.length,List.of(),f->{ seen[0]++; return false; });
        assertEquals(1,seen[0]);
        Thread.currentThread().interrupt();
        try { assertThrows(CancellationException.class,()->add("@",valid.bytes)); }
        finally { Thread.interrupted(); }
    }

    @Test void compiledManifestDoesNotReplaceTypedDataWithRawText() {
        byte[] binary=FixturesTestData.binaryManifest(true);
        add("one",binary);
        int attribute=(int)get("android.networkSecurityConfig").offset();
        ByteBuffer.wrap(binary).order(LITTLE_ENDIAN).putInt(attribute+8,6);
        facts.clear();
        add("two",binary);
        assertEquals("@0x7f10001",get("android.networkSecurityConfig").value());
        facts.clear();
        add("three","<manifest xmlns:fake='urn:fixture'><application fake:label='decoy'/></manifest>".getBytes(UTF_8));
        assertFalse(facts.stream().anyMatch(f->f.key().equals("android.label")));
    }

    @Test void aLateDexReferenceRemainsSeparateFromClassDefinitions() {
        ByteBuffer b=ByteBuffer.allocate(20000).order(LITTLE_ENDIAN);
        int count=450,strings=112,types=strings+(count+1)*4;
        b.put("dex\n039\0".getBytes(US_ASCII)).putInt(32,b.capacity()).putInt(36,112).putInt(40,0x12345678);
        b.putInt(56,count+1).putInt(60,strings).putInt(64,count).putInt(68,types);
        b.position(types+count*4);
        for(int i=0;i<=count;i++) {
            String s=i==count?URL:i==count-1?"Lio/grpc/Channel;":"Lfixture/C"+i+";";
            b.putInt(strings+4*i,b.position());
            if(i<count) b.putInt(types+4*i,i);
            b.put((byte)s.length()).put(s.getBytes(US_ASCII)).put((byte)0);
        }
        add("classes2.dex",b.array());
        assertEquals("io.grpc",get("dex.package").value());
        assertEquals("POSSIBLE",get("dex.package").status());
        assertFalse(facts.stream().anyMatch(f->f.kind().equals("CLASS")));
        Fact literal=facts.stream().filter(f->f.key().equals("DEX_STRING") && f.value().equals(URL)).findFirst().orElseThrow();
        assertEquals(URL,new String(b.array(),(int)literal.offset(),literal.length(),UTF_8));
    }
}
