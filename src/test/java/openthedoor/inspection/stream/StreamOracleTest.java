package openthedoor.inspection.stream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Independent byte-cell oracle for small synthetic streams. Coordinates are known
 * before packetization. It has no interval tree, modulo unwrapping or file index.
 */
final class StreamOracleTest {
    @TempDir Path temp;
    private static final int SIZE=2048;
    private static final class Reference {
        final boolean[] seen=new boolean[SIZE],conflict=new boolean[SIZE];
        final byte[] stream=new byte[SIZE];
        long observed,unique,duplicates,disagreements,wholeCopies;

        void accept(int at,byte[] payload){
            int copies=0;
            for(byte b:payload){
                observed++;
                if(!seen[at]){
                    stream[at]=b;seen[at]=true;unique++;
                }else if(stream[at]!=b){
                    conflict[at]=true;disagreements++;
                }else{duplicates++;copies++;}
                at++;
            }
            if(copies==payload.length)wholeCopies++;
        }

        void verify(TcpAssembler a,boolean reverse)throws IOException{
            var result=a.summary(reverse);
            assertEquals(observed,result.observed());assertEquals(unique,result.unique());
            assertEquals(duplicates,result.duplicate());assertEquals(disagreements,result.conflicts());
            assertEquals(wholeCopies,result.retransmissions());assertEquals(SIZE-unique,result.missing());
            assertEquals(SIZE,result.length());assertTrue(result.startKnown()&&result.endKnown());
            int at=0,gaps=0;
            for(var run:a.ranges(reverse,0,4096)){
                assertEquals(at,run.offset());
                int next=at+Math.toIntExact(run.length());
                for(int i=at;i<next;i++)assertEquals(!seen[i]?"GAP":conflict[i]?"CONFLICT":"AVAILABLE",run.kind());
                if(run.kind().equals("GAP")){
                    gaps++;
                    assertEquals(0,a.read(reverse,at,SIZE).length);
                }else assertArrayEquals(Arrays.copyOfRange(stream,at,next),a.read(reverse,at,next-at));
                at=next;
            }
            assertEquals(SIZE,at);assertEquals(gaps,result.gaps());
        }
    }

    private static Frames.Frame frame(boolean reverse,long seq,int flags,int length){
        return new Frames.Frame("TCP",reverse?"b":"a",reverse?80:42000,reverse?"a":"b",reverse?42000:80,
                seq&0xffffffffL,-1,flags,0,length,length,false,false,"",List.of());
    }

    @Test void compareThirtyTwoRandomizedDuplexCaptures()throws Exception{
        var random=new Random(0x0d0700);
        for(int trial=0;trial<32;trial++){
            var model=new Reference[]{new Reference(),new Reference()};
            long[] start={0xfffffc00L,1000L};
            byte[][] source={new byte[SIZE],new byte[SIZE]};
            for(byte[] bytes:source)random.nextBytes(bytes);
            try(var assembler=new TcpAssembler(temp,()->false)){
                int packet=0;
                for(int side=0;side<2;side++)assembler.add(++packet,null,side==1,
                        frame(side==1,start[side]-1,2,0),new byte[0]);
                for(int i=0;i<120;i++){
                    int side=random.nextInt(2),n=1+random.nextInt(100),at=random.nextInt(SIZE-n+1);
                    byte[] bytes=Arrays.copyOfRange(source[side],at,at+n);
                    if(random.nextInt(4)==0)bytes[random.nextInt(n)]^=0x5a;
                    model[side].accept(at,bytes);
                    assembler.add(++packet,null,side==1,frame(side==1,start[side]+at,24,n),bytes);
                }
                for(int side=0;side<2;side++)assembler.add(++packet,null,side==1,
                        frame(side==1,start[side]+SIZE,17,0),new byte[0]);
                assembler.finish();
                for(int side=0;side<2;side++)model[side].verify(assembler,side==1);
            }
        }
    }
}
