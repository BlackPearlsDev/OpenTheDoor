package openthedoor.scan;

import openthedoor.scan.Analysis.*;
import openthedoor.scan.Modules.*;
import openthedoor.scan.formats.Formats;
import openthedoor.scan.signals.Signals;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.LongConsumer;

/** One reader, no extraction to disk. Only trusted, explicitly registered modules run. */
public final class UniversalAnalyzer implements ArtifactAnalyzer {
    private static final int PREFIX=16<<20;
    private final Map<String,Component> installed=new LinkedHashMap<>();
    public UniversalAnalyzer() { register(new Formats()); register(new Signals()); }

    public UniversalAnalyzer register(Component module) {
        if (installed.putIfAbsent(module.descriptor().id(),module)!=null)
            throw new IllegalArgumentException("Duplicate analysis module");
        return this;
    }
    public Descriptor descriptor() {
        return new Descriptor("artifact","4",List.of("ZIP","BINARY","TEXT"),List.of("inventory","evidence"),
                List.of("bounded metadata prefix"),List.copyOf(installed.keySet()));
    }
    public List<Descriptor> modules() { return installed.values().stream().map(Component::descriptor).toList(); }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public static void checkpoint() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Analysis cancelled");
    }

    public static String fingerprint(Path file,Options options,LongConsumer progress) throws IOException {
        validate(file,options);
        var digest=sha();
        long bytes=0;
        try (var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer=new byte[65536];
            int n;
            while ((n=in.read(buffer))!=-1) {
                checkpoint();
                bytes+=n;
                if (bytes>options.limits().maxTotalBytes()) throw new IOException("Input size limit exceeded");
                digest.update(buffer,0,n);
                progress.accept(bytes);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void validate(Path file,Options options) throws IOException {
        checkpoint();
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) throw new IOException("Expected a regular file");
        if (Files.size(file)>options.limits().maxTotalBytes()) throw new IOException("Input size limit exceeded");
    }

    @Override public Analysis analyze(Path file,Options options,LongConsumer progress) throws IOException {
        validate(file,options);
        long start=System.nanoTime();
        var run=new Run(options,progress);
        var reader=new ArchiveReader(options.limits(),run);
        try (var input=new BufferedInputStream(Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS),65536)) {
            boolean archive=ArchiveReader.isArchive(input);
            var original=run.wrap("@",input,archive);
            List<String> children=List.of();
            if (archive) children=reader.read(original);
            else {
                run.visit("@",original);
                original.transferTo(OutputStream.nullOutputStream());
            }
            run.finish("@",-1,children);
        }
        checkpoint();
        Artifact root=run.artifacts.removeLast();
        run.artifacts.addFirst(root);
        List<Artifact> files=List.copyOf(run.artifacts);
        // A capped warning must never make an invalid header look like positive evidence.
        var eligible=files.stream().filter(f->!run.unverified.contains(f.path())).toList();
        if (options.metadata()) for (var module:installed.values()) if (module instanceof Formats formats) {
            checkpoint();
            try { formats.resolve(eligible,run.verified(),run.sink(module)); }
            catch (RuntimeException ex) { checkpoint(); run.warning("@",module.descriptor().id(),"METADATA_ERROR"); }
        }
        if (options.engines()) for(var module:installed.values()) if (module instanceof EngineDetector detector) {
            checkpoint();
            try { detector.engines(eligible,run.verified(),run.sink(module)); }
            catch (RuntimeException ex) { run.warning("@",module.descriptor().id(),"ENGINE_ERROR"); }
        }
        // Very short bare literals often occur by accident in opaque binary data.
        // Keep every observation, but never let binary noise alone promote a role.
        Set<String> opaque=new HashSet<>(), ambiguous=new HashSet<>(), contextual=new HashSet<>();
        for (var fileInfo:files) if (fileInfo.support().equals("UNSUPPORTED")) opaque.add(fileInfo.path());
        for (var f:run.facts) if (f.kind().equals("ENDPOINT") && f.value().length()<=7) {
            if (opaque.contains(f.path()) && f.context().isBlank() && Set.of("IP","DOMAIN").contains(f.key()))
                ambiguous.add(f.value());
            else contextual.add(f.value());
        }
        ambiguous.removeAll(contextual);
        Map<String,Endpoint> addresses=new LinkedHashMap<>();
        for(var module:installed.values()) if (module instanceof EndpointClassifier classifier) {
            checkpoint();
            try {
                for (Endpoint address:classifier.classify(List.copyOf(run.facts),options,run.sink(module))) {
                    if (addresses.size()>=options.limits().maxFindings()) { run.limited=true; break; }
                    if (ambiguous.contains(address.value()) && address.port()==null &&
                            (address.reason().equals("LITERAL") || address.reason().equals("LOCAL"))) {
                        address=new Endpoint(address.value(),address.domain(),null,address.transport(),address.category(),
                                "LOW","SHORT_LITERAL","UNKNOWN");
                    }
                    addresses.putIfAbsent(address.value(),address);
                }
            } catch (RuntimeException ex) { run.warning("@",module.descriptor().id(),"CLASSIFIER_ERROR"); }
        }
        if (run.limited) run.warning("@","budget","PARTIAL");
        checkpoint();
        return new Analysis(root.sha256(),root.format(),reader.entries(),
                reader.entries()==0 && !root.category().equals("ARCHIVE") ? root.size():reader.expandedBytes(),
                (System.nanoTime()-start)/1_000_000,run.limited,files,List.copyOf(run.facts),List.copyOf(addresses.values()));
    }

    private final class Run implements ArchiveReader.Inspection, Sink {
        private final Options options;
        private final LongConsumer progress;
        private final Deque<Fact> genericStrings=new ArrayDeque<>();
        private final Deque<Probe> stack=new ArrayDeque<>();
        private final ArrayList<Artifact> artifacts=new ArrayList<>();
        private final Set<Fact> facts=new LinkedHashSet<>();
        private final Map<String,Integer> counts=new HashMap<>();
        private final Set<String> interesting=new HashSet<>();
        private final Set<String> truncated=new HashSet<>();
        private static final Set<String> REPEATED_TABLES=Set.of("cli.method","cli.attribute","cli.typeReference",
                "cli.memberRef","cli.signature","cli.type");
        private final Set<String> unverified=new HashSet<>();
        private int characters, previews;
        private boolean limited;

        Run(Options options,LongConsumer progress) {
            this.options=options;
            this.progress=progress;
            if(!options.metadata()) disabled("METADATA");
            if(!options.engines()) disabled("ENGINE");
            if(!options.protocols()) disabled("PROTOCOL");
            if(options.maxStrings()==0) disabled("STRING");
        }
        private void disabled(String key) {
            add(new Fact("SCOPE",key,"DISABLED","@",-1,0,"","","CONFIRMED"));
        }

        List<Fact> verified() {
            return facts.stream().filter(f->!unverified.contains(f.path())).toList();
        }
        Sink sink(Component module) {
            var d=module.descriptor();
            return f->add(f.by(d.id(),d.version()));
        }
        public boolean add(Fact fact) {
            if (fact.analyzer().isEmpty()) fact=fact.by("artifact","4");
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            if (fact.kind().equals("PROTOCOL") && !options.protocols()) return false;
            if (fact.kind().equals("STRING") && options.maxStrings()==0) return fact.analyzer().equals("openthedoor.formats");
            boolean warning=fact.kind().equals("WARNING");
            int cap=switch(fact.kind()) {
                case "STRING" -> options.maxStrings();
                case "WARNING" -> 256;
                case "ENGINE" -> 128;
                case "PROTOCOL" -> 1024;
                default -> options.limits().maxFindings();
            };
            int n=counts.getOrDefault(fact.kind(),0);
            boolean table=REPEATED_TABLES.contains(fact.key());
            // Leave room for other tables, assemblies, role evidence and engine detection.
            // Skipping surplus rows must not abort the current assembly's other tables.
            if (table && counts.getOrDefault(fact.key(),0)>=6000) {
                truncated.add(fact.path());
                limited=true;
                return true;
            }
            // Generic fragments can exhaust the string quota before a managed assembly arrives.
            // Prefer a decoded field to a generic preview without enlarging the configured budget.
            if (n>=cap && fact.kind().equals("STRING") && fact.analyzer().equals("openthedoor.formats")
                    && !genericStrings.isEmpty() && !facts.contains(fact)) {
                Fact removed=genericStrings.removeLast();
                facts.remove(removed);
                characters-=cost(removed);
                counts.put("STRING",--n);
                limited=true;
            }
            boolean reserved=warning || fact.kind().equals("ENGINE") || fact.kind().equals("ENDPOINT");
            if (n>=cap || (!warning && (facts.size()>=(reserved?80000:76000)
                    || characters>(reserved?12_000_000:11_000_000)))) {
                if(!warning) truncated.add(fact.path());
                if (warning || fact.kind().equals("METADATA")) unverified.add(fact.path());
                limited=true;
                return false;
            }
            if (fact.value().length()>2048 || fact.context().length()>512 || fact.key().length()>256) {
                limited=true;
                fact=new Fact(fact.kind(),clip(fact.key(),256),clip(fact.value(),2048),fact.path(),fact.offset(),
                        fact.length(),fact.encoding(),clip(fact.context(),512),fact.status(),fact.analyzer(),fact.analyzerVersion());
            }
            if (facts.add(fact)) {
                counts.put(fact.kind(),n+1);
                if(table) counts.merge(fact.key(),1,Integer::sum);
                characters+=cost(fact);
                if(fact.kind().equals("STRING") && fact.analyzer().equals("signals")) genericStrings.addLast(fact);
                if (Set.of("ENDPOINT","ENGINE","PROTOCOL","LIBRARY").contains(fact.kind())) interesting.add(fact.path());
            }
            return true;
        }

        private int cost(Fact f) {return f.value().length()+f.key().length()+f.context().length()+f.path().length();}
        void warning(String path,String module,String code) {
            limited=true;
            add(new Fact("WARNING",module,code,path,-1,0,"","", "UNKNOWN"));
        }

        public InputStream wrap(String path,InputStream input,boolean archive) {
            var probe=new Probe(input,archive ? 512 : options.metadata()? PREFIX:8192,stack.isEmpty(),progress,options.limits().maxTotalBytes());
            stack.push(probe);
            return probe;
        }

        public void visit(String path,InputStream data) throws IOException {
            checkpoint();
            for(var component:installed.values()) if (component instanceof StringExtractor extractor) {
                try { extractor.extract(path,data,options,sink(component)); }
                catch (RuntimeException ex) { checkpoint(); warning(path,component.descriptor().id(),"STRINGS_ERROR"); }
                break; // Exactly one module owns the forward-only byte stream.
            }
        }

        public void finish(String path,long compressed,List<String> children) throws IOException {
            checkpoint();
            var probe=stack.pop();
            var prefix=probe.prefix();
            Detection type=new Detection("UNKNOWN","OTHER","UNSUPPORTED","UNKNOWN");
            for(var component:installed.values()) if (component instanceof MetadataExtractor module) {
                checkpoint();
                try {
                    var found=module.inspect(path,prefix,probe.size,children,options.metadata()? sink(component) : f -> false);
                    if (found!=null && (type.format().equals("UNKNOWN") || !found.format().equals("UNKNOWN"))) type=found;
                } catch (RuntimeException ex) { checkpoint(); warning(path,component.descriptor().id(),"METADATA_ERROR"); }
            }
            if (truncated.contains(path) && type.support().equals("STRUCTURE"))
                type=new Detection(type.format(),type.category(),"PARTIAL",type.cpu());
            if (!options.metadata() && !type.format().equals("UNKNOWN") && !type.support().equals("UNSUPPORTED"))
                type=new Detection(type.format(),type.category(),"RECOGNIZED",type.cpu());
            boolean noteworthy=interesting.contains(path) || Set.of("CONFIG","NATIVE","ASSEMBLY","MANIFEST","METADATA").contains(type.category());
            String hex="",text="";
            if (previews<4_000_000) {
                int n=Math.min(512,prefix.length);
                hex=HexFormat.ofDelimiter(" ").formatHex(prefix,0,Math.min(96,n));
                var charset=StandardCharsets.UTF_8;
                if (n>=2 && prefix[0]==-1 && prefix[1]==-2) charset=StandardCharsets.UTF_16LE;
                if (n>=2 && prefix[0]==-2 && prefix[1]==-1) charset=StandardCharsets.UTF_16BE;
                text=new String(prefix,0,n,charset).replaceAll("[\\p{Cc}&&[^\\r\\n\\t]]|\\p{Cf}","·");
                previews+=hex.length()+text.length();
            }
            if (probe.size>prefix.length && prefix.length==PREFIX && !type.category().equals("ARCHIVE"))
                add(new Fact("WARNING","prefix","16 MiB",path,PREFIX,0,"","METADATA_PREFIX","UNKNOWN"));
            artifacts.add(new Artifact(path,type.format(),type.category(),type.support(),type.cpu(),probe.size,compressed,
                    HexFormat.of().formatHex(probe.hash.digest()),text,hex,noteworthy));
        }
    }

    private static String clip(String text,int limit) {
        if(text.length()<=limit) return text;
        return text.substring(0,Character.isHighSurrogate(text.charAt(limit-1))?limit-1:limit);
    }

    /** Hashes both container and contained bytes, with a separate bounded structural prefix. */
    private static final class Probe extends FilterInputStream {
        final MessageDigest hash=sha();
        final int limit;
        final boolean root;
        final LongConsumer progress;
        final long maximum;
        byte[] bytes=new byte[0];
        long size;
        Probe(InputStream in,int limit,boolean root,LongConsumer progress,long maximum) {
            super(in); this.limit=limit; this.root=root; this.progress=progress; this.maximum=maximum;
        }
        public int read(byte[] b,int off,int len) throws IOException {
            checkpoint();
            int n=in.read(b,off,len);
            if(n<=0) return n;
            if (size+n>maximum) throw new IOException("Input size limit exceeded");
            hash.update(b,off,n);
            if (size<limit) {
                int used=(int)size;
                int take=Math.min(n,limit-used);
                if (used+take>bytes.length) bytes=Arrays.copyOf(bytes,Math.min(limit,Math.max(used+take,bytes.length*2)));
                System.arraycopy(b,off,bytes,used,take);
            }
            size+=n;
            if(root) progress.accept(size);
            return n;
        }
        public int read() throws IOException {
            byte[] one=new byte[1];
            return read(one,0,1)<0 ? -1 : one[0]&255;
        }
        byte[] prefix() {return size>=bytes.length?bytes:Arrays.copyOf(bytes,(int)size);}
        public void close() {} // The caller owns the root or enclosing ZIP stream.
    }
}
