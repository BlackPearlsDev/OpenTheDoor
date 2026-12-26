package openthedoor.inspection.binary;

import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Unit-cost byte edits. Prefix and suffix trimming are only valid in aligned mode. */
final class Differences {
    private static final byte EQUAL=0, MODIFY=1, INSERT=2, DELETE=3;
    private static final String[] LABEL={"EQUAL","MODIFIED","INSERTED","DELETED"};
    private final List<Change> edits=new ArrayList<>();
    private final int[] totals=new int[4];
    private int x,y,previous=-1,fromX,fromY;
    private boolean limited;

    private void flush(){
        if(previous<0)return;
        if(edits.size()>=MAX_PARTS){limited=true;return;}
        edits.add(new Change(LABEL[previous],fromX,fromY,x-fromX,y-fromY));
    }
    private void emit(int op,int n){
        if(n==0)return;
        if(op!=previous){
            flush();previous=op;fromX=x;fromY=y;
        }
        totals[op]+=n;
        if(op!=INSERT)x+=n;
        if(op!=DELETE)y+=n;
    }
    static Diff compare(byte[] a,byte[] b,boolean align){
        var d=new Differences();
        String mode;
        if(align && d.aligned(a,b))mode="ALIGNED";
        else {
            mode=align?"POSITION_LIMIT":"POSITION";
            int n=Math.min(a.length,b.length);
            for(int i=0;i<n;i++)d.emit(a[i]==b[i]?EQUAL:MODIFY,1);
            d.emit(DELETE,a.length-n);d.emit(INSERT,b.length-n);
        }
        d.flush();
        var count=d.totals;
        String json=Payloads.compareJson(a,b);
        String text="UNAVAILABLE";
        if(a.length<=65536 && b.length<=65536){
            var left=BinaryReader.text(a,UTF_8);
            var right=BinaryReader.text(b,UTF_8);
            if(left!=null && right!=null){
                int prefix=0;
                var l=left.codePoints().iterator();
                var r=right.codePoints().iterator();
                while(l.hasNext() && r.hasNext() && l.nextInt()==r.nextInt())prefix++;
                text=left.equals(right)?"EQUAL":"DIFFERENT (prefix "+prefix+" code points)";
            }
        }
        var report=new StringBuilder("# Binary comparison\n\n")
                .append(mode).append("\n\nIdentical ").append(count[0])
                .append(" · Modified ").append(count[1]).append(" · Inserted ").append(count[2])
                .append(" · Deleted ").append(count[3]).append("\n\nUTF-8 ").append(text)
                .append("\n\nJSON ").append(json).append("\n\n");
        if(d.limited)report.append("Only the first 4096 ranges are listed. Counts cover both inputs.\n\n");
        report.append("| Change | Left offset | Left bytes | Right offset | Right bytes |\n|---|---:|---:|---:|---:|\n");
        for(var e:d.edits)report.append("| ").append(e.kind()).append(" | ").append(e.left()).append(" | ")
                .append(e.leftLength()).append(" | ").append(e.right()).append(" | ").append(e.rightLength()).append(" |\n");
        return new Diff(mode,count[0],count[1],count[2],count[3],d.edits,json,report.toString());
    }

    private boolean aligned(byte[] a,byte[] b){
        int lo=Arrays.mismatch(a,b);
        if(lo<0){emit(EQUAL,a.length);return true;}
        int n=a.length-lo,m=b.length-lo,suffix=0;
        while(n>0 && m>0 && a[lo+n-1]==b[lo+m-1]){n--;m--;suffix++;}
        if(n>0 && m>0 && (long)(n+1)*(m+1)>4_000_000L)return false;
        emit(EQUAL,lo);
        if(n==0)emit(INSERT,m);
        else if(m==0)emit(DELETE,n);
        else {
            // Traceback stores a single byte per cell. Prefer diagonal edits in ties.
            var edits=new byte[n*m];
            var row=new int[m+1];
            for(int j=0;j<=m;j++)row[j]=j;
            for(int i=1;i<=n;i++){
                if((i&255)==0)check(()->false);
                int diag=i-1;row[0]=i;
                for(int j=1;j<=m;j++){
                    byte op=a[lo+i-1]==b[lo+j-1]?EQUAL:MODIFY;
                    int cost=diag+op;
                    if(row[j]+1<cost){op=DELETE;cost=row[j]+1;}
                    if(row[j-1]+1<cost){op=INSERT;cost=row[j-1]+1;}
                    edits[(i-1)*m+j-1]=op;
                    diag=row[j];row[j]=cost;
                }
            }
            byte[] reverse=new byte[n+m];
            int cursor=reverse.length;
            for(int i=n,j=m;i>0||j>0;){
                byte op=i==0?INSERT:j==0?DELETE:edits[(i-1)*m+j-1];
                reverse[--cursor]=op;
                if(op!=INSERT)i--;
                if(op!=DELETE)j--;
            }
            for(;cursor<reverse.length;cursor++)emit(reverse[cursor],1);
        }
        emit(EQUAL,suffix);
        return true;
    }
}
