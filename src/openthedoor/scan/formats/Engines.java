package openthedoor.scan.formats;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.Sink;

import java.util.*;

/** Group only siblings and compatible Android splits. A player, a library and an asset may coexist. */
final class Engines {
    private Engines() {}

    private record Group(String parent,String id) {}
    private static final Set<String> ANDROID_ABIS=Set.of("arm64-v8a","armeabi-v7a","armeabi","x86","x86_64","mips","mips64","riscv64");

    private static String owner(String path) {
        int sep=path.lastIndexOf("!/");
        return sep<0 ? "@" : path.substring(0,sep);
    }
    private static String local(String path) {
        int sep=path.lastIndexOf("!/");
        return sep<0 ? path : path.substring(sep+2);
    }
    private static String name(String path) {
        return path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
    }

    static void detect(List<Artifact> files,List<Fact> facts,Sink sink) {
        Map<String,Map<String,String>> fields=new HashMap<>();
        Set<String> invalid=new HashSet<>();
        for(Fact f:facts) {
            Input.cancel();
            if("WARNING".equals(f.kind()) && Set.of("INVALID_STRUCTURE","OUT_OF_FILE","UNSUPPORTED_XML",
                    "PE_RVA","CLI_STREAM_LAYOUT","CLI_TABLE","UNSUPPORTED_CLASS_VERSION").contains(f.key())) invalid.add(f.path());
            if(f.kind().equals("METADATA") || f.kind().equals("ASSEMBLY") || f.kind().equals("LIBRARY"))
                fields.computeIfAbsent(f.path(),k->new HashMap<>()).put(f.key()+"="+f.value(),f.value());
        }
        Map<String,Group> owners=new HashMap<>();
        Map<Group,List<String>> splits=new LinkedHashMap<>();
        for(Artifact file:files) {
            Input.cancel();
            if(!file.format().equals("APK") || file.path().equals("@")) continue;
            String id=file.path();
            String manifest=(id.equals("@")?"":id+"!/")+"AndroidManifest.xml";
            if(invalid.contains(manifest)) continue;
            Map<String,String> attrs=fields.getOrDefault(manifest,Map.of());
            String pkg=unique(attrs,"android.package"),version=unique(attrs,"android.versionCode");
            if(pkg==null || !pkg.matches("[a-zA-Z0-9_.]{1,255}") || version==null || !version.matches("[0-9]{1,10}")) continue;
            String major=unique(attrs,"android.versionCodeMajor");
            if(major!=null && !major.matches("[0-9]{1,10}")) continue;
            Group group=new Group(owner(id),pkg+"@"+(major==null?"":major+".")+version);
            splits.computeIfAbsent(group,k->new ArrayList<>()).add(id);
        }
        for(var entry:splits.entrySet()) {
            if(entry.getValue().size()<2) continue;
            int bases=0;
            Set<String> parts=new HashSet<>();
            boolean distinct=true;
            for(String apk:entry.getValue()) {
                String split=unique(fields.getOrDefault(apk+"!/AndroidManifest.xml",Map.of()),"android.split");
                if(split==null) bases++;
                else if(!parts.add(split)) distinct=false;
            }
            if(bases>1 || !distinct) continue;
            for(String apk:entry.getValue()) {
                owners.put(apk,entry.getKey());
                if(!sink.add(new Fact("METADATA","android.splitGroup",entry.getKey().id(),apk,-1,0,
                        "STRUCTURED","android.package + android.versionCode","LIKELY"))) return;
            }
        }
        Map<Group,List<Artifact>> groups=new LinkedHashMap<>();
        for(Artifact file:files) {
            Input.cancel();
            if(invalid.contains(file.path())) continue;
            String parent=file.category().equals("ARCHIVE")?file.path():owner(file.path());
            Group group=owners.getOrDefault(parent,new Group(parent,""));
            groups.computeIfAbsent(group,k->new ArrayList<>()).add(file);
        }
        boolean found=false;
        for(var items:groups.values()) {
            Evidence evidence=new Evidence();
            for(Artifact file:items) evidence.add(file,fields.getOrDefault(file.path(),Map.of()));
            if(!evidence.emit(sink)) return;
            found|=evidence.reported;
        }
        if(!found) sink.add(new Fact("ENGINE","Unknown","UNKNOWN","@",-1,0,"STRUCTURED","UNKNOWN","UNKNOWN"));
    }

    private static String unique(Map<String,String> fields,String field) {
        String result=null;
        for(var entry:fields.entrySet()) if(entry.getKey().startsWith(field+"=")) {
            if(result!=null) return null;
            result=entry.getValue();
        }
        return result;
    }

    private static final class Evidence {
        private final Map<String,Artifact> byMarker=new LinkedHashMap<>();
        private final List<Artifact> nativeFiles=new ArrayList<>();
        private final Set<String> nativeCpus=new LinkedHashSet<>(),aotCpus=new LinkedHashSet<>();
        private boolean reported;

        private void record(String marker,Artifact file) { byMarker.putIfAbsent(marker,file); }
        private boolean has(String marker) { return byMarker.containsKey(marker); }

        void add(Artifact file,Map<String,String> fields) {
            Input.cancel();
            String path=local(file.path()).toLowerCase(Locale.ROOT),name=name(path),format=file.format();
            if(format.equals("APK") || format.equals("AAB")) record("APK",file);
            if(format.equals("AIR")) record("AIR",file);
            if(path.endsWith("resources/app.asar") && file.size()>16) record("ASAR",file);
            if(name.equals("resources.pak")) record("PAK",file);
            if(file.support().equals("UNSUPPORTED") || file.support().equals("RECOGNIZED")) return;
            switch(format) {
                case "SO","DLL","EXE","ELF" -> {
                    if(format.equals("SO") && name.endsWith(".so") && (path.startsWith("lib/") || path.contains("/lib/"))) {
                        nativeFiles.add(file);
                        record("NATIVE",file);
                        if(!file.cpu().equals("UNKNOWN")) nativeCpus.add(file.cpu());
                    }
                    if(format.equals("EXE") || format.equals("ELF")) record("EXECUTABLE",file);
                    if(name.equals("libil2cpp.so") || name.equals("gameassembly.dll")) {
                        record("AOT",file);
                        if(!file.cpu().equals("UNKNOWN")) aotCpus.add(file.cpu());
                    }
                    if(name.equals("libunity.so") || name.equals("unityplayer.dll")) record("PLAYER",file);
                    if(name.startsWith("libmono") || name.startsWith("mono-")) record("MONO",file);
                    if(name.equals("libue4.so") || name.equals("libunreal.so")) record("UNREAL",file);
                    if(name.equals("libgodot_android.so") || name.equals("libgodot.so")) record("GODOT",file);
                    if(name.startsWith("libcocos2d") || name.equals("libcocos.so")) record("COCOS",file);
                }
                case ".NET" -> {
                    record("CLI",file);
                    if(name.equals("assembly-csharp.dll") && path.contains("managed/")
                            || fields.containsKey("cli.assembly=Assembly-CSharp")
                            || fields.containsKey("cli.assemblyRef=UnityEngine")
                            || fields.containsKey("cli.assemblyRef=UnityEngine.CoreModule")) record("MANAGED",file);
                }
                case "IL2CPP" -> {
                    if(fields.keySet().stream().anyMatch(k->k.startsWith("il2cpp.image="))) record("IL2CPP",file);
                }
                case "DEX" -> {
                    record("DEX",file);
                    if(fields.containsKey("dex.package=org.cocos2dx")) record("COCOS_SDK",file);
                    if(fields.containsKey("dex.package=org.godotengine")) record("GODOT_SDK",file);
                }
                case "CLASS","SWF","AIR_XML","HTML","GODOT_PACK","UNITYFS" -> record(format,file);
                default -> { }
            }
        }

        boolean emit(Sink sink) {
            if(has("AOT") && has("IL2CPP")) {
                if(!engine(sink,"Unity IL2CPP","AOT","PRIMARY?","AOT","LIKELY","AOT + IL2CPP")
                        || !engine(sink,"Unity IL2CPP","IL2CPP","PRIMARY?","AOT","LIKELY","IL2CPP + AOT")) return false;
            } else if(!engine(sink,"Unity IL2CPP",has("AOT")?"AOT":"IL2CPP","PRIMARY?","AOT","POSSIBLE","IL2CPP")) return false;

            if(!engine(sink,"Unity Mono","MANAGED","PRIMARY?","CIL",has("MONO")?"LIKELY":"POSSIBLE",
                    has("MONO")?"CLI + Mono":"CLI + Unity")) return false;
            if(has("MANAGED") && !engine(sink,"Unity Mono","MONO","RUNTIME","CIL","LIKELY","Mono + CLI")) return false;
            if(!engine(sink,"Unity","PLAYER","RUNTIME","NATIVE","POSSIBLE","UnityPlayer")) return false;
            if(!engine(sink,"Unity","UNITYFS","ASSET","UNKNOWN","POSSIBLE","UnityFS")) return false;
            if(!engine(sink,".NET","CLI","RUNTIME","CIL","LIKELY","PE + CLI + BSJB")) return false;
            if(!engine(sink,"Java","CLASS","RUNTIME","JVM","LIKELY","CLASS")) return false;
            if(!engine(sink,"Android","DEX","RUNTIME","DEX","LIKELY","DEX")) return false;
            if(has("APK")) {
                if(!engine(sink,"Android native","NATIVE","COMPONENT","NATIVE","LIKELY","APK + ELF")) return false;
                for(Artifact file:nativeFiles) {
                    Input.cancel();
                    String[] parts=local(file.path()).split("/");
                    String library=parts[parts.length-1];
                    if(parts.length>=3 && parts[parts.length-3].equals("lib") && ANDROID_ABIS.contains(parts[parts.length-2])
                            && !sink.add(new Fact("METADATA","android.abi",parts[parts.length-2],file.path(),-1,0,
                            "STRUCTURED","lib/*/*.so","CONFIRMED"))) return false;
                    if(library.matches("[a-zA-Z0-9_.+-]{1,256}") && !sink.add(new Fact("LIBRARY","android.nativeLibrary",library,file.path(),16,4,
                            "STRUCTURED","ELF · "+file.cpu(),"CONFIRMED"))) return false;
                }
            }
            if(!engine(sink,"Flash","SWF","COMPONENT","SWF","LIKELY","SWF")) return false;
            if(!engine(sink,"Adobe AIR",has("AIR_XML")?"AIR_XML":"AIR","RUNTIME","UNKNOWN",
                    has("AIR_XML") && (has("AIR") || has("SWF"))?"LIKELY":"POSSIBLE","AIR")) return false;
            if(!engine(sink,"Unreal Engine","UNREAL","PRIMARY?","NATIVE","POSSIBLE","ELF")) return false;
            if(!engine(sink,"Godot",has("GODOT")?"GODOT":"GODOT_PACK","PRIMARY?","UNKNOWN",
                    has("GODOT") && (has("GODOT_PACK") || has("GODOT_SDK"))?"LIKELY":"POSSIBLE",
                    has("GODOT")?"ELF":"GDPC")) return false;
            if(!engine(sink,"Cocos2d","COCOS","PRIMARY?","NATIVE",has("COCOS_SDK")?"LIKELY":"POSSIBLE","ELF")) return false;
            if(!engine(sink,"HTML5","HTML","COMPONENT","UNKNOWN","POSSIBLE","HTML")) return false;
            return !has("EXECUTABLE") || !has("PAK") || engine(sink,"Electron","ASAR","RUNTIME","UNKNOWN",
                    "POSSIBLE","app.asar + resources.pak + PE/ELF");
        }

        private boolean engine(Sink sink,String name,String marker,String role,String compilation,String confidence,String reason) {
            Artifact file=byMarker.get(marker);
            if(file==null) return true;
            String cpu=file.cpu();
            if((marker.equals("IL2CPP") || marker.equals("AOT")) && !aotCpus.isEmpty()) cpu=String.join("/",aotCpus);
            if(marker.equals("NATIVE") && !nativeCpus.isEmpty()) cpu=String.join("/",nativeCpus);
            reported=true;
            return sink.add(new Fact("ENGINE",name,role+" · "+compilation+" · "+cpu,file.path(),-1,0,
                    "STRUCTURED",reason,confidence));
        }
    }
}
