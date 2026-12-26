package openthedoor.inspection.binary;

import com.google.re2j.Pattern;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import static openthedoor.inspection.binary.BinaryTools.*;

/** Search positions count original bytes, including for the Latin-1 regex projection. */
final class Queries {
    private Queries(){}
    static PatternQuery compile(String kind,String input){
        if(input==null || input.isEmpty() || input.length()>8192)throw invalid();
        if(kind.equals("REGEX"))return regex(input);
        if(kind.equals("HEX")&&input.indexOf('?')>=0)return wildcard(input);
        byte[] bytes;
        try{
            bytes=switch(kind){
                case "HEX" -> hex(input);
                case "BITS","BINARY" -> {
                    var bits=input.replaceAll("\\s","");
                    if(bits.length()%8!=0||!bits.matches("[01]+"))throw invalid();
                    var data=new byte[bits.length()/8];
                    for(int i=0;i<data.length;i++)data[i]=(byte)Integer.parseInt(bits,8*i,8*i+8,2);
                    yield data;
                }
                case "BASE64" -> Base64.getDecoder().decode(input.strip());
                case "TEXT","UTF8","UTF_8" -> input.getBytes(StandardCharsets.UTF_8);
                default -> BinaryReader.encode(kind,input.strip());
            };
        }catch(IllegalArgumentException ex){throw invalid();}
        if(bytes.length==0 || bytes.length>1024)throw invalid();
        return new Exact(bytes);
    }
    static byte[] hex(String s){
        try{return HexFormat.of().parseHex(s.replaceAll("\\s",""));}
        catch(IllegalArgumentException ex){throw invalid();}
    }

    private abstract static class Query implements PatternQuery {
        private final int width;
        Query(int width){this.width=width;}
        public final int overlap(){return width-1;}
        public final List<Hit> find(byte[] data,int limit,BooleanSupplier cancel){
            window(data);
            if(limit<1||limit>65536)throw new IllegalArgumentException("HIT_LIMIT");
            check(cancel);
            var results=new ArrayList<Hit>();
            scan(data,limit,cancel,results);
            return List.copyOf(results);
        }
        abstract void scan(byte[] b,int limit,BooleanSupplier cancel,List<Hit> hits);
    }
    /** KMP retains overlapping occurrences without restarting the scan. */
    private static final class Exact extends Query {
        final byte[] pattern;
        final int[] fallback;
        Exact(byte[] bytes){
            super(bytes.length);
            pattern=bytes;
            fallback=new int[bytes.length];
            for(int i=1,j=0;i<bytes.length;i++){
                while(j>0 && bytes[i]!=bytes[j])j=fallback[j-1];
                fallback[i]=bytes[i]==bytes[j]?++j:0;
            }
        }
        @Override void scan(byte[] b,int limit,BooleanSupplier cancel,List<Hit> hits){
            for(int i=0,j=0;i<b.length;i++){
                if((i&4095)==0)check(cancel);
                while(j>0 && b[i]!=pattern[j])j=fallback[j-1];
                if(b[i]==pattern[j] && ++j==pattern.length){
                    hits.add(new Hit(i+1-j,j));
                    if(hits.size()>=limit)return;
                    j=fallback[j-1];
                }
            }
        }
    }

    /** Shift-And matches up to 64 bytes per word, including any number of ?? octets. */
    private static PatternQuery wildcard(String input){
        String s=input.replaceAll("\\s","");
        if(s.length()%2!=0||s.length()>512)throw invalid();
        int n=s.length()/2,words=(n+63)/64;
        long[][] masks=new long[256][words];
        for(int i=0;i<n;i++){
            String token=s.substring(2*i,2*i+2);
            if(token.equals("??"))for(var mask:masks)mask[i/64]|=1L<<i;
            else masks[hex(token)[0]&255][i/64]|=1L<<i;
        }
        return new Query(n){
            @Override void scan(byte[] b,int limit,BooleanSupplier cancel,List<Hit> hits){
                var state=new long[words];
                for(int i=0;i<b.length;i++){
                    if((i&4095)==0)check(cancel);
                    long carry=1;
                    var mask=masks[b[i]&255];
                    for(int j=0;j<words;j++){
                        long v=state[j];
                        state[j]=(v<<1|carry)&mask[j];
                        carry=v>>>63;
                    }
                    if((state[words-1]&(1L<<(n-1)))!=0){
                        hits.add(new Hit(i+1-n,n));
                        if(hits.size()>=limit)return;
                    }
                }
            }
        };
    }

    private static IllegalArgumentException invalid(){return new IllegalArgumentException("PATTERN");}

    /** No unbounded repetition, anchors, zero-width assertions, groups or empty alternatives. */
    private static PatternQuery regex(String expression){
        if(expression.length()>256 || expression.chars().anyMatch(c->c>255))throw invalid();
        int width=0,max=0;
        for(int i=0;i<expression.length();){
            char c=expression.charAt(i++);
            if(c=='|'){
                if(width==0)throw invalid();
                max=Math.max(max,width);width=0;continue;
            }
            if("^$*+?(){}]".indexOf(c)>=0)throw invalid();
            if(c=='['){
                int end=expression.indexOf(']',i);
                if(end<=i || expression.substring(i,end).contains("\\") || expression.substring(i,end).contains("["))throw invalid();
                i=end+1;
            }else if(c=='\\'){
                if(i==expression.length())throw invalid();
                char next=expression.charAt(i++);
                if(next=='x'){
                    if(i+2>expression.length()||!expression.substring(i,i+2).matches("[a-fA-F0-9]{2}"))throw invalid();
                    i+=2;
                }else if("dDsSwWtrn\\.^$*+?()[]{}|".indexOf(next)<0)throw invalid();
            }
            int repeat=1;
            if(i<expression.length() && expression.charAt(i)=='?')i++;
            else if(i<expression.length() && expression.charAt(i)=='{'){
                int end=expression.indexOf('}',i);
                if(end==-1)throw invalid();
                String s=expression.substring(i+1,end);
                // RE2/J treats counts with leading zeros as literal braces, changing the width.
                if(!s.matches("(0|[1-9][0-9]{0,2})(,[1-9][0-9]{0,2})?"))throw invalid();
                repeat=Integer.parseInt(s.substring(s.indexOf(',')+1));
                if(repeat<1)throw invalid();
                i=end+1;
            }
            width+=repeat;
            if(width>256)throw invalid();
        }
        if(width==0)throw invalid();
        Pattern p;
        try{p=Pattern.compile(expression);}
        catch(com.google.re2j.PatternSyntaxException ex){throw invalid();}
        if(p.matcher("").find())throw invalid();
        return new Query(Math.max(max,width)){
            @Override void scan(byte[] b,int limit,BooleanSupplier cancel,List<Hit> hits){
                // Small windows give cancellation points even on a long no-match input.
                for(int start=0;start<b.length;start+=16384){
                    check(cancel);
                    int n=Math.min(16384+overlap(),b.length-start);
                    var matcher=p.matcher(new String(b,start,n,StandardCharsets.ISO_8859_1));
                    for(int pos=0;pos<n && matcher.find(pos);pos=matcher.start()+1){
                        if(matcher.start()>=16384)break;
                        hits.add(new Hit(start+matcher.start(),matcher.end()-matcher.start()));
                        if(hits.size()>=limit)return;
                    }
                }
            }
        };
    }
}
