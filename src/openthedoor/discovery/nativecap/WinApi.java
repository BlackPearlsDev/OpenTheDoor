package openthedoor.discovery.nativecap;

import com.sun.jna.*;
import com.sun.jna.ptr.PointerByReference;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;

/** x64 Windows ABI only. No fallback to bare packet DLL names or PATH. */
final class WinApi {
    private WinApi(){}
    private static final int SEARCH_SYSTEM32=0x800,SEARCH_DLL_LOAD_DIR=0x100;
    private static final Map<String,?> SYSTEM=Map.of(Library.OPTION_OPEN_FLAGS,SEARCH_SYSTEM32);
    private static final Map<String,?> PRIVATE=Map.of(Library.OPTION_OPEN_FLAGS,SEARCH_SYSTEM32|SEARCH_DLL_LOAD_DIR);

    interface Kernel extends Library {
        int GetSystemDirectoryW(char[] directory,int count);
        int GetDriveTypeW(WString root);
        int CloseHandle(Pointer handle);
    }

    interface Services extends Library {
        Pointer OpenSCManagerW(Pointer computer,Pointer database,int rights);
        Pointer OpenServiceW(Pointer manager,WString name,int rights);
        int QueryServiceStatus(Pointer service,Pointer status);
        int CloseServiceHandle(Pointer handle);
        int RegGetValueW(Pointer hive,WString path,WString name,int flags,Pointer type,Pointer out,int[] length);
        int OpenProcessToken(Pointer process,int access,PointerByReference token);
        int GetTokenInformation(Pointer token,int kind,Pointer info,int length,int[] size);
    }

    interface IpHelper extends Library {
        int GetIfEntry2(Pointer row);
        int GetExtendedTcpTable(Pointer rows,int[] bytes,int sort,int family,int tableClass,int reserved);
        int GetExtendedUdpTable(Pointer rows,int[] bytes,int sort,int family,int tableClass,int reserved);
    }

    static boolean supported(){
        String arch=System.getProperty("os.arch","");
        return System.getProperty("os.name","").startsWith("Windows") &&
                ("amd64".equalsIgnoreCase(arch)||"x86_64".equalsIgnoreCase(arch));
    }

    private static final class System32 {
        // kernel32 is an OS KnownDLL already loaded in the process.
        static final Kernel KERNEL=Native.load("kernel32",Kernel.class,SYSTEM);
        static final Path PATH=directory();
        private static Path directory(){
            char[] chars=new char[512];
            int len=KERNEL.GetSystemDirectoryW(chars,chars.length);
            if(len<1 || len>=chars.length)throw new IllegalStateException();
            Path dir=Path.of(new String(chars,0,len));
            if(!dir.isAbsolute() || dir.toString().startsWith("\\\\"))throw new IllegalStateException();
            return dir;
        }
    }

    private static final class Tables {
        static final IpHelper API=Native.load(System32.PATH.resolve("iphlpapi.dll").toString(),IpHelper.class,SYSTEM);
    }
    static IpHelper tables(){return Tables.API;}

    private static final class Control {
        static final Services API=Native.load(System32.PATH.resolve("advapi32.dll").toString(),Services.class,SYSTEM);
    }
    static Services registry(){return Control.API;}
    static boolean fixed(Path root){return System32.KERNEL.GetDriveTypeW(new WString(root.toString()))==3;}
    static <T extends Library> T systemLibrary(String dll,Class<T> api){
        return Native.load(System32.PATH.resolve(dll).toString(),api,SYSTEM);
    }

    static <T extends Library> T npcap(Class<T> api)throws IOException {
        var dir=System32.PATH.resolve("Npcap");
        var file=dir.resolve("wpcap.dll");
        for(var path:new Path[]{dir,dir.resolve("Packet.dll"),file}){
            var info=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(info.isOther() || info.isSymbolicLink() || !(path.equals(dir)?info.isDirectory():info.isRegularFile())
                    || !path.equals(path.toRealPath()))throw new IOException("DLL");
        }
        return Native.load(file.toString(),api,PRIVATE);
    }

    // Only query access. Never start, install or reconfigure the service, or request elevation.
    static String driver(){
        var api=Control.API;
        Pointer manager=api.OpenSCManagerW(null,null,1);
        if(manager==null)return "PERMISSION";
        try{
            Pointer service=api.OpenServiceW(manager,new WString("npcap"),4);
            if(service==null)return Native.getLastError()==1060?"ABSENT":"PERMISSION";
            try(var status=new Memory(28)){
                if(api.QueryServiceStatus(service,status)==0)return "PERMISSION";
                if(status.getInt(4)!=4)return "DRIVER_STOPPED";
            }finally{api.CloseServiceHandle(service);}
        }finally{api.CloseServiceHandle(manager);}
        try(var value=new Memory(4)){
            int rc=api.RegGetValueW(Pointer.createConstant((long)0x80000002),
                    new WString("SYSTEM\\CurrentControlSet\\Services\\npcap\\Parameters"),
                    new WString("AdminOnly"),0x10,null,value,new int[]{4});
            if(rc!=0 || value.getInt(0)!=0){
                var token=new PointerByReference();
                if(api.OpenProcessToken(Pointer.createConstant(-1L),8,token)==0)return "PERMISSION";
                try{
                    if(api.GetTokenInformation(token.getValue(),20,value,4,new int[]{0})==0 || value.getInt(0)==0)
                        return "PERMISSION";
                }finally{System32.KERNEL.CloseHandle(token.getValue());}
            }
        }
        return "READY";
    }
}
