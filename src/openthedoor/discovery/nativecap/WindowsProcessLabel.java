package openthedoor.discovery.nativecap;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

/** Optional display metadata for a live socket owner. Never execute or load the process image. */
final class WindowsProcessLabel {
    private WindowsProcessLabel(){}
    private static final int MAX_VERSION=256*1024;
    private static final int DIRECTORY=0x10;
    // Reparse points, offline files and recall-on-open/data-access placeholders.
    private static final int UNSUITABLE=0x400 | 0x1000 | 0x40000 | 0x400000;

    interface Kernel extends Library {
        int QueryDosDeviceW(WString name,char[] target,int length);
        int GetFileAttributesW(WString file);
    }

    interface Version extends Library {
        int GetFileVersionInfoSizeExW(int flags,WString path,int[] unused);
        int GetFileVersionInfoExW(int flags,WString path,int unused,int length,Pointer data);
        int VerQueryValueW(Pointer data,WString key,PointerByReference value,int[] length);
    }

    private static final class SystemLibraries {
        static final Kernel KERNEL=WinApi.systemLibrary("kernel32.dll",Kernel.class);
        static final Version VERSION=WinApi.systemLibrary("version.dll",Version.class);
    }

    static boolean local(Path file){
        if(!WinApi.supported() || !file.isAbsolute() || file.getNameCount()>32 ||
                file.toString().length()>=260 || !file.equals(file.normalize()) ||
                !file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe"))return false;
        var root=file.getRoot();
        if(!root.toString().matches("[A-Za-z]:\\\\"))return false;
        var kernel=SystemLibraries.KERNEL;
        var target=new char[512];
        if(kernel.QueryDosDeviceW(new WString(root.toString().substring(0,2)),target,target.length)==0 ||
                !Native.toString(target).matches("\\\\Device\\\\HarddiskVolume[0-9]+") ||
                !WinApi.fixed(root))return false;
        // Check every component before proceeding to the next. Do not follow junctions.
        Path at=root;
        for(var part:file){
            if(part.toString().endsWith(".") || part.toString().endsWith(" "))return false;
            at=at.resolve(part);
            int attrs=kernel.GetFileAttributesW(new WString(at.toString()));
            if(attrs==-1 || (attrs&UNSUITABLE)!=0 || ((attrs&DIRECTORY)==0)!=at.equals(file))return false;
        }
        return true;
    }

    static String read(Path file,String fallback){
        try{
            if(!local(file))return fallback;
            var api=SystemLibraries.VERSION;
            var path=new WString(file.toString());
            // Same flags for size and read. No request for localized resources.
            int size=api.GetFileVersionInfoSizeExW(0,path,new int[1]);
            if(size<1 || size>MAX_VERSION)return fallback;
            try(var data=new Memory(size)){
                if(api.GetFileVersionInfoExW(0,path,0,size,data)!=0)
                    return description(api,data,fallback);
            }
        }catch(RuntimeException | LinkageError ignored){ /* File metadata is optional. */ }
        return fallback;
    }

    /** Read only bounded ranges inside our version-info buffer, never a free-standing pointer. */
    private static byte[] query(Version api,Memory data,String key,boolean string){
        var ptr=new PointerByReference();
        int[] length={0};
        if(api.VerQueryValueW(data,new WString(key),ptr,length)==0 || ptr.getValue()==null ||
                length[0]<1 || length[0]>256)return new byte[0];
        int bytes=length[0]*(string?2:1);
        long start=Pointer.nativeValue(ptr.getValue())-Pointer.nativeValue(data);
        if(start<0 || start>data.size()-bytes)return new byte[0];
        return data.getByteArray(start,bytes);
    }

    static String description(Version api,Memory data,String fallback){
        var langs=query(api,data,"\\VarFileInfo\\Translation",false);
        if(langs.length%4!=0)return fallback;
        for(var key:new String[]{"FileDescription","ProductName"}){
            for(int i=0;i<Math.min(32,langs.length);i+=4){
                String field=String.format(Locale.ROOT,"\\StringFileInfo\\%02x%02x%02x%02x\\%s",
                        langs[i+1],langs[i],langs[i+3],langs[i+2],key);
                var bytes=query(api,data,field,true);
                if(bytes.length<4 || bytes[bytes.length-1]!=0 || bytes[bytes.length-2]!=0)continue;
                String value=new String(bytes,0,bytes.length-2,StandardCharsets.UTF_16LE).strip();
                if(!value.isEmpty() && value.length()<=128 && !value.matches("(?s).*[\\p{C}\\p{Zl}\\p{Zp}/\\\\:\\ufffd].*"))
                    return value;
            }
        }
        return fallback;
    }
}
