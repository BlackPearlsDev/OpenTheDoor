package openthedoor.scan.formats;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.*;

import java.util.*;

import static openthedoor.scan.formats.Input.check;

/** Header and directory readers for local, ordinary files. No native loader or script interpreter. */
public final class Formats implements MetadataExtractor, EngineDetector {
    @Override public Descriptor descriptor() {
        return new Descriptor("openthedoor.formats","2.0",List.of("APK","XAPK","APKS","APKM","AAB","OBB","ZIP",
                "JAR","CLASS","DEX","AXML","ARSC","ELF","SO","PE","EXE","DLL",".NET","IL2CPP","SWF","AIR",
                "JSON","XML","YAML","INI","PROPERTIES","TEXT","HTML","AIR_XML","UNITYFS","GODOT_PACK"),
                List.of("HEADER","MANIFEST","RESOURCES","ANDROID_REFERENCES","CLI_METADATA","SYMBOLS","ENGINE_EVIDENCE"),
                List.of("BOUNDED_PREFIX","NO_EXECUTION","NO_DECOMPILATION","IL2CPP_24_LAYOUTS_27_29_31_112_LAYOUT"),
                List.of("java.xml","Gson"));
    }

    @Override public Detection inspect(String path,byte[] prefix,long size,List<String> children,Sink sink) {
        Input in=new Input(path,prefix,size,sink);
        try {
            Input.cancel();
            if (in.magic(0,"PK\003\004") || in.magic(0,"PK\005\006")) return archive(in,children);
            if (size==prefix.length && size>=33 && in.i32(prefix.length-4)==0x01059983) return Android.obb(in);
            if (in.magic(0,"\177ELF")) return new Elf(in).read();
            if (in.magic(0,"MZ")) return Managed.pe(in);
            if (in.magic(0,"\257\033\261\372")) return Managed.il2cpp(in);
            if (in.magic(0,"dex\n")) return Android.dex(in);
            if (in.magic(0,"\003\000\010\000")) return Android.binaryXml(in);
            if (in.magic(0,"\002\000\014\000")) return new ResourceTable(in).read();
            if (in.magic(0,"\312\376\272\276")) return new ClassFile(in).read();
            if (in.magic(0,"FWS") || in.magic(0,"CWS") || in.magic(0,"ZWS")) return swf(in);
            if (in.magic(0,"UnityFS\000")) return unityBundle(in);
            if (in.magic(0,"GDPC") && prefix.length>=20) {
                in.mark("GODOT_PACK","RESOURCE");
                check(in.index(4)<=4 && in.index(8)>0 && in.index(8)<100);
                in.meta("godot.packVersion",in.index(4),4,4);
                in.meta("godot.build",in.index(8)+"."+in.index(12)+"."+in.index(16),8,12);
                return in.result("PARTIAL");
            }
            return TextFormats.inspect(in);
        } catch (Input.Bad ex) {
            return in.issue(ex.getMessage());
        } catch (Input.Stop stopped) {
            return in.result("PARTIAL");
        }
    }

    private static Detection archive(Input in,List<String> children) {
        var names=new HashSet<String>();
        int apk=0;
        boolean classes=false,swf=false;
        for (String child:children) {
            Input.cancel();
            String file=child.toLowerCase(Locale.ROOT);
            names.add(file);
            if (file.endsWith(".apk")) apk++;
            if (file.endsWith(".class")) classes=true;
            if (file.endsWith(".swf") || file.endsWith(".html")) swf=true;
        }
        String id;
        if (names.contains("bundleconfig.pb") && names.contains("base/manifest/androidmanifest.xml")) id="AAB";
        else if (names.contains("androidmanifest.xml")) id="APK";
        else if (apk>0 && names.contains("toc.pb")) id="APKS";
        else if (apk>0 && names.contains("manifest.json")) id="XAPK";
        else if (apk>0 && names.contains("info.json") && names.contains("base.apk")) id="APKM";
        else if (names.contains("meta-inf/air/application.xml") && swf) id="AIR";
        else if (names.contains("meta-inf/manifest.mf") && classes) id="JAR";
        else if (in.path.toLowerCase(Locale.ROOT).endsWith(".obb")) id="OBB";
        else id="ZIP";
        in.mark(id,"ARCHIVE");
        in.meta("archive.entries",children.size(),-1,0);
        if(apk>0) in.meta("android.apkEntries",apk,-1,0);
        if(id.equals("OBB")) in.warning("ZIP_OBB_HINT");
        return in.done();
    }

    private static Detection swf(Input in) {
        in.mark("SWF","RESOURCE");
        int version=in.u8(3);
        long length=in.u32(4);
        int compression=in.u8(0);
        check(version>0 && length>=12 && in.size>=10);
        if(compression=='F') check(in.size==length);
        if(compression=='C') check(version>=6 && (in.u8(8)&15)==8 && in.be16(8)%31==0);
        if(compression=='Z') check(version>=13 && in.size>=17 && in.u32(8)<=in.size-12);
        in.meta("swf.version",version,3,1);
        in.meta("swf.length",length,4,4);
        in.meta("swf.compression",compression=='C'?"ZLIB":compression=='Z'?"LZMA":"NONE",0,1);
        if (compression=='F') {
            int bits=in.u8(8)>>>3;
            int frame=8+(5+4*bits+7)/8;
            check(bits>0);
            in.meta("swf.frames",in.u16(frame+2),frame+2,2);
        }
        return in.result("PARTIAL");
    }

    private static Detection unityBundle(Input in) {
        in.mark("UNITYFS","RESOURCE");
        int version=Integer.reverseBytes(in.i32(8));
        check(version>=6 && version<=10);
        String player=in.cstring(12,in.b.length);
        int next=13+player.length();
        String revision=in.cstring(next,in.b.length);
        in.span((long)next+revision.length()+1,20);
        in.meta("unity.bundleVersion",version,8,4);
        in.meta("unity.bundleRevision",revision,next,revision.length());
        return in.result("PARTIAL");
    }

    /** Separate from engine detection, so an Android app name remains available without the engine heuristic. */
    public void resolve(List<Artifact> files,List<Fact> facts,Sink sink) {
        AndroidResources.resolve(files,facts,sink);
    }

    @Override public void engines(List<Artifact> files,List<Fact> facts,Sink sink) {
        Engines.detect(files,facts,sink);
    }
}
