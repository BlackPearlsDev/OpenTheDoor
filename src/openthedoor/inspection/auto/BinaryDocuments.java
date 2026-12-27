package openthedoor.inspection.auto;

import com.google.gson.*;
import java.math.BigInteger;
import java.nio.*;
import java.nio.charset.*;
import java.util.Set;
import java.util.concurrent.CancellationException;

import openthedoor.inspection.auto.AutoDecode.View;

/**
 * Small, closed, data-only subsets. A candidate must consume the entire range.
 * Never resolves a type, class, reference, dictionary or native object.
 */
final class BinaryDocuments {
    private static final int MAX_BYTES = 65536, MAX_VALUES = 1024, MAX_DEPTH = 16;
    private static final Set<String> FORMATS = Set.of("MSGPACK","CBOR","BSON","AMF0","AMF3");
    private static final class Reject extends RuntimeException {
        Reject() { super(null,null,false,false); }
    }
    private static final Reject INVALID = new Reject();
    private final ByteBuffer in;
    private int values;

    private BinaryDocuments(byte[] bytes) { in = ByteBuffer.wrap(bytes); }

    static View read(byte[] bytes, String hint, boolean sensitive) {
        if (bytes.length < 3 || bytes.length > MAX_BYTES) return null;
        int first = bytes[0] & 255;
        boolean tagged = first == 0xd9 && bytes[1] == (byte)0xd9 && bytes[2] == (byte)0xf7;
        boolean explicit = FORMATS.contains(hint);
        String kind;
        // Outside an explicit media type, require a map/object with text keys.
        if (explicit) kind = hint;
        else if (bytes.length >= 8 && bytes[bytes.length-1] == 0 &&
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt() == bytes.length) kind = "BSON";
        else if ((first >= 0x81 && first <= 0x8f) || first == 0xde || first == 0xdf) kind = "MSGPACK";
        else if (tagged || (first >= 0xa1 && first <= 0xba)) kind = "CBOR";
        else if (first == 3 && bytes[1] == 0 && bytes[bytes.length-1] == 9) kind = "AMF0";
        else if (first == 10 && (bytes[1] & 7) == 3) kind = "AMF3";
        else return null;
        var parser = new BinaryDocuments(bytes);
        try {
            if (kind.equals("BSON")) parser.in.order(ByteOrder.LITTLE_ENDIAN);
            if (tagged && kind.equals("CBOR")) parser.in.position(3);
            JsonElement value = parser.value(kind,0);
            if (parser.in.hasRemaining() || !(value.isJsonObject() || value.isJsonArray())) return null;
            if (!explicit && !tagged && (!value.isJsonObject() || value.getAsJsonObject().size() == 0)) return null;
            return AutoView.document(value,kind,sensitive,explicit || tagged ? "DECODED" : "CANDIDATE");
        } catch (Reject | BufferUnderflowException invalid) {
            return null;
        }
    }

    private int octet() { return in.get() & 255; }
    private int word() { return in.getShort() & 65535; }
    private void count(int depth) {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (++values > MAX_VALUES || depth > MAX_DEPTH) throw INVALID;
    }
    private String text(int size) {
        if (size < 0 || size > 16384 || size > in.remaining()) throw INVALID;
        try {
            String result = StandardCharsets.UTF_8.newDecoder().decode(in.slice(in.position(),size)).toString();
            in.position(in.position()+size);
            return result;
        } catch (CharacterCodingException bad) { throw INVALID; }
    }
    private String key(JsonObject map, String name) {
        if (name.isBlank() || name.length() > 128 || map.has(name) ||
                name.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.FORMAT))
            throw INVALID;
        return name;
    }
    private JsonElement number(double x) {
        if (!Double.isFinite(x)) throw INVALID;
        return new JsonPrimitive(x);
    }
    private JsonElement flag(int code) {
        if (code > 1) throw INVALID;
        return new JsonPrimitive(code == 1);
    }
    private JsonElement value(String kind,int depth) {
        count(depth);
        return switch (kind) {
            case "MSGPACK" -> msgpack(depth);
            case "CBOR" -> cbor(depth);
            case "BSON" -> bson(depth,false);
            case "AMF0" -> amf0(depth);
            case "AMF3" -> amf3(depth);
            default -> throw INVALID;
        };
    }
    private JsonArray array(String kind,int n,int depth) {
        if (n < 0 || n > MAX_VALUES-values) throw INVALID;
        var result = new JsonArray();
        for (int i=0; i<n; i++) result.add(value(kind,depth+1));
        return result;
    }
    private JsonObject map(String kind,int n,int depth) {
        if (n < 0 || n > (MAX_VALUES-values)/2) throw INVALID;
        var result = new JsonObject();
        for (int i=0; i<n; i++) {
            var name = value(kind,depth+1);
            if (!name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()) throw INVALID;
            result.add(key(result,name.getAsString()),value(kind,depth+1));
        }
        return result;
    }
    private JsonElement msgpack(int depth) {
        int type = octet();
        if (type <= 127 || type >= 224) return new JsonPrimitive((byte)type);
        if (type <= 143) return map("MSGPACK",type & 15,depth);
        if (type <= 159) return array("MSGPACK",type & 15,depth);
        if (type <= 191) return new JsonPrimitive(text(type & 31));
        return switch (type) {
            case 0xc0 -> JsonNull.INSTANCE;
            case 0xc2,0xc3 -> flag(type-0xc2);
            case 0xca -> number(in.getFloat());
            case 0xcb -> number(in.getDouble());
            case 0xcc -> new JsonPrimitive(octet());
            case 0xcd -> new JsonPrimitive(word());
            case 0xce -> new JsonPrimitive(Integer.toUnsignedLong(in.getInt()));
            case 0xcf -> new JsonPrimitive(new BigInteger(Long.toUnsignedString(in.getLong())));
            case 0xd0 -> new JsonPrimitive(in.get());
            case 0xd1 -> new JsonPrimitive(in.getShort());
            case 0xd2 -> new JsonPrimitive(in.getInt());
            case 0xd3 -> new JsonPrimitive(in.getLong());
            case 0xd9,0xda,0xdb -> new JsonPrimitive(text(type==0xd9 ? octet() : type==0xda ? word() : in.getInt()));
            case 0xdc,0xdd -> array("MSGPACK",type==0xdc ? word() : in.getInt(),depth);
            case 0xde,0xdf -> map("MSGPACK",type==0xde ? word() : in.getInt(),depth);
            default -> throw INVALID;
        };
    }
    private JsonElement cbor(int depth) {
        int type = octet(), major = type >>> 5, extra = type & 31;
        if (major == 7) return switch (extra) {
            case 20,21 -> flag(extra-20);
            case 22 -> JsonNull.INSTANCE;
            case 25 -> number(Float.float16ToFloat(in.getShort()));
            case 26 -> number(in.getFloat());
            case 27 -> number(in.getDouble());
            default -> throw INVALID;
        };
        long n;
        if (extra <= 23) n = extra;
        else n = switch (extra) {
            case 24 -> octet();
            case 25 -> word();
            case 26 -> Integer.toUnsignedLong(in.getInt());
            case 27 -> in.getLong();
            default -> throw INVALID;
        };
        if (major <= 1) {
            BigInteger unsigned = new BigInteger(Long.toUnsignedString(n));
            return new JsonPrimitive(major == 0 ? unsigned : unsigned.not());
        }
        if (n < 0 || n > MAX_BYTES) throw INVALID;
        return switch (major) {
            case 3 -> new JsonPrimitive(text((int)n));
            case 4 -> array("CBOR",(int)n,depth);
            case 5 -> map("CBOR",(int)n,depth);
            default -> throw INVALID;
        };
    }

    private JsonElement bson(int depth,boolean asArray) {
        int size = in.getInt();
        if (size < 5 || size-4 > in.remaining()) throw INVALID;
        int parentLimit = in.limit();
        in.limit(in.position() + size - 4);
        var obj = new JsonObject();
        var list = new JsonArray();
        while (in.remaining() > 1) {
            count(depth+1);
            int type = octet();
            int begin = in.position();
            while (in.get()!=0) if (in.position()-begin > 512) throw INVALID;
            int n = in.position()-begin-1;
            in.position(begin);
            String name = key(obj,text(n));
            in.get();
            if (asArray && !name.equals(Integer.toString(list.size()))) throw INVALID;
            JsonElement item = switch (type) {
                case 1 -> number(in.getDouble());
                case 2 -> {
                    int length = in.getInt();
                    if (length < 1) throw INVALID;
                    String s = text(length-1);
                    if (octet()!=0) throw INVALID;
                    yield new JsonPrimitive(s);
                }
                case 3,4 -> bson(depth+1,type==4);
                case 8 -> flag(octet());
                case 10 -> JsonNull.INSTANCE;
                case 16 -> new JsonPrimitive(in.getInt());
                case 18 -> new JsonPrimitive(in.getLong());
                default -> throw INVALID;
            };
            if (asArray) list.add(item);
            else obj.add(name,item);
        }
        if (octet()!=0) throw INVALID;
        in.limit(parentLimit);
        return asArray ? list : obj;
    }

    private JsonElement amf0(int depth) {
        return switch (octet()) {
            case 0 -> number(in.getDouble());
            case 1 -> flag(octet());
            case 2 -> new JsonPrimitive(text(word()));
            case 3 -> {
                var obj = new JsonObject();
                for (int n=word(); n!=0; n=word())
                    obj.add(key(obj,text(n)),value("AMF0",depth+1));
                if (octet()!=9) throw INVALID;
                yield obj;
            }
            case 5 -> JsonNull.INSTANCE;
            case 10 -> array("AMF0",in.getInt(),depth);
            default -> throw INVALID;
        };
    }

    private int u29() {
        int n = 0;
        for (int i=0; i<3; i++) {
            int b = octet();
            if (i==0 && b==128) throw INVALID;
            n = n << 7 | b & 127;
            if (b < 128) return n;
        }
        return n << 8 | octet();
    }
    private String inline() {
        int encoded = u29();
        if ((encoded & 1)==0) throw INVALID;
        return text(encoded >>> 1);
    }
    private JsonElement amf3(int depth) {
        int marker = octet();
        return switch (marker) {
            case 1 -> JsonNull.INSTANCE;
            case 2,3 -> flag(marker-2);
            case 4 -> new JsonPrimitive(u29() << 3 >> 3);
            case 5 -> number(in.getDouble());
            case 6 -> new JsonPrimitive(inline());
            case 9 -> {
                int n = u29();
                if ((n & 1)==0 || !inline().isEmpty()) throw INVALID;
                yield array("AMF3",n >>> 1,depth);
            }
            case 10 -> {
                int traits = u29(), n = traits >>> 4;
                // Inline anonymous objects only. No externalizable types or reference tables.
                if ((traits & 7)!=3 || n > 128 || !inline().isEmpty()) throw INVALID;
                var obj = new JsonObject();
                String[] names = new String[n];
                for (int i=0; i<n; i++) names[i] = inline();
                for (String name : names) obj.add(key(obj,name),value("AMF3",depth+1));
                if ((traits & 8)!=0) {
                    for (String name=inline(); !name.isEmpty(); name=inline())
                        obj.add(key(obj,name),value("AMF3",depth+1));
                }
                yield obj;
            }
            default -> throw INVALID;
        };
    }
}
