package openthedoor.scan;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.function.LongConsumer;

import openthedoor.scan.Analysis.*;

/** Internal contracts only. An input file can never install or select executable code. */
public final class Modules {
    private Modules() {}
    public record Descriptor(String id,String version,List<String> formats,List<String> capabilities,
                             List<String> limitations,List<String> dependencies) {}
    public record Detection(String format,String category,String support,String cpu) {}
    public interface Component { Descriptor descriptor(); }

    @FunctionalInterface public interface Sink { boolean add(Fact fact); }
    public interface ArtifactAnalyzer extends Component {
        Analysis analyze(Path file,Options options,LongConsumer progress) throws IOException;
    }
    public interface MetadataExtractor extends Component {
        Detection inspect(String path,byte[] prefix,long size,List<String> children,Sink sink);
    }
    public interface EngineDetector extends Component {
        void engines(List<Artifact> files,List<Fact> facts,Sink sink);
    }
    public interface StringExtractor extends Component {
        void extract(String path,InputStream data,Options options,Sink sink) throws IOException;
    }
    public interface EndpointClassifier extends Component {
        List<Endpoint> classify(List<Fact> facts,Options options,Sink sink);
    }
    public interface EvidenceProvider extends Component {
        List<Fact> evidence(long run);
    }
    public interface ReportExporter extends Component {
        void export(long run,Path destination,boolean french) throws IOException;
    }
}
