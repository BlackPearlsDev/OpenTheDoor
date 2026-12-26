package openthedoor.desktop;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.Artifact;
import openthedoor.scan.Analysis.Fact;
import openthedoor.scan.Coverage;
import openthedoor.storage.Research.Run;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;

/** Same evidence as the expert view. Advice is conditional on the selected run. */
final class SummaryGuide {
    private static final Set<String> NETWORK = Set.of("HTTP", "TLS", "WebSocket", "TCP", "UDP", "gRPC", "MQTT", "AMF");
    private final Workspace ui;
    private final Run run;
    private final Analysis data;
    private final Coverage coverage;
    private final Consumer<String> locate, inspect;
    private final Set<String> important = new LinkedHashSet<>();
    private final int priorities;
    private final boolean warned;

    SummaryGuide(Workspace ui, Run run, Consumer<String> locate, Consumer<String> inspect) {
        this.ui = ui;
        this.run = run;
        this.data = run.data();
        this.coverage = Coverage.of(data);
        this.locate = locate;
        this.inspect = inspect;
        this.warned = data.facts().stream().anyMatch(f -> f.kind().equals("WARNING"));
        var addresses = data.endpoints().stream().filter(Coverage::priority).map(Analysis.Endpoint::value)
                .collect(Collectors.toSet());
        priorities = addresses.size();
        data.facts().stream().filter(f -> f.kind().equals("ENDPOINT") && addresses.contains(f.value()))
                .map(Fact::path).distinct().limit(3).forEach(important::add);
        data.artifacts().stream().filter(a -> "MANIFEST".equals(a.category()) || "CONFIG".equals(a.category()))
                .map(Artifact::path).limit(3).forEach(important::add);
        data.artifacts().stream().filter(Artifact::interesting).map(Artifact::path).limit(3).forEach(important::add);
    }

    private String t(String key) { return ui.t(key); }

    private String names(Stream<String> names) {
        String result = names.filter(s -> !s.isBlank() && !"UNKNOWN".equals(s)).distinct().limit(5)
                .collect(Collectors.joining(", "));
        return result.isEmpty() ? "—" : result;
    }

    private String platform() {
        return switch (data.format()) {
            case "APK", "APKS", "APKM", "XAPK", "AAB", "DEX", "ARSC", "AXML" -> "Android";
            case "JAR", "CLASS" -> "JVM";
            case "SWF" -> "Flash";
            case "AIR", "AIR_XML" -> "Adobe AIR";
            case "EXE", "DLL", "PE" -> "Windows (PE)";
            case ".NET" -> ".NET";
            default -> {
                if (data.artifacts().stream().anyMatch(a -> "APK".equals(a.format()))) yield "Android";
                if (data.artifacts().stream().anyMatch(a -> "EXE".equals(a.format()))) yield "Windows (PE)";
                yield "—";
            }
        };
    }

    private String technology() {
        var engines = names(data.facts().stream().filter(f -> "ENGINE".equals(f.kind()) && f.value().startsWith("PRIMARY?"))
                .map(f -> engineName(ui, f.key())));
        var cpu = names(data.artifacts().stream().map(Artifact::cpu));
        var protocols = names(data.facts().stream().filter(f -> "PROTOCOL".equals(f.kind()) && NETWORK.contains(f.key()))
                .map(Fact::key));
        return t("platformHint") + "  " + platform() + "    ·    " + t("engineCandidate") + "  " + engines
                + "    ·    CPU  " + cpu + "    ·    " + t("networkCandidate") + "  " + protocols;
    }

    private String counts() {
        return t("fileCount") + "  " + coverage.inventoried() + "   ·   " + t("countRead") + "  " + coverage.analyzed()
                + "   ·   " + t("countPartial") + "  " + coverage.partial() + "   ·   " + t("countIgnored") + "  " + coverage.ignored()
                + "   ·   " + t("countUnsupported") + "  " + coverage.unsupported() + "   ·   " + t("countInvalid") + "  " + coverage.invalid();
    }

    private String next() {
        if (coverage.invalid() > 0) return "checkInvalid";
        if (priorities > 0) return "checkPriority";
        if (warned || data.limited()) return "checkLimits";
        if (!coverage.disabled().isEmpty()) return "checkSettings";
        if (data.endpoints().isEmpty()) return "noAddresses";
        if (data.endpoints().stream().allMatch(e -> e.reason().equals("SHORT_LITERAL"))) return "onlyShort";
        return "checkEvidence";
    }

    VBox header(String stats) {
        String name = Coverage.name(data), version = Coverage.version(data);
        if (name.isBlank()) name = run.name().isBlank() ? t("sampleName") : run.name();
        var client = label(name + (version.isBlank() ? "" : "   ·   " + version), "metric");
        client.setId("clientName");
        client.setTooltip(new Tooltip(client.getText() + "\nSHA-256   " + data.sha256()));
        var title = row(10, client, label(format(ui, data.format()), "muted"), space());
        if (run.cached()) title.getChildren().add(label(t("cacheHit"), "success"));
        var guide = button(t("summaryGuide"), this::guide, "compact");
        guide.setId("summaryGuide");
        title.getChildren().add(guide);
        var measures = note(counts());
        measures.setId("coverage");
        measures.setTooltip(new Tooltip(t("coverageHint")));
        var roles = note(t("priorities") + "  " + priorities + "   ·   " + t("candidateCount") + "  "
                + coverage.backends() + "   ·   " + t("thirdPartyCount") + "  " + coverage.thirdParty());
        roles.getStyleClass().remove("muted");
        roles.setTooltip(new Tooltip(t("priorityMeaning")));
        var caption = label(t("endpoints") + "  " + data.endpoints().size() + "   ·   " + data.durationMs() + " ms", "muted");
        caption.setTooltip(new Tooltip(stats));
        var recommendation = note(t(next()));
        if (coverage.invalid() > 0) recommendation.getStyleClass().add("warning");
        var box = new VBox(4, title, note(technology()), measures, row(8, roles, space(), caption), recommendation);
        box.setMinHeight(Region.USE_PREF_SIZE);
        box.getStyleClass().add("metrics");
        return box;
    }

    FlowPane shortcuts() {
        var actions = new FlowPane(6, 5);
        for (String id : new String[]{"endpoints", "evidence", "artifacts", "comparison", "investigation", "codex"}) {
            var action = button(t(id), () -> {
                switch (id) {
                    case "evidence" -> inspect.accept("");
                    case "artifacts" -> locate.accept("");
                    case "codex" -> ui.projects.codex();
                    default -> ui.navigate(id);
                }
            }, "compact");
            action.setId("summary-" + id);
            actions.getChildren().add(action);
        }
        actions.setAlignment(Pos.CENTER_RIGHT);
        return actions;
    }

    private void guide() {
        var dialog = new Dialog<Void>();
        dialog.setTitle(t("summaryGuide"));
        ExplorerControls.style(ui, dialog);
        var pane = dialog.getDialogPane();
        pane.getButtonTypes().add(new ButtonType(t("guideClose"), ButtonBar.ButtonData.CANCEL_CLOSE));
        var body = new VBox(9, label(t("stepRead"), "section"), note(t(next())), note(t("priorityMeaning")));
        body.setPadding(new Insets(14));
        body.setPrefWidth(560);
        if (!important.isEmpty()) {
            body.getChildren().add(label(t("keyFiles"), "eyebrow"));
            var files = important.stream().limit(3).toList();
            for (String path : files) {
                String name = displayPath(ui, path);
                var action = button(name, () -> { dialog.close(); locate.accept(path); }, "compact");
                action.setTooltip(new Tooltip(name));
                action.setMinWidth(0);
                action.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
                action.setId("guideFile" + files.indexOf(path));
                body.getChildren().add(action);
            }
        }
        body.getChildren().addAll(new Separator(), label(t("stepScope"), "section"), note(counts()), note(t("coverageHint")));
        if (coverage.recognized() > 0) body.getChildren().add(note(t("recognizedOnly") + "  " + coverage.recognized()));
        if (!coverage.disabled().isEmpty()) body.getChildren().add(note(t("analysisDisabled") + "   "
                + coverage.disabled().stream().map(s -> ui.translated("kind.", s)).collect(Collectors.joining(", "))));
        if (!coverage.missing().isEmpty()) body.getChildren().add(note(t("missingReaders") + "   "
                + coverage.missing().stream().map(s -> format(ui, s)).collect(Collectors.joining(", "))));
        if (warned) {
            data.facts().stream().filter(f -> f.kind().equals("WARNING")).map(f -> warning(ui, f))
                    .distinct().limit(2).forEach(s -> body.getChildren().add(note(s)));
            body.getChildren().add(jump(dialog, "WARNING", t("readWarnings")));
        }
        if (coverage.fragments() > 0) body.getChildren().add(jump(dialog, "FRAGMENT",
                t("kind.FRAGMENT") + "  (" + coverage.fragments() + ")"));
        body.getChildren().addAll(new Separator(), label(t("stepConfirm"), "section"), note(t("recordAdvice")));
        if (!data.facts().isEmpty()) body.getChildren().add(jump(dialog, "", t("inspect")));
        var scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(560);
        scroll.setPrefViewportHeight(Math.min(500, ui.stage.getHeight() - 180));
        pane.setContent(scroll);
        dialog.showAndWait();
    }

    private Button jump(Dialog<?> dialog, String kind, String title) {
        var action = button(title, () -> { dialog.close(); inspect.accept(kind); }, "compact");
        action.setId("guide-" + kind);
        return action;
    }
}
