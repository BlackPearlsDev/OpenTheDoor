package openthedoor.scan.formats;

import java.nio.*;
import java.util.*;

import static java.nio.charset.StandardCharsets.*;

/** Synthetic records for the precise structural windows read by this module. No executable payloads. */
final class FixturesTestData {
    private FixturesTestData() {}
    static ByteBuffer little(int length) {
        return ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
    }
    static byte[] elf() {
        var b=little(64);
        b.put("\177ELF\2\1\1".getBytes(US_ASCII));
        b.putShort(16,(short)3).putShort(18,(short)183).putInt(20,1).putShort(52,(short)64);
        return b.array();
    }
    static byte[] linkedElf(boolean wide,boolean bigEndian) {
        var b=little(384).order(bigEndian?ByteOrder.BIG_ENDIAN:ByteOrder.LITTLE_ENDIAN);
        b.position(0).put("\177ELF".getBytes(US_ASCII)).put((byte)(wide?2:1)).put((byte)(bigEndian?2:1)).put((byte)1);
        b.putShort(16,(short)3).putShort(18,(short)183).putInt(20,1);
        if(wide) {
            b.putLong(32,64).putShort(52,(short)64).putShort(54,(short)56).putShort(56,(short)2);
            b.putInt(64,1).putLong(80,0x1000).putLong(96,b.capacity());
            b.putInt(120,2).putLong(128,192).putLong(152,64);
            b.position(192).putLong(1).putLong(1).putLong(5).putLong(0x1120).putLong(10).putLong(48);
        } else {
            b.putInt(28,52).putShort(40,(short)52).putShort(42,(short)32).putShort(44,(short)2);
            b.putInt(52,1).putInt(60,0x1000).putInt(68,b.capacity());
            b.putInt(84,2).putInt(88,192).putInt(100,32);
            b.position(192).putInt(1).putInt(1).putInt(5).putInt(0x1120).putInt(10).putInt(48);
        }
        b.position(289).put("libsample.so\0".getBytes(US_ASCII));
        return b.array();
    }

    static byte[] javaClass() {
        var b=ByteBuffer.allocate(512);
        b.putInt(0xcafebabe).putInt(65).putShort((short)9);
        for(String s:List.of("demo/Test","java/lang/Object","open","()V","https://example.test/")) {
            b.put((byte)1).putShort((short)s.length()).put(s.getBytes(US_ASCII));
        }
        b.put((byte)7).putShort((short)1);
        b.put((byte)7).putShort((short)2);
        b.put((byte)8).putShort((short)5);
        b.putShort((short)0x421).putShort((short)6).putShort((short)7);
        b.putShort((short)0).putShort((short)0).putShort((short)1);
        b.putShort((short)0x401).putShort((short)3).putShort((short)4).putShort((short)0);
        b.putShort((short)0);
        return Arrays.copyOf(b.array(),b.position());
    }
    static byte[] cli() {
        ByteBuffer b=little(2048);
        b.putShort((short)0x5a4d).putInt(60,128);
        b.putInt(128,0x4550).putShort(132,(short)0x14c).putShort(134,(short)1);
        b.putShort(148,(short)224).putShort(150,(short)0x2002).putShort(152,(short)0x10b);
        b.putInt(244,16).putInt(360,0x2000).putInt(364,72);
        b.putInt(388,0x2000).putInt(392,1536).putInt(396,512);
        b.putInt(512,72).putInt(520,0x2080).putInt(524,1280).putInt(528,1);
        int root=640;
        b.position(root).put("BSJB".getBytes(US_ASCII)).putShort((short)1).putShort((short)1);
        b.putInt(root+12,12);
        b.position(root+16).put("v4.0.30319\0".getBytes(US_ASCII));
        b.putShort(root+30,(short)3);
        b.position(root+32);
        b.putInt(128).putInt(256).put("#~\0\0".getBytes(US_ASCII));
        b.putInt(384).putInt(256).put("#Strings\0\0\0\0".getBytes(US_ASCII));
        b.putInt(640).putInt(256).put("#US\0".getBytes(US_ASCII));
        int heap=root+384;
        b.position(heap+1);
        int name=put(b,heap,"Messenger"),ns=put(b,heap,"Example"),method=put(b,heap,"Send");
        int assembly=put(b,heap,"Assembly-CSharp"),dep=put(b,heap,"System.Net.Http"),unity=put(b,heap,"UnityEngine");
        int tables=root+128;
        b.putLong(tables+8,4L|64L|(1L<<32)|(1L<<35));
        b.position(tables+24).putInt(1).putInt(1).putInt(1).putInt(2);
        int t=tables+40;
        b.putShort(t+4,(short)name).putShort(t+6,(short)ns).putShort(t+10,(short)1).putShort(t+12,(short)1);
        t+=14;
        b.putShort(t+8,(short)method).putShort(t+12,(short)1);
        t+=14;
        b.putShort(t+4,(short)2).putShort(t+6,(short)5).putShort(t+18,(short)assembly);
        t+=22;
        b.putShort(t+14,(short)dep).putShort(t+34,(short)unity);
        byte[] literal="https://example.test/config".getBytes(UTF_16LE);
        b.position(root+641).put((byte)(literal.length+1)).put(literal).put((byte)0);
        return b.array();
    }

    private static int put(ByteBuffer buffer,int start,String text) {
        int position=buffer.position()-start;
        buffer.put(text.getBytes(UTF_8)).put((byte)0);
        return position;
    }

    static byte[] il2cpp(int version) {
        var b=little(768);
        b.putInt(0xfab11baf).putInt(version);
        byte[] literal="wss://example.test/play".getBytes(UTF_8);
        b.putInt(256).putInt(8).putInt(264).putInt(literal.length).putInt(320).putInt(128);
        b.putInt(48,448).putInt(52,version==31?36:32);
        b.putInt(160,512).putInt(164,88).putInt(168,600).putInt(172,40);
        b.position(256).putInt(literal.length).putInt(0).put(literal);
        b.position(321);
        int image=put(b,320,"Assembly-CSharp.dll"),ns=put(b,320,"Example");
        int name=put(b,320,"Chat"),method=put(b,320,"ReadMessage");
        b.putInt(448,method).putInt(452,0);
        b.putInt(512,name).putInt(516,ns);
        b.putInt(600,image).putInt(612,1);
        return b.array();
    }

    static byte[] dex() {
        var b=little(256);
        b.put("dex\n039\0".getBytes(US_ASCII));
        b.putInt(32,b.capacity()).putInt(36,112).putInt(40,0x12345678);
        b.putInt(56,3).putInt(60,112).putInt(64,1).putInt(68,124);
        b.putInt(88,1).putInt(92,128).putInt(96,1).putInt(100,136);
        b.putInt(132,1);
        b.position(168);
        int q=112;
        for(String s:List.of("Lokhttp3/Client;","send","https://example.test/é")) {
            b.putInt(q,b.position());
            b.put((byte)s.length()).put(s.getBytes(UTF_8)).put((byte)0);
            q+=4;
        }
        return b.array();
    }

    static byte[] binaryManifest(boolean utf8) {
        List<String> strings=List.of("manifest","package","test.synthetic","versionCode","application","label",
                "Synthétique","networkSecurityConfig");
        var data=little(1024);
        data.putShort((short)3).putShort((short)8).putInt(0);
        int start=data.position();
        int offset=28+4*strings.size();
        data.putShort((short)1).putShort((short)28).putInt(0).putInt(strings.size()).putInt(0)
                .putInt(utf8?256:0).putInt(offset).putInt(0);
        data.position(start+offset);
        int i=0;
        for(String s:strings) {
            data.putInt(start+28+4*i++,data.position()-start-offset);
            if(utf8) {
                byte[] bytes=s.getBytes(UTF_8);
                data.put((byte)s.length()).put((byte)bytes.length).put(bytes).put((byte)0);
            } else data.putShort((short)s.length()).put(s.getBytes(UTF_16LE)).putShort((short)0);
        }
        while((data.position()&3)!=0) data.put((byte)0);
        data.putInt(start+4,data.position()-start);
        element(data,0,true);
        attribute(data,1,3,2);
        attribute(data,3,16,42);
        element(data,4,true);
        attribute(data,5,3,6);
        attribute(data,7,1,0x7f10001);
        element(data,4,false);
        element(data,0,false);
        data.putInt(4,data.position());
        return Arrays.copyOf(data.array(),data.position());
    }
    private static void element(ByteBuffer b,int name,boolean start) {
        b.putShort((short)(start?0x102:0x103)).putShort((short)16).putInt(start?76:24).putInt(1).putInt(-1);
        b.putInt(-1).putInt(name);
        if(start) b.putShort((short)20).putShort((short)20).putShort((short)2).putShort((short)0).putInt(0);
    }
    private static void attribute(ByteBuffer b,int name,int kind,int value) {
        b.putInt(-1).putInt(name).putInt(-1).putShort((short)8).put((byte)0).put((byte)kind).putInt(value);
    }
}
