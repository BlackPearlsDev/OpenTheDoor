package openthedoor.scenario;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Pattern;
import openthedoor.lab.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.scenario.Scenario.*;

/** Closed value language. Templates never rescan substitutions as source text. */
final class ScenarioValues {
    private ScenarioValues() {}
    static final Pattern ID = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]{0,47}");
    private static final Pattern DECIMAL = Pattern.compile("-?[0-9]{1,32}(?:\\.[0-9]{1,16})?");
    static final Set<String> OPS = Set.of("EQ","NE","GT","GE","LT","LE","PRESENT","ABSENT","CONTAINS","STARTS","ENDS");
    static final Set<String> NUMERIC = Set.of("GT","GE","LT","LE");
    static final Set<String> EVENTS = Set.of("START","CONNECT","DISCONNECT","MESSAGE","HTTP","UDP","WS","TIMEOUT","ERROR");
    static final Set<String> DATA = Set.of("MESSAGE","HTTP","UDP","WS");
    static final Set<String> FINAL = Set.of("STOP","CLOSE","FAIL","COMMENT");
    static String transport(Endpoint endpoint) {
        return switch (endpoint.transport()) {
            case "HTTPS" -> "HTTP";
            case "WSS" -> "WS";
            default -> endpoint.transport();
        };
    }

    static String event(Endpoint endpoint,String event) {
        return "MESSAGE".equals(event) ? switch (transport(endpoint)) {
            case "TCP" -> "MESSAGE";
            default -> transport(endpoint);
        } : event;
    }

    static void require(boolean valid,String code) {
        if (!valid) throw new IllegalArgumentException(code);
    }

    static String read(Block b,String key) { return b.params().getOrDefault(key,""); }

    static String utf8(byte[] bytes) {
        try {
            return UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            return null;
        }
    }

    static byte[] hex(String value) {
        try {
            return HexFormat.of().parseHex(value.replace(" ",""));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("FORMAT");
        }
    }

    static void structured(String format,byte[] bytes,BooleanSupplier cancel) {
        var result=LabPipeline.run(List.of(new Protocol.Step(format,0,-1,"")),bytes,cancel);
        require("SUCCESS".equals(result.status()),"FORMAT");
    }

    static BigDecimal number(String raw) {
        require(DECIMAL.matcher(raw).matches(),"TYPE");
        return new BigDecimal(raw);
    }

    static String convert(Variable v,String raw) {
        require(raw.length()<=16384 && raw.getBytes(UTF_8).length<=16384,"LIMIT");
        return switch (v.type()) {
            case "BOOLEAN" -> {
                require("true".equals(raw) || "false".equals(raw),"TYPE");
                yield raw;
            }
            case "INTEGER" -> {
                require(raw.matches("-?[0-9]{1,19}"),"TYPE");
                try { yield Long.toString(Long.parseLong(raw)); }
                catch (NumberFormatException ex) { throw new IllegalArgumentException("TYPE"); }
            }
            case "DECIMAL" -> number(raw).stripTrailingZeros().toPlainString();
            case "STRING" -> raw;
            case "BYTES" -> HexFormat.of().formatHex(hex(raw));
            case "LIST","STRUCT" -> {
                String s=raw.strip();
                require(s.startsWith(v.type().equals("LIST") ? "[" : "{"),"TYPE");
                structured("JSON",s.getBytes(UTF_8),()->false);
                yield s;
            }
            default -> throw new IllegalArgumentException("TYPE");
        };
    }

    static String add(Variable v,String old,String delta) {
        if (v.type().equals("INTEGER"))
            return Long.toString(Math.addExact(Long.parseLong(old),Long.parseLong(convert(v,delta))));
        return convert(v,number(old).add(number(delta)).toPlainString());
    }

    static void volume(Map<String,String> values) {
        int bytes=0;
        for (String x:values.values()) {
            bytes+=x.getBytes(UTF_8).length;
            require(bytes<=65536,"LIMIT");
        }
    }

    static String render(String source,Function<String,String> resolver,int limit) {
        int i=0,refs=0;
        StringBuilder out=new StringBuilder();
        while (true) {
            int open=source.indexOf("${",i);
            int end=open<0 ? source.length() : open;
            require(out.length()+end-i<=limit,"LIMIT");
            out.append(source,i,end);
            if (open<0) return out.toString();
            int close=source.indexOf('}',open+2);
            require(close>open+2 && close-open<=256 && ++refs<=64,"TEMPLATE");
            String value=resolver.apply(source.substring(open+2,close));
            if (value==null) return null;
            require(value.length()<=limit-out.length(),"LIMIT");
            out.append(value);
            i=close+1;
        }
    }

    static boolean compare(String left,String op,String right) {
        if (op.equals("ABSENT")) return left==null;
        if (op.equals("PRESENT")) return left!=null;
        if (left==null || right==null) return false;
        return switch (op) {
            case "EQ" -> left.equals(right);
            case "NE" -> !left.equals(right);
            case "GT" -> number(left).compareTo(number(right))>0;
            case "GE" -> number(left).compareTo(number(right))>=0;
            case "LT" -> number(left).compareTo(number(right))<0;
            case "LE" -> number(left).compareTo(number(right))<=0;
            case "CONTAINS" -> contains(left,right);
            case "STARTS" -> left.startsWith(right);
            case "ENDS" -> left.endsWith(right);
            default -> throw new IllegalArgumentException("CONDITION");
        };
    }

    // Prefix table keeps scans linear even for long, almost identical repeated substrings.
    private static boolean contains(String text,String pattern) {
        if (pattern.length()>text.length()) return false;
        if (pattern.length()<16) return text.contains(pattern);
        int[] prefix=new int[pattern.length()];
        for (int i=1,j=0;i<pattern.length();i++) {
            while (j>0 && pattern.charAt(i)!=pattern.charAt(j)) j=prefix[j-1];
            if (pattern.charAt(i)==pattern.charAt(j)) j++;
            prefix[i]=j;
        }
        for (int i=0,j=0;i<text.length();i++) {
            while (j>0 && text.charAt(i)!=pattern.charAt(j)) j=prefix[j-1];
            if (text.charAt(i)==pattern.charAt(j) && ++j==pattern.length()) return true;
        }
        return false;
    }

    static int status(Block b) {
        String status=read(b,"status");
        require(status.isEmpty() || status.matches("[2-5][0-9]{2}"),"RESPONSE");
        return status.isEmpty() ? 200 : Integer.parseInt(status);
    }

    static String contentType(Block b,boolean binary) {
        String custom=read(b,"contentType");
        if (!custom.isEmpty()) return custom;
        return switch (read(b,"format")) {
            case "JSON" -> "application/json";
            case "XML" -> "application/xml";
            default -> binary ? "application/octet-stream" : "text/plain; charset=utf-8";
        };
    }

    static byte[] encode(Block b,Endpoint endpoint,Protocol.Profile profile,
                         Function<String,String> expand,BooleanSupplier cancel) {
        String format=read(b,"format");
        if ("PROFILE".equals(format)) {
            Map<String,String> fields=new TreeMap<>();
            for (var entry:new TreeMap<>(b.params()).entrySet()) {
                if (entry.getKey().startsWith("field."))
                    fields.put(entry.getKey().substring(6),expand.apply(entry.getValue()));
            }
            return LabService.encode(profile,read(b,"message"),fields,cancel);
        }
        String text=expand.apply(read(b,"value"));
        byte[] body="HEX".equals(format) ? hex(text) : text.getBytes(UTF_8);
        if ("JSON".equals(format) || "XML".equals(format)) structured(format,body,cancel);
        if (endpoint.framing().kind().equals("SINGLE") && body.length==0 && profile==null) return body;
        return LabFraming.wrap(endpoint.framing(),body);
    }
}
