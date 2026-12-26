package openthedoor.discovery.nativecap;

import com.sun.jna.Memory;
import java.net.*;
import java.util.*;
import static openthedoor.discovery.nativecap.Npcap.Device;

/** Join native devices by GUID only. Similar names are never evidence of a match. */
final class Interfaces {
    record Local(String guid, String name,String description,String type,List<String> addresses,
                 boolean loopback,boolean virtual,String state){}
    private final Map<String,Local> locals=new LinkedHashMap<>();
    private final List<Device> devices=new ArrayList<>();

    Interfaces()throws SocketException {
        var all=NetworkInterface.getNetworkInterfaces();
        if(all==null)return;
        for(var adapter:Collections.list(all)){
            if(locals.size()>=4096)break;
            try{
                var a=inspect(adapter);
                locals.put(a.loopback()?"LOOPBACK":a.guid(),a);
            }catch(SocketException ignored){ /* Removed between system snapshots. */ }
        }
    }

    private static Local inspect(NetworkInterface adapter)throws SocketException {
        String name=clean(adapter.getName()),desc=clean(adapter.getDisplayName());
        var addresses=adapter.inetAddresses().map(InetAddress::getHostAddress).limit(128).toList();
        boolean loop=adapter.isLoopback(),virtual=adapter.isVirtual();
        String id="jdk:"+adapter.getIndex(),type=loop?"LOOPBACK":virtual?"VIRTUAL":"OTHER";
        String state=adapter.isUp()?"UP":"DOWN";
        if(WinApi.supported() && adapter.getIndex()>0){
            // Windows SDK MIB_IF_ROW2, x64, Windows 10. Separate prefix fields, no MAC collection.
            try(var row=new Memory(2048)){
                row.clear();
                row.setInt(8,adapter.getIndex());
                if(WinApi.tables().GetIfEntry2(row)==0 && row.getInt(8)==adapter.getIndex()){
                    id=String.format(Locale.ROOT,"{%08X-%04X-%04X-%s-%s}",row.getInt(12),
                            row.getShort(16)&0xffff,row.getShort(18)&0xffff,
                            HexFormat.of().withUpperCase().formatHex(row.getByteArray(20,2)),
                            HexFormat.of().withUpperCase().formatHex(row.getByteArray(22,6)));
                    String alias=clean(row.getWideString(28));
                    if(!alias.isBlank())name=alias;
                    int kind=row.getInt(1128);
                    virtual|=(row.getByte(1152)&1)==0 && !loop;
                    type=switch(kind){
                        case 6 -> "ETHERNET";
                        case 71 -> "WIFI";
                        case 131 -> "TUNNEL";
                        case 23 -> "PPP";
                        case 24 -> "LOOPBACK";
                        case 53 -> "VIRTUAL";
                        default -> virtual?"VIRTUAL":"OTHER";
                    };
                    state=switch(row.getInt(1156)){case 1->"UP";case 2,6,7->"DOWN";default->"UNKNOWN";};
                }
            }catch(LinkageError|RuntimeException ignored){ /* Preserve the Java inventory. */ }
        }
        return new Local(id,name,desc,type,addresses,loop,virtual,state);
    }

    static String clean(String s){
        if(s==null)return "";
        return s.substring(0,Math.min(s.length(),256)).replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").strip();
    }

    void add(String id,String description,int flags){
        boolean loop=(flags&1)!=0 || id.equalsIgnoreCase("\\Device\\NPF_Loopback");
        String key=loop?"LOOPBACK":id.substring(id.lastIndexOf('_')+1).toUpperCase(Locale.ROOT);
        Local a=locals.remove(key);
        String state=(flags&0x30)==0x20?"DOWN":(flags&2)!=0?"UP":"UNKNOWN";
        String type=loop?"LOOPBACK":a!=null?a.type():(flags&8)!=0?"WIRELESS":"OTHER";
        String desc=clean(description);
        String name=a!=null?a.name():!desc.isEmpty()?desc:id;
        devices.add(new Device(id,name,a!=null?a.description():desc,type,a!=null?a.addresses():List.of(),
                loop,a!=null && a.virtual(),a!=null?a.state():state,true));
    }

    List<Device> snapshot(){
        var result=new ArrayList<>(devices);
        for(var a:locals.values())result.add(new Device("local:"+a.guid(),a.name(),a.description(),a.type(),a.addresses(),
                a.loopback(),a.virtual(),a.state(),false));
        result.sort(Comparator.comparing(Device::available).reversed().thenComparing(a->!a.loopback())
                .thenComparing(Device::name,String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }
}
