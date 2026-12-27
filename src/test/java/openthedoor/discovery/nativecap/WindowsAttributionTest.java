package openthedoor.discovery.nativecap;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.PointerByReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Generated tables and in-process version-resource stand-ins. No native Windows calls. */
class WindowsAttributionTest {
    private static void port(Memory table,int pos,int value){
        table.setByte(pos,(byte)(value>>>8));
        table.setByte(pos+1,(byte)value);
    }

    @Test void incomingAndOutgoingTcpAreRelativeToTheSocketInBothFamilies(){
        for(boolean ipv6:new boolean[]{false,true}){
            int width=ipv6?56:24;
            byte[] local=new byte[ipv6?16:4],peer=local.clone();
            local[0]=10;peer[0]=20;
            try(var table=new Memory(4+2L*width)){
                table.clear();
                table.setInt(0,1);
                table.setInt(4+(ipv6?48:0),5);
                table.write(4+(ipv6?0:4),local,0,local.length);
                port(table,4+(ipv6?20:8),5050);
                table.write(4+(ipv6?24:12),peer,0,peer.length);
                port(table,4+(ipv6?44:16),443);
                table.setInt(width,123);
                var forward=WindowsAttribution.endpoint(table,local,5050,peer,443,true);
                assertEquals(123,forward.pid());
                assertEquals("SOURCE",forward.side());
                assertEquals("DESTINATION",WindowsAttribution.endpoint(table,peer,443,local,5050,true).side());
                assertEquals(0,WindowsAttribution.endpoint(table,peer,443,local,5051,true).pid());

                // Both peers are local and belong to this process. Direction is ambiguous.
                table.setInt(0,2);
                table.setInt(4+width+(ipv6?48:0),5);
                table.write(4+width+(ipv6?0:4),peer,0,peer.length);
                port(table,4+width+(ipv6?20:8),443);
                table.write(4+width+(ipv6?24:12),local,0,local.length);
                port(table,4+width+(ipv6?44:16),5050);
                table.setInt(2L*width,123);
                var same=WindowsAttribution.endpoint(table,local,5050,peer,443,true);
                assertEquals(123,same.pid());
                assertEquals("UNKNOWN",same.side());
                table.setInt(2L*width,999);
                assertEquals(0,WindowsAttribution.endpoint(table,local,5050,peer,443,true).pid());
            }
        }
    }

    @Test void udpRequiresOneSpecificOwnerAndNoWildcardBinding(){
        for(boolean ipv6:new boolean[]{false,true}){
            int width=ipv6?28:12;
            byte[] local=new byte[ipv6?16:4],peer=local.clone();
            local[0]=10;peer[0]=20;
            try(var table=new Memory(4+2L*width)){
                table.clear();table.setInt(0,1);
                table.write(4,local,0,local.length);
                port(table,width-4,49152);
                table.setInt(width,17);
                assertEquals("SOURCE",WindowsAttribution.endpoint(table,local,49152,peer,53,false).side());
                assertEquals("DESTINATION",WindowsAttribution.endpoint(table,peer,53,local,49152,false).side());
                table.setInt(0,2);
                port(table,2*width-4,49152);
                table.setInt(2L*width,18);
                assertEquals(0,WindowsAttribution.match(table,local,49152,peer,53,false));
            }
        }
    }

    @Test void unavailableOrUnsafeVersionValuesUseTheExecutableName(){
        try(var data=new Memory(1024)){
            var api=new Version();
            assertEquals("Jeu de test",WindowsProcessLabel.description(api,data,"lab.exe"));
            api.key="ProductName";
            assertEquals("Jeu de test",WindowsProcessLabel.description(api,data,"lab.exe"));
            for(String rejected:new String[]{"C:\\private\\test.exe","//remote/file","first\nsecond",
                    "bad\u202eabc","a".repeat(129),"","a\0b"}){
                api.value=rejected;
                assertEquals("lab.exe",WindowsProcessLabel.description(api,data,"lab.exe"));
            }
            api.outside=true;
            assertEquals("lab.exe",WindowsProcessLabel.description(api,data,"lab.exe"));
        }
    }

    @Test void previousSchemaAndInconclusiveOwnersCannotMatchTheGame(){
        var m=new WindowsAttribution.Match(77,"test.exe","GetExtendedTcpTable",10,"MEDIUM");
        assertEquals("test.exe",m.display());
        assertEquals("UNKNOWN",m.side());
        assertEquals("77",m.instance());
        assertFalse(WindowsAttribution.matches(m,Path.of("test.exe")));
        assertFalse(WindowsAttribution.matches(null,null));
        assertEquals("UNKNOWN",WindowsAttribution.relation(m,Path.of("test.exe")));
        var udp=new WindowsAttribution.Match(77,"test.exe","GetExtendedUdpTable",10,
                "LOW","SOURCE","Test","77@1");
        assertEquals("UNKNOWN",WindowsAttribution.relation(udp,Path.of("test.exe")));
    }

    private static final class Version implements WindowsProcessLabel.Version {
        private String key="FileDescription",value="Jeu de test";
        private boolean outside;
        public int GetFileVersionInfoSizeExW(int flags,WString path,int[] unused){throw new AssertionError();}
        public int GetFileVersionInfoExW(int flags,WString path,int unused,int length,Pointer data){
            throw new AssertionError();
        }
        public int VerQueryValueW(Pointer data,WString query,PointerByReference pointer,int[] length){
            if(query.toString().equals("\\VarFileInfo\\Translation")){
                data.write(0,new byte[]{9,4,(byte)176,4},0,4);
                pointer.setValue(data);length[0]=4;
            }else if(query.toString().equals("\\StringFileInfo\\040904b0\\"+key)){
                byte[] raw=(value+"\0").getBytes(StandardCharsets.UTF_16LE);
                data.write(32,raw,0,raw.length);
                pointer.setValue(outside?Pointer.createConstant(1):data.share(32));
                length[0]=raw.length/2;
            }else return 0;
            return 1;
        }
    }
}
