package openthedoor.inspection.binary;

import java.math.BigInteger;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.*;

/** Numeric previews read the first complete value at selection offset zero. */
final class BinaryReader {
    private BinaryReader(){}
    record Var(long value,int length) {}

    /** Unsigned canonical LEB128. null means a truncated prefix. */
    static Var var(byte[] bytes,int start){
        long n=0;
        for(int i=0;i<10;i++){
            if(start+i>=bytes.length)return null;
            int b=bytes[start+i]&255;
            if(i==9 && b>1)throw new IllegalArgumentException("VARINT_OVERFLOW");
            n|=(long)(b&127)<<(7*i);
            if(b<128){
                if(i>0 && b==0)throw new IllegalArgumentException("VARINT_NOT_MINIMAL");
                return new Var(n,i+1);
            }
        }
        throw new IllegalArgumentException("VARINT_OVERFLOW");
    }

    static Map<String,String> read(byte[] b){
        var result=new LinkedHashMap<String,String>();
        if(b.length==0)return Map.of();
        result.put("Int8",Byte.toString(b[0]));
        result.put("UInt8",Integer.toString(b[0]&255));
        if(b[0]==0 || b[0]==1)result.put("Boolean",Boolean.toString(b[0]!=0));
        try{
            var value=var(b,0);
            if(value!=null)result.put("VarInt",Long.toUnsignedString(value.value()));
        }catch(IllegalArgumentException ignored){/* no valid value */}
        for(var order:List.of(ByteOrder.BIG_ENDIAN,ByteOrder.LITTLE_ENDIAN)){
            var v=ByteBuffer.wrap(b).order(order);
            String suffix=order==ByteOrder.BIG_ENDIAN?" BE":" LE";
            if(b.length>=2){
                result.put("Int16"+suffix,Short.toString(v.getShort(0)));
                result.put("UInt16"+suffix,Integer.toString(v.getShort(0)&65535));
            }
            if(b.length>=4){
                result.put("Int32"+suffix,Integer.toString(v.getInt(0)));
                result.put("UInt32"+suffix,Integer.toUnsignedString(v.getInt(0)));
                result.put("Float32"+suffix,Float.toString(v.getFloat(0)));
            }
            if(b.length>=8){
                result.put("Int64"+suffix,Long.toString(v.getLong(0)));
                result.put("UInt64"+suffix,Long.toUnsignedString(v.getLong(0)));
                result.put("Float64"+suffix,Double.toString(v.getDouble(0)));
            }
        }
        var bits=new StringJoiner(" ");
        for(int i=0;i<Math.min(32,b.length);i++)bits.add(Integer.toBinaryString((b[i]&255)|256).substring(1));
        result.put("Bits",bits+(b.length>32?" …":""));
        for(var charset:List.of(US_ASCII,UTF_8,UTF_16LE,UTF_16BE)){
            String text=text(b,charset);
            if(text!=null){
                int max=Math.min(text.length(),128);
                var safe=new StringBuilder();
                text.codePoints().limit(max).forEach(c->safe.appendCodePoint(
                        Character.isISOControl(c)||Character.getType(c)==Character.FORMAT?0xfffd:c));
                result.put(charset.name(),safe+(max<text.length()?"…":""));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    static String text(byte[] data,Charset charset){
        try{return charset.newDecoder().decode(ByteBuffer.wrap(data)).toString();}
        catch(CharacterCodingException ex){return null;}
    }
    static String copy(byte[] data,String format){
        return switch(format){
            case "HEX" -> HexFormat.ofDelimiter(" ").withUpperCase().formatHex(data);
            case "COMPACT" -> HexFormat.of().withUpperCase().formatHex(data);
            case "BASE64" -> Base64.getEncoder().encodeToString(data);
            case "TEXT" -> {
                String s=text(data,UTF_8);
                if(s==null)throw new IllegalArgumentException("INVALID_UTF8");
                yield s;
            }
            case "ARRAY","JSON" -> {
                boolean java=format.equals("ARRAY");
                var out=new StringBuilder(java?"new byte[] {":"[");
                for(int i=0;i<data.length;i++){
                    if(i!=0)out.append(',');
                    out.append(java?data[i]:data[i]&255);
                }
                yield out.append(java?'}':']').toString();
            }
            default -> throw new IllegalArgumentException("COPY_FORMAT");
        };
    }

    static byte[] encode(String type,String value){
        boolean le=type.endsWith("_LE");
        String base=type.replaceFirst("_(LE|BE)$","");
        if(!base.matches("(U?INT(8|16|32|64)|FLOAT(32|64))"))throw new IllegalArgumentException("NUMERIC_TYPE");
        int bits=Integer.parseInt(base.replaceFirst("^[A-Z]+",""));
        var out=ByteBuffer.allocate(bits/8).order(le?ByteOrder.LITTLE_ENDIAN:ByteOrder.BIG_ENDIAN);
        if(base.equals("FLOAT32"))return out.putFloat(Float.parseFloat(value)).array();
        if(base.equals("FLOAT64"))return out.putDouble(Double.parseDouble(value)).array();
        var n=new BigInteger(value);
        boolean unsigned=base.startsWith("U");
        if(unsigned && n.signum()<0 || n.bitLength()>(unsigned?bits:bits-1))throw new IllegalArgumentException("NUMBER_RANGE");
        for(int i=0;i<out.capacity();i++)out.put(le?i:out.capacity()-1-i,n.shiftRight(8*i).byteValue());
        return out.array();
    }
}
