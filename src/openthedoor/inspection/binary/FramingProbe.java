package openthedoor.inspection.binary;

import java.util.*;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Candidate boundaries only. Input must be a contiguous region from a single direction. */
final class FramingProbe {
    private FramingProbe(){}
    static Framing frame(byte[] data,String kind,int size,String delimiterHex){
        byte[] delimiter=null;
        switch(kind){
            case "FIXED" -> {if(size<=0||size>MAX_BYTES)throw new IllegalArgumentException("FRAME_SIZE");}
            case "DELIMITER" -> {
                if(delimiterHex==null || delimiterHex.length()>192)throw new IllegalArgumentException("DELIMITER");
                delimiter=Queries.hex(delimiterHex);
                if(delimiter.length==0 || delimiter.length>64)throw new IllegalArgumentException("DELIMITER");
            }
            case "VARINT","U16_BE","U16_LE","U32_BE","U32_LE" -> {}
            default -> throw new IllegalArgumentException("FRAMING");
        }
        var result=new ArrayList<Hit>();
        int at=0;
        while(at<data.length && result.size()<MAX_PARTS){
            int start=at;
            long length=size;
            if(delimiter!=null){
                int pos=start;
                while(pos<=data.length-delimiter.length &&
                        !Arrays.equals(data,pos,pos+delimiter.length,delimiter,0,delimiter.length))pos++;
                if(pos>data.length-delimiter.length)break;
                result.add(new Hit(at,pos-at));
                at=pos+delimiter.length;
                continue;
            }
            if(kind.equals("VARINT")){
                BinaryReader.Var value;
                try{value=BinaryReader.var(data,start);}
                catch(IllegalArgumentException ex){return new Framing(kind,"INVALID",at,result);}
                if(value==null)break;
                length=value.value();start+=value.length();
            }else if(!kind.equals("FIXED")){
                int n=kind.startsWith("U16")?2:4;
                if(n>data.length-start)break;
                boolean le=kind.endsWith("_LE");
                length=0;
                for(int j=0;j<n;j++)length=(length<<8)|(data[start+(le?n-1-j:j)]&255);
                start+=n;
            }
            if(length<0 || length>MAX_BYTES)return new Framing(kind,"LIMIT",at,result);
            if(length>data.length-start)break;
            result.add(new Hit(start,(int)length));
            at=start+(int)length;
        }
        String status;
        if(at<data.length)status=result.size()==MAX_PARTS?"LIMIT":"PARTIAL";
        else status=result.size()<2?"INSUFFICIENT":"HYPOTHESIS";
        return new Framing(kind,status,at,result);
    }

    static Analysis analyze(List<byte[]> samples){
        if(samples.isEmpty()||samples.size()>256)throw new IllegalArgumentException("SAMPLE_COUNT");
        int total=0,printable=0,prefix=MAX_BYTES,suffix=MAX_BYTES,max=0;
        var frequencies=new int[256];
        var sizes=new TreeMap<Integer,Integer>();
        var info=new LinkedHashSet<String>();
        byte[] base=window(samples.getFirst());
        for(var sample:samples){
            check(()->false);
            total+=window(sample).length;
            if(total>16*MAX_BYTES)throw new IllegalArgumentException("SAMPLE_LIMIT");
            sizes.merge(sample.length,1,Integer::sum);
            max=Math.max(max,sample.length);
            int different=Arrays.mismatch(base,sample);
            prefix=Math.min(prefix,different<0?sample.length:different);
            int n=0;
            while(n<suffix && n<Math.min(base.length,sample.length) &&
                    base[base.length-n-1]==sample[sample.length-n-1])n++;
            suffix=n;
            for(byte b:sample){
                frequencies[b&255]++;
                if((b>=32&&b<127)||b==10||b==13||b==9)printable++;
            }
            String signature=Compression.signature(sample);
            if(!signature.equals("UNKNOWN"))info.add("SIGNATURE_"+signature);
        }
        if(samples.size()==1){prefix=0;suffix=0;info.add("SINGLE_SAMPLE");}
        else {
            if(sizes.size()==1 && max>0)info.add("SAME_LENGTH");
            if(prefix>0)info.add("COMMON_PREFIX");
            if(suffix>0)info.add("COMMON_SUFFIX");
        }
        double entropy=0;
        for(int count:frequencies)if(count!=0){
            double p=(double)count/total;
            entropy-=p*Math.log(p)/Math.log(2);
        }
        var constants=new ArrayList<Hit>();
        var variables=new ArrayList<Hit>();
        int from=0;
        boolean last=false;
        if(samples.size()>1){
            int common=sizes.firstKey();
            for(int i=0;i<=max;i++){
                boolean same=i<common;
                if(same)for(int j=1;j<samples.size();j++)if(samples.get(j)[i]!=base[i]){same=false;break;}
                if(i==max || (i>0 && same!=last)){
                    if(constants.size()+variables.size()>=MAX_PARTS){info.add("RANGE_LIMIT");break;}
                    if(i>from)(last?constants:variables).add(new Hit(from,i-from));
                    from=i;
                }
                last=same;
            }
        }
        // Count recurring two-byte motifs on a bounded prefix. Do not retain or export motif values.
        int pairs=0;
        var seen=new BitSet(65536);
        var repeated=new BitSet(65536);
        for(var sample:samples){
            for(int i=1;i<Math.min(4096,sample.length);i++){
                int key=((sample[i-1]&255)<<8)|(sample[i]&255);
                if(seen.get(key) && !repeated.get(key)){repeated.set(key);pairs++;}
                seen.set(key);
            }
        }
        if(pairs>0)info.add("REPEATED_PAIRS_"+pairs);
        for(String kind:List.of("U16_BE","U16_LE","U32_BE","U32_LE","VARINT","DELIMITER")){
            var fit=frame(base,kind,0,"0A");
            if(fit.status().equals("HYPOTHESIS") && fit.parts().stream().allMatch(h->h.length()>0))
                info.add("POSSIBLE_"+(kind.equals("DELIMITER")?"LINES":kind));
        }
        if(info.isEmpty())info.add("UNKNOWN");
        return new Analysis(prefix,suffix,total==0?0:(double)printable/total,entropy,constants,variables,sizes,List.copyOf(info));
    }
}
