package openthedoor.scan.signals;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;

/** Stateless offline component. Each analysis owns its stream, evidence and rule selection. */
public final class Signals implements StringExtractor,EndpointClassifier {
    private static final Set<String> RAW=Set.of("TEXT","ADDRESS","SYMBOL","CONFIG");
    private static final Set<String> SYMBOLS=Set.of("CLASS","METHOD","NAMESPACE","ASSEMBLY","LIBRARY");

    @Override public Descriptor descriptor() {
        return new Descriptor("signals","4",List.of("ASCII","UTF-8","UTF-16LE","UTF-16BE","BINARY"),
                List.of("strings","endpoints","protocols"),List.of("static heuristics","bounded text windows"),List.of());
    }

    @Override public void extract(String path,InputStream data,Options options,Sink sink) throws IOException {
        new StringStream(path,options,sink).read(data);
    }

    private record Occurrence(String path,long offset,String value) {
        Occurrence(Fact f) { this(f.path(),f.offset(),f.value()); }
    }

    @Override public List<Endpoint> classify(List<Fact> facts,Options options,Sink sink) {
        var rules=new EndpointRules(options);
        Map<String,EndpointRules.Evidence> evidence=new LinkedHashMap<>();
        Set<Occurrence> occurrences=new HashSet<>();
        Map<String,ProtocolHints> hints=new HashMap<>();
        for (Fact fact:facts) {
            checkpoint();
            if (fact.kind().equals("ENDPOINT")) {
                var address=AddressProbe.parse(fact.value());
                if (address!=null) {
                    occurrences.add(new Occurrence(fact));
                    evidence.computeIfAbsent(address.value(),k -> new EndpointRules.Evidence(address)).add(fact);
                }
            } else if (SYMBOLS.contains(fact.kind())) rules.library(fact);
        }
        // Structured strings can be discontiguous or dictionary-encoded. Keep the parent field span
        // rather than fabricating a byte offset inside a transformed value.
        boolean[] full={false};
        for (Fact fact:facts) {
            checkpoint();
            boolean structured=fact.kind().equals("STRING") && !RAW.contains(fact.key());
            boolean metadata=fact.kind().equals("METADATA");
            boolean resource=fact.key().equals("android.resource") && fact.context().contains(" string/");
            if (metadata && fact.key().startsWith("android.") && !fact.key().equals("android.domain")
                    && !fact.key().equals("android.intent.host") && !resource) continue;
            if (!structured && !metadata && !SYMBOLS.contains(fact.kind())) continue;
            if (metadata && fact.key().toLowerCase(java.util.Locale.ROOT).endsWith("version")) continue;
            ProtocolHints protocol=options.protocols()
                    ? hints.computeIfAbsent(fact.path(),p -> new ProtocolHints(p,sink)) : null;
            if (protocol!=null)
                protocol.text(fact.value(),fact.offset(),fact.length(),fact.encoding(),fact.kind());
            if (full[0] || !structured && !metadata) continue;
            String context=metadata ? field(fact,resource) : "";
            AddressProbe.scan(fact.value(),0,fact.value().length(),context,(a,from,to,field) -> {
                if (full[0] || field.equals("CODE_SYMBOL")) return;
                boolean newOccurrence=occurrences.add(new Occurrence(fact.path(),fact.offset(),a.value()));
                if (!newOccurrence) {
                    var existing=evidence.get(a.value());
                    if (existing!=null) existing.structured(fact,field);
                    return;
                }
                Fact endpoint=new Fact("ENDPOINT",a.kind(),a.value(),fact.path(),fact.offset(),fact.length(),
                        fact.encoding(),field.isEmpty() ? fact.key() : field,"CONFIRMED");
                if (!sink.add(endpoint)) { full[0]=true; return; }
                var item=evidence.computeIfAbsent(a.value(),k -> new EndpointRules.Evidence(a));
                item.add(endpoint);
                item.structured(fact,field);
                if (protocol!=null) protocol.uri(a,fact.offset(),fact.length(),fact.encoding());
            });
        }
        List<Endpoint> results=new ArrayList<>(evidence.size());
        for (var entry:evidence.values()) {
            checkpoint();
            results.add(rules.classify(entry));
        }
        return List.copyOf(results);
    }

    private static String field(Fact fact,boolean resource) {
        if (fact.key().equals("android.domain") || fact.key().equals("android.intent.host")) return "HOST";
        if (!resource) return AddressProbe.networkField(fact.key());
        String name=fact.context().substring(fact.context().indexOf(" string/")+" string/".length());
        int end=name.indexOf(' ');
        return AddressProbe.networkField(end<0 ? name : name.substring(0,end));
    }

    private static void checkpoint() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
}
