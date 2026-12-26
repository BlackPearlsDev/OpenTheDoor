package openthedoor.scan.formats;

import openthedoor.scan.Analysis.Artifact;
import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Modules.Detection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import java.nio.*;
import java.util.*;

import static java.nio.charset.StandardCharsets.*;
import static openthedoor.scan.formats.FixturesTestData.*;
import static org.junit.jupiter.api.Assertions.*;

final class ManagedMetadataTest {
    private final Formats reader=new Formats();
    private final List<Fact> facts=new ArrayList<>();
    private final List<Artifact> files=new ArrayList<>();

    private Detection add(String path,byte[] data) {
        Detection d=reader.inspect(path,data,data.length,List.of(),facts::add);
        files.add(new Artifact(path,d.format(),d.category(),d.support(),d.cpu(),data.length,-1,"","","",false));
        return d;
    }
    private Fact get(String key) {
        return facts.stream().filter(f->f.key().equals(key)).findFirst()
                .orElseThrow(()->new AssertionError("Missing "+key+" in "+facts));
    }
    private void absent(String key) {
        assertFalse(facts.stream().anyMatch(f->f.key().equals(key)),()->key+" in "+facts);
    }

    /** Two linked assemblies, one type, one method, one parameter. No code bytes. */
    private static ByteBuffer metadata(int version,int width) {
        ByteBuffer b=little(1024);
        b.put(il2cpp(version));
        if(version==24) {
            b.putInt(8,264).putInt(16,272);
            System.arraycopy(b.array(),256,b.array(),264,32);
            b.putLong(256,0);
            b.putInt(164,92);
        }
        int method=version==31 ? 36 : 32;
        b.putInt(456,41).putInt(448+method-20,0).putShort(448+method-2,(short)1);
        b.putInt(88,488).putInt(92,12).putInt(496,5);
        int type=version==24 ? 92 : 88;
        b.putShort(512+type-24,(short)1);
        b.putInt(168,608).putInt(172,80);
        b.putInt(608,1).putInt(612,0).putInt(616,0).putInt(620,1);
        b.putInt(648,96).putInt(652,1).putInt(656,-1);
        b.putInt(176,688).putInt(180,width*2);
        b.putInt(700,1).putInt(704,64).putInt(688+width-24,3);
        b.putInt(688+width,1).putInt(704+width,80);
        int ref=version==24 ? 208 : 192;
        b.putInt(ref,832).putInt(ref+4,4).putInt(832,1);
        b.position(384).put("Assembly-CSharp\0System.Net.Http\0System.Net.Http.dll\0".getBytes(UTF_8));
        return b;
    }

    @ParameterizedTest
    @CsvSource({"24,68,24.2-24.3","24,64,24.4-24.5","27,64,27","29,64,29","31,64,31"})
    void layoutAssemblyReferenceAndRawTypeIndices(int version,int width,String layout) {
        byte[] data=metadata(version,width).array();
        Detection d=add("global-metadata.dat",data);
        assertEquals("STRUCTURE",d.support(),facts::toString);
        assertEquals(layout,get("il2cpp.layout").value());
        assertEquals("Assembly-CSharp",get("il2cpp.assembly").value());
        assertEquals("3.0.0.0",get("il2cpp.assemblyVersion").value());
        Fact ref=get("il2cpp.assemblyRef");
        assertEquals("System.Net.Http",ref.value());
        assertEquals("CONFIRMED",ref.status());
        assertEquals(832,ref.offset());
        assertEquals(4,ref.length());
        assertEquals("Example.Chat::ReadMessage(T[5]) -> T[41]",get("il2cpp.signature").value());
        assertEquals(version==31 ? 36 : 32,get("il2cpp.signature").length());
        Fact literal=get("IL2CPP_LITERAL");
        assertEquals("wss://example.test/play",new String(data,(int)literal.offset(),literal.length(),UTF_8));
        absent("ENDPOINT");
    }

    @ParameterizedTest
    @CsvSource({"180,132","164,88","52,36","92,16"})
    void compatibleVersionWithIncompatibleRowWidths(int offset,int value) {
        assertEquals("PARTIAL",add("mislabelled.dat",metadata(24,64).putInt(offset,value).array()).support());
        assertEquals("WARNING",get("IL2CPP_LAYOUT").kind());
        absent("il2cpp.image");
        absent("il2cpp.type");
        absent("il2cpp.signature");
    }

    @ParameterizedTest
    @CsvSource({"112,608","612,1","620,2","452,1","460,1","548,1","832,2","700,2"})
    void overlappingSectionsAndInvalidOwnershipNeverConfirmUnity(int offset,int value) {
        ByteBuffer b=metadata(29,64);
        if(offset==112) b.putInt(116,4);
        assertEquals("PARTIAL",add("bad.dat",b.putInt(offset,value).array()).support());
        assertEquals("WARNING",get("INVALID_STRUCTURE").kind());
        reader.engines(files,List.copyOf(facts),facts::add);
        absent("Unity IL2CPP");
        absent("il2cpp.method");
    }

    @Test void unexpectedVersionRetainsOnlyRecognition() {
        assertEquals("RECOGNIZED",add("unknown.dat",metadata(29,64).putInt(4,38).array()).support());
        assertEquals("38",get("il2cpp.version").value());
        get("UNSUPPORTED_IL2CPP_VERSION");
        absent("il2cpp.image");
        absent("IL2CPP_LITERAL");
    }

    @Test void suffixOrPrefixDoesNotEstablishARuntime() {
        byte[] exe=ByteBuffer.wrap(cli()).order(ByteOrder.LITTLE_ENDIAN).putInt(360,0).putShort(150,(short)2).array();
        add("GameAssembly.dll",exe);
        add("libmonopoly.so",elf());
        add("Assembly-CSharp.dll",cli());
        reader.engines(files,List.copyOf(facts),facts::add);
        absent("Unity IL2CPP");
        assertEquals("POSSIBLE",get("Unity Mono").status());
    }

    @Test void bothArchitecturesRetainTheirOwnNativeEvidence() {
        add("global-metadata.dat",metadata(31,64).array());
        add("lib/arm64-v8a/libil2cpp.so",elf());
        add("lib/x86_64/libil2cpp.so",ByteBuffer.wrap(elf()).order(ByteOrder.LITTLE_ENDIAN).putShort(18,(short)62).array());
        reader.engines(files,List.copyOf(facts),facts::add);
        List<Fact> links=facts.stream().filter(f->f.key().equals("Unity IL2CPP")).toList();
        assertEquals(3,links.size());
        assertTrue(links.stream().allMatch(f->f.status().equals("LIKELY")));
        assertEquals(List.of(16L,16L,608L),links.stream().map(Fact::offset).toList());
        assertTrue(links.get(0).value().endsWith("ARM64"));
        assertTrue(links.get(1).value().endsWith("x86-64"));
    }

    private static ByteBuffer managed() {
        ByteBuffer b=ByteBuffer.wrap(cli()).order(ByteOrder.LITTLE_ENDIAN);
        int root=640, t=root+128, blob=root+896;
        b.putShort(root+30,(short)4);
        b.position(root+76).putInt(896).putInt(256).put("#Blob\0\0\0".getBytes(US_ASCII));
        b.position(root+384+100).put("ObsoleteAttribute\0System\0.ctor\0".getBytes(UTF_8));
        b.putLong(t+8, b.getLong(t+8)|2L|(1L<<10)|(1L<<12));
        System.arraycopy(b.array(),t+68,b.array(),t+98,62);
        System.arraycopy(b.array(),t+40,b.array(),t+58,28);
        b.position(t+24);
        for(int i=0;i<6;i++) b.putInt(1);
        b.putInt(2);
        // TypeRef to System.ObsoleteAttribute, a constructor MemberRef and
        // a CustomAttribute on the method. All offsets are file relative.
        b.putShort((short)6).putShort((short)100).putShort((short)118);
        b.putShort(t+82,(short)1);
        b.position(t+86).putShort((short)9).putShort((short)125).putShort((short)11);
        b.putShort((short)32).putShort((short)11).putShort((short)6);
        b.position(blob+1).put(new byte[]{4,0,1,14,8,4,1,0,0,0,3,32,0,1});
        return b;
    }

    @Test void cliNamesAndBlobPayloadOffsets() {
        byte[] data=managed().array();
        assertEquals("STRUCTURE",add("test.dll",data).support(),facts::toString);
        assertEquals("System.ObsoleteAttribute",get("cli.typeReference").value());
        assertEquals("System.ObsoleteAttribute::.ctor",get("cli.memberRef").value());
        assertEquals("Example.Messenger::Send [System.ObsoleteAttribute]",get("cli.attribute").value());
        Fact method=get("cli.signature");
        assertEquals("Example.Messenger::Send(int32) -> string",method.value());
        assertArrayEquals(new byte[]{0,1,14,8},Arrays.copyOfRange(data,(int)method.offset(),(int)method.offset()+method.length()));
        assertEquals(768+92,get("cli.attribute").offset());
        assertEquals(768+28,get("cli.types").offset());
        assertEquals(768+32,get("cli.methods").offset());
        absent("ENDPOINT");
    }

    @ParameterizedTest
    @CsvSource({"1537,127","1537,224","1539,99","1541,0"})
    void invalidSignaturesDoNotHideValidRows(int offset,int value) {
        assertEquals("PARTIAL",add("test.dll",managed().put(offset,(byte)value).array()).support());
        get("CLI_SIGNATURE");
        absent("cli.signature");
        get("cli.method");
        get("cli.attribute");
        get("CLI_LITERAL");
    }

    @ParameterizedTest
    @CsvSource({"860,0","862,8","864,257","1543,0"})
    void attributeRequiresTargetConstructorAndValidBlob(int offset,int value) {
        assertEquals("PARTIAL",add("test.dll",managed().putShort(offset,(short)value).array()).support());
        get("CLI_ATTRIBUTE");
        absent("cli.attribute");
        get("cli.signature");
    }

    @Test void overlappingStreamsAreRejectedBeforeNamesAreRead() {
        assertEquals("PARTIAL",add("test.dll",managed().putInt(716,384).array()).support());
        get("CLI_STREAM_LAYOUT");
        absent("cli.type");
        absent("CLI_LITERAL");
    }

    @Test void compressedLengthCannotConsumeNextHeap() {
        ByteBuffer data=managed().putInt(708,2).put(1281,(byte)128);
        assertEquals("PARTIAL",add("test.dll",data.array()).support());
        get("INVALID_STRUCTURE");
        absent("CLI_LITERAL");
    }

    @Test void malformedUtf16IsOmittedWithoutInventingReplacementCharacters() {
        assertEquals("PARTIAL",add("test.dll",managed().putShort(1282,(short)0xd800).array()).support());
        get("FIELD_OMITTED");
        absent("CLI_LITERAL");
        get("cli.signature");
    }

    /** Packed v112 profile with two-byte indices except for the event table. */
    private static ByteBuffer packed() {
        ByteBuffer b=little(65536);
        b.putInt(0xfab11baf).putInt(112);
        int[] offsets=new int[45], sizes=new int[45], counts=new int[45];
        byte[] url="wss://late.example.org/session".getBytes(UTF_8);
        counts[0]=131; sizes[0]=4*counts[0];
        counts[1]=130; sizes[1]=url.length;
        counts[2]=4; sizes[2]=80;
        counts[5]=1; sizes[5]=5;
        for(int[] pair:new int[][]{{4,12},{6,20},{11,4},{12,6},{15,9},{16,4},{19,6},{20,57}}) {
            counts[pair[0]]=256;
            sizes[pair[0]]=256*pair[1];
        }
        counts[23]=counts[24]=1;
        sizes[23]=66; sizes[24]=68;
        int offset=548;
        for(int i=0;i<45;i++) {
            offsets[i]=offset;
            b.putInt(offset).putInt(sizes[i]).putInt(counts[i]);
            offset+=(sizes[i]+3)&~3;
        }
        b.putInt(offsets[0]+130*4,url.length).position(offsets[1]).put(url);
        b.position(offsets[2]).put("\0Example\0Chat\0Open\0Assembly-CSharp\0Assembly-CSharp.dll\0".getBytes(UTF_8));
        b.position(offsets[5]).putShort((short)73).put((byte)1).putShort((short)94);
        for(int i=0;i<256;i++) {
            int m=offsets[6]+20*i, t=offsets[20]+57*i;
            b.putInt(m,14).putShort(m+4,(short)i);
            b.putInt(t,9).putInt(t+4,1).putShort(t+22,(short)i).putShort(t+37,(short)1);
        }
        b.putInt(offsets[23],35).putInt(offsets[23]+10,256).putInt(offsets[24]+20,19);
        return b;
    }

    @Test void v112DecodesTheLateUriAndTheSeparateSignatureBlob() {
        ByteBuffer b=packed();
        assertEquals("PARTIAL",add("global-metadata.dat",b.array()).support());
        assertEquals("112/57/20/66/68",get("il2cpp.layout").value());
        assertEquals("Assembly-CSharp",get("il2cpp.assembly").value());
        assertEquals("Assembly-CSharp.dll",get("il2cpp.image").value());
        assertEquals("Example.Chat::Open",get("il2cpp.method").value());
        assertEquals("Example.Chat::Open(T[94]) -> T[73]",get("il2cpp.signature").value());
        assertEquals(b.getInt(68),get("il2cpp.signature").offset());
        assertEquals(5,get("il2cpp.signature").length());
        assertEquals("wss://late.example.org/session",get("IL2CPP_LITERAL").value());
        assertEquals(b.getInt(20),get("IL2CPP_LITERAL").offset());
        get("ROW_LIMIT");
        absent("INVALID_STRUCTURE");
    }

    @ParameterizedTest
    @CsvSource({"3,256","4,255","6,257","11,25600","19,0","20,65200","23,2","24,2"})
    void v112RejectsUnverifiedIndexWidthsAndCounts(int section,int count) {
        assertEquals("PARTIAL",add("global-metadata.dat",packed().putInt(16+12*section,count).array()).support());
        get("IL2CPP_LAYOUT");
        absent("il2cpp.method");
        absent("IL2CPP_LITERAL");
    }

    @Test void v112ChecksSentinelAndOwnerBeforeAcceptingDeclarations() {
        ByteBuffer b=packed();
        b.putInt(b.getInt(8)+130*4,999);
        assertEquals("PARTIAL",add("bad-sentinel.dat",b.array()).support());
        get("INVALID_STRUCTURE");
        absent("IL2CPP_LITERAL");
        facts.clear();
        b=packed();
        b.putShort(b.getInt(80)+4,(short)1);
        assertEquals("PARTIAL",add("bad-owner.dat",b.array()).support());
        get("INVALID_STRUCTURE");
        absent("il2cpp.method");
    }
}
