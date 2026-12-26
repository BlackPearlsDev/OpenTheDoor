import java.io.*;
import java.util.*;
import openthedoor.scan.Analysis.*;
import openthedoor.scan.signals.Signals;
import static java.nio.charset.StandardCharsets.UTF_8;

class SignalCorpus {
    record Sample(byte[] bytes,Set<String> truth) {}
    static Sample text(String s,String... truth) {return new Sample(s.getBytes(UTF_8),Set.of(truth));}
    static Sample damaged(String s,String... truth) throws IOException {
        var b=new ByteArrayOutputStream();
        byte[] bad={(byte)0x80,(byte)0xff,2,1,7,(byte)0xf7,3};
        b.write(bad); b.write(s.getBytes(UTF_8)); b.write(bad);
        return new Sample(b.toByteArray(),Set.of(truth));
    }
    public static void main(String[] args) throws Exception {
        var cases=List.of(
            text("x.ua ::1","x.ua","::1"),
            text("server_url=play.test:3000","play.test:3000"),
            text("https://alpha.example.test/login","https://alpha.example.test/login","alpha.example.test"),
            text("route=/api/asset","/api/asset"),
            text("ip=[2001:db8::1]:65535","[2001:db8::1]:65535"),
            text("host=android.com","android.com"),
            text("api.example.test\0","api.example.test"),
            damaged("x.ua\0","x.ua"),
            damaged("host=x.ua","x.ua"),
            damaged("\"x.ua\"","x.ua"),
            damaged("x.ua:443","x.ua:443"),
            damaged("api.example.test","api.example.test"),
            damaged("https://x.ua","https://x.ua","x.ua"),
            damaged("203.0.113.1","203.0.113.1"),
            damaged("2001:db8::1","2001:db8::1"),
            damaged("x.ua","x.ua"),
            text("System.Net android.net namespace sample.test client.test()"),
            text("badhttps://invalid.example.org/api xyz-ws://hidden.test:80/ grpcs://[::1]:000999"),
            text("https://example.test:0/ https://:8080/example.test [::1]:oops [::1]:65536"),
            text("300.1.1.1 ::ffff:192.168.01.1 [::ffff:192.168.001.1] [::1 2001:db8::1%scope"),
            text("path=/api/asset file=/v3/local url=script.js api=data.json /v2/data\\assets C:\\api\\service local/api/resource"),
            text("éhidden.org é/v2/game hidden.testé version=1.2.3.4"));
        int n=0,tp=0,fp=0,fn=0,frags=0;
        var scanner=new Signals();
        for (var c:cases) {
            var facts=new ArrayList<Fact>();
            scanner.extract("test.bin",new ByteArrayInputStream(c.bytes),Options.DEFAULT,facts::add);
            var expected=new HashSet<>(c.truth);
            n++;
            for(var e:scanner.classify(List.copyOf(facts),Options.DEFAULT,facts::add)) {
                if (expected.remove(e.value())) tp++; else {fp++; System.out.println("FP #"+n+" "+e.value());}
            }
            for(var missed:expected) {
                fn++;
                boolean retained=facts.stream().anyMatch(f->f.kind().equals("FRAGMENT")&&f.value().equals(missed));
                if(retained)frags++;
                System.out.println("FN #"+n+" "+missed+" retained="+retained);
            }
        }
        System.out.printf(Locale.ROOT,"cases=%d TP=%d FP=%d FN=%d retained=%d precision=%.5f recall=%.5f%n",n,tp,fp,fn,frags,1d*tp/(tp+fp),1d*tp/(tp+fn));
    }
}
