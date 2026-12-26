package openthedoor.scan.formats;

import openthedoor.scan.Modules.Detection;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static openthedoor.scan.formats.Input.check;

/** Structural readers for APK metadata. Resource linking follows inspection of all members. */
final class Android {
    private Android() {}

    /** AOSP's optional v1 expansion-file footer. The payload is opaque. */
    static Detection obb(Input in) {
        int end=in.b.length-8;
        int length=in.index(end);
        check(length>=25 && length<=32768 && length<=end);
        int footer=end-length;
        check(in.i32(footer)==1);
        int bytes=in.index(footer+20);
        check(bytes>0 && bytes<=255 && bytes==length-24);
        String pkg=in.utf8(footer+24,bytes);
        check(pkg.matches("[a-zA-Z0-9_.]+"));
        in.mark("OBB","RESOURCE");
        in.meta("obb.footerVersion",1,footer,4);
        in.meta("android.versionCode",in.u32(footer+4),footer+4,4);
        in.meta("android.package",pkg,footer+24,bytes);
        return in.result("PARTIAL");
    }

    static Detection dex(Input in) {
        in.mark("DEX","CODE");
        String version=in.ascii(4,3);
        check(in.u8(7)==0 && version.matches("[0-9]{3}"));
        in.meta("dex.version",version,4,3);
        if(!Set.of("035","037","038","039","040").contains(version)) {
            in.warning("UNSUPPORTED_DEX_VERSION");
            return in.result("RECOGNIZED");
        }
        check(in.u32(32)==in.size && in.u32(36)==112 && in.i32(40)==0x12345678);
        in.span(0,112);
        new Dex(in).emit();
        return in.done();
    }

    private record PoolText(String text,int offset,int bytes) {}

    private static final class Dex {
        private static final int TYPE_LIMIT=65536, STRING_LIMIT=131072, EXTRA_URLS=128;
        private static final List<String> LIBRARIES=List.of("com.google.firebase","com.google.android.gms",
                "com.unity3d","com.facebook","org.cocos2dx","org.godotengine","okhttp3","retrofit2",
                "com.google.protobuf","org.apache.http","io.netty","org.java_websocket","io.grpc",
                "org.chromium.net","com.android.volley","com.squareup.okhttp","io.socket","org.eclipse.paho",
                "com.adjust.sdk","com.appsflyer","io.sentry","com.applovin","com.google.android.play");
        private final Input in;
        private final int strings,types,methods,classes,stringIds,typeIds,methodIds,classDefs;
        private final Set<String> namespaces=new HashSet<>(),libraries=new HashSet<>();

        Dex(Input in) {
            this.in=in;
            strings=in.index(56);
            types=in.index(64);
            methods=in.index(88);
            classes=in.index(96);
            stringIds=table(60,strings,4);
            typeIds=table(68,types,4);
            methodIds=table(92,methods,8);
            classDefs=table(100,classes,32);
        }

        private int table(int p,int count,int width) {
            int offset=in.index(p);
            check(count==0 ? offset==0 : offset>=112 && (offset&3)==0
                    && offset+(long)count*width<=Math.min(in.size,Integer.MAX_VALUE));
            return offset;
        }

        private PoolText text(int id) { return text(id,false); }

        private PoolText text(int id,boolean onlyUrl) {
            check(id>=0 && id<strings);
            int p=in.index(stringIds+id*4);
            check(p>=112);
            int length=0;
            for(int i=0;i<5;i++) {
                int next=in.u8(p++);
                if (i==4) check(next<8);
                length|=(next&127)<<(7*i);
                if (next<128) break;
            }
            if(length>512) return null;
            if(onlyUrl) {
                // URI syntax starts with a short ASCII scheme, even with a non-ASCII host or path.
                if(length<6) return null;
                int scheme=0;
                while(scheme<Math.min(16,length-3)) {
                    int ch=in.u8(p+scheme);
                    if(ch<'A' || (ch>'Z' && ch<'a') || ch>'z') break;
                    scheme++;
                }
                if(scheme<2 || !in.magic(p+scheme,"://")) return null;
            }
            int end=p;
            while(in.u8(end)!=0) {
                check(end-p<length*3);
                end++;
            }
            int bytes=end-p;
            String s=in.modifiedUtf8(p,bytes);
            check(s.length()==length);
            return new PoolText(s,p,bytes);
        }

        private String type(int id) {
            check(id>=0 && id<types);
            PoolText t=text(in.index(typeIds+4*id));
            if(t==null || !t.text().startsWith("L") || !t.text().endsWith(";")) return null;
            return t.text().substring(1,t.text().length()-1).replace('/','.');
        }

        private void describeTypes(int from,int end) {
            for(int i=from;i<Math.min(end,types);i++) {
                Input.cancel();
                int p=typeIds+4*i;
                String name=type(i);
                if(name==null || name.lastIndexOf('.')<=0) continue;
                String ns=name.substring(0,name.lastIndexOf('.'));
                if(namespaces.size()<384 && namespaces.add(ns)) in.symbol("NAMESPACE","dex.typeId",ns,p,4);
                for(String library:LIBRARIES) {
                    if((ns.equals(library) || ns.startsWith(library) && ns.charAt(library.length())=='.')
                            && libraries.add(library))
                        in.add("LIBRARY","dex.package",library,p,4,"STRUCTURED",ns,"POSSIBLE");
                }
            }
        }

        void emit() {
            in.meta("dex.stringIds",strings,56,4);
            in.meta("dex.typeIds",types,64,4);
            in.meta("dex.methodIds",methods,88,4);
            in.meta("dex.classDefs",classes,96,4);
            boolean omitted=false;
            for(int i=0;i<Math.min(384,classes);i++) {
                Input.cancel();
                int p=classDefs+i*32;
                String name=type(in.index(p));
                if(name!=null) in.symbol("CLASS","dex.classDef",name,p,32);
                else omitted=true;
            }
            describeTypes(0,384);
            for(int i=0;i<Math.min(512,methods);i++) {
                Input.cancel();
                int p=methodIds+8*i;
                String owner=type(in.u16(p));
                PoolText name=text(in.index(p+4));
                if(owner!=null && name!=null) in.symbol("METHOD","dex.methodId",owner+"::"+name.text(),p,8);
                else omitted=true;
            }
            for(int i=0;i<Math.min(256,strings);i++) {
                Input.cancel();
                PoolText t=text(i);
                if(t!=null) in.literal("DEX_STRING",t.text(),t.offset(),t.bytes(),"MUTF-8");
                else omitted=true;
            }
            // Keep the basic sample even when later type or string data lies outside the prefix.
            describeTypes(384,TYPE_LIMIT);
            int extra=0;
            for(int i=256;i<Math.min(STRING_LIMIT,strings) && extra<EXTRA_URLS;i++) {
                Input.cancel();
                PoolText t=text(i,true);
                if(t!=null) {
                    in.literal("DEX_STRING",t.text(),t.offset(),t.bytes(),"MUTF-8");
                    extra++;
                }
            }
            if(omitted) in.warning("FIELD_OMITTED");
            if(classes>384 || types>384 || methods>512 || strings>256) in.warning("ROW_LIMIT");
        }
    }

    static void attr(Input in,String element,String key,String value,int p,int bytes) {
        String field=switch(element) {
            case "manifest" -> switch(key) {
                case "package","split","versionName","versionCode","versionCodeMajor","configForSplit" -> key;
                default -> null;
            };
            case "application" -> switch(key) {
                case "label","networkSecurityConfig","usesCleartextTraffic" -> key;
                case "name" -> "application";
                default -> null;
            };
            case "uses-sdk" -> switch(key) {
                case "minSdkVersion","targetSdkVersion","maxSdkVersion" -> key;
                default -> null;
            };
            case "uses-permission","uses-permission-sdk-23" -> key.equals("name")?"permission":null;
            case "uses-split","activity","activity-alias","service","receiver","provider","uses-library" ->
                    key.equals("name")?element:null;
            case "data" -> key.equals("scheme") || key.equals("host")?"intent."+key:null;
            case "base-config","domain-config" -> key.equals("cleartextTrafficPermitted")?key:null;
            case "domain" -> key.equals("includeSubdomains")?key:null;
            case "certificates" -> key.equals("src") || key.equals("overridePins")?"certificates."+key:null;
            case "pin-set" -> key.equals("expiration")?"pinSetExpiration":null;
            case "meta-data" -> key.equals("name")?"metadataName":key.equals("resource")?"metadataResource":null;
            default -> null;
        };
        if(field!=null && value!=null) in.meta("android."+field,value,p,bytes);
    }

    static boolean androidNamespace(String namespace) {
        return namespace==null || namespace.isEmpty() || namespace.equals("http://schemas.android.com/apk/res/android");
    }

    static Detection binaryXml(Input in) {
        in.mark("AXML","CONFIG");
        int end=in.index(4);
        check(end==in.size);
        in.span(0,end);
        int chunks=0,attributes=0;
        Pool pool=null;
        Deque<String> stack=new ArrayDeque<>();
        String root=null;
        for(int p=8;p<end;) {
            Input.cancel();
            if(++chunks>16384) throw new Input.Bad("ROW_LIMIT");
            int type=in.u16(p),header=in.u16(p+2),size=in.index(p+4);
            check(header>=8 && size>=header && size<=end-p);
            int ext=p+header;
            if(type==1) {
                check(pool==null && header>=28);
                pool=new Pool(in,p,header,size);
            } else if(type==0x102) {
                check(header>=16 && pool!=null && size-header>=20 && stack.size()<64);
                String element=pool.get(in.index(ext+4));
                check(!element.isEmpty());
                if(stack.isEmpty()) {
                    check(root==null);
                    root=element;
                    if(root.equals("manifest")) in.mark("AXML","MANIFEST");
                    in.meta("xml.root",root,ext+4,4);
                }
                stack.push(element);
                int start=in.u16(ext+8),stride=in.u16(ext+10),count=in.u16(ext+12);
                check(start>=20 && stride>=20 && start+(long)count*stride<=size-header);
                if(count>256 || (attributes+=count)>16384) throw new Input.Bad("ROW_LIMIT");
                for(int i=0;i<count;i++) {
                    int a=ext+start+i*stride;
                    int ns=in.i32(a);
                    String key=pool.get(in.index(a+4));
                    int raw=in.i32(a+8),kind=in.u8(a+15),n=in.i32(a+16);
                    check(in.u16(a+12)==8);
                    if(!root.equals("manifest") && !root.equals("network-security-config")) {
                        if(kind==3) {
                            Android.Literal literal=pool.literal(n);
                            if(literal!=null && literal.text().contains("://"))
                                in.literal("AXML_STRING",literal.text(),literal.offset(),literal.bytes(),literal.encoding());
                        }
                        continue;
                    }
                    if(ns!=-1 && !androidNamespace(pool.get(ns))) continue;
                    String value=switch(kind) {
                        case 3 -> pool.get(n);
                        case 1 -> "@0x"+Integer.toHexString(n);
                        case 16,17 -> Integer.toUnsignedString(n);
                        case 18 -> Boolean.toString(n!=0);
                        default -> raw!=-1 ? pool.get(raw):null;
                    };
                    attr(in,element,key,value,a,stride);
                }
            } else if(type==0x103) {
                check(pool!=null && header>=16 && size-header>=8 && !stack.isEmpty());
                check(stack.pop().equals(pool.get(in.index(ext+4))));
            } else if(type==0x104 && "network-security-config".equals(root) && "domain".equals(stack.peek())) {
                check(pool!=null && header>=16 && size-header>=12);
                Literal literal=pool.literal(in.index(ext));
                if(literal==null) throw new Input.Bad("FIELD_OMITTED");
                in.add("METADATA","android.domain",literal.text().strip(),literal.offset(),literal.bytes(),
                        literal.encoding(),"AXML domain","CONFIRMED");
            }
            p+=size;
        }
        check(root!=null && stack.isEmpty());
        return in.done();
    }

    record Literal(String text,int offset,int bytes,String encoding) {}

    /** String pool shared by the table and compiled XML. Keep byte positions of the actual encoded contents. */
    static final class Pool {
        private final Input in;
        private final int offsets,count,start,end;
        private final boolean utf8;
        Pool(Input in,int p,int header,int size) {
            this.in=in;
            count=in.index(p+8);
            utf8=(in.i32(p+16)&256)!=0;
            int data=in.index(p+20),styles=in.index(p+24);
            check(header+4L*(count+in.u32(p+12))<=data && data<=size
                    && (styles==0 || styles>=data && styles<=size));
            offsets=p+header;
            start=p+data;
            end=p+(styles==0?size:styles);
        }
        String get(int id) {
            Literal result=literal(id);
            if(result==null) throw new Input.Bad("FIELD_OMITTED");
            return result.text();
        }
        Literal literal(int id) {
            check(id>=0 && id<count);
            int off=in.index(offsets+4*id);
            check(off<end-start);
            int q=start+off;
            if(utf8) {
                check(q<=end-3);
                int chars=in.u8(q++);
                if((chars&128)!=0) chars=((chars&127)<<8)|in.u8(q++);
                int bytes=in.u8(q++);
                if((bytes&128)!=0) bytes=((bytes&127)<<8)|in.u8(q++);
                check(q+bytes<end && in.u8(q+bytes)==0);
                if(chars>512 || bytes>2048) return null;
                String value;
                String encoding="UTF-8";
                try { value=in.utf8(q,bytes); }
                catch(Input.Bad ex) {
                    // Older Android encoders store supplementary characters as surrogate pairs in MUTF-8.
                    if(bytes>1536) throw ex;
                    value=in.modifiedUtf8(q,bytes);
                    encoding="MUTF-8";
                    check(StandardCharsets.UTF_16LE.newEncoder().canEncode(value));
                }
                check(value.length()==chars);
                return new Literal(value,q,bytes,encoding);
            }
            int n=in.u16(q);
            q+=2;
            if((n&32768)!=0) {
                n=((n&32767)<<16)|in.u16(q);
                q+=2;
            }
            check(q+2L*n+2<=end && in.u16(q+2*n)==0);
            if(n>512) return null;
            try {
                String value=StandardCharsets.UTF_16LE.newDecoder()
                        .decode(java.nio.ByteBuffer.wrap(in.b,q,2*n)).toString();
                return new Literal(value,q,2*n,"UTF-16LE");
            } catch(java.nio.charset.CharacterCodingException failure) {
                throw new Input.Bad("INVALID_STRUCTURE");
            }
        }
    }
}
