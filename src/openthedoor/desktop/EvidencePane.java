package openthedoor.desktop;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.Fact;
import openthedoor.storage.Research;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;

/** Three views of the same observations. Filtering runs off the JavaFX thread. */
final class EvidencePane {
    record Query(String text, boolean regex, String category) {}
    private static final Set<String> TECH = Set.of("ENGINE", "PROTOCOL", "LIBRARY", "ASSEMBLY", "WARNING");
    private static final Set<String> STRING_KEYS = Set.of("TEXT", "CONFIG", "SYMBOL", "ADDRESS",
            "AXML_STRING", "ARSC_STRING", "DEX_STRING", "IL2CPP_LITERAL", "CLI_LITERAL", "JVM_LITERAL");
    private final Research.Run run;
    private final Consumer<String> openFile;
    private final Workspace ui;
    private final Analysis data;
    private final long runId;
    private final boolean strings, technology;
    private String path;
    private final Consumer<Query> export;
    private final ExplorerControls<Fact> grid;
    private final CheckBox regex;
    private final ComboBox<String> kind;
    private final ComboBox<String> status;
    private final TextField search;

    EvidencePane(Workspace ui, Research.Run run, String mode, String initial, String path,
                 String initialKind, Consumer<Query> export, Consumer<String> openFile) {
        this.ui = ui;
        this.run = run;
        this.data = run.data();
        this.runId = run.id();
        this.openFile = openFile;
        this.path = path;
        this.export = export;
        this.strings = mode.equals("strings");
        this.technology = mode.equals("technologies");
        grid = new ExplorerControls<>(ui, mode + "Table", "noRows");
        search = grid.search(initial, strings ? "stringSearch" : "factSearch", s -> {});
        regex = new CheckBox(t("regex"));
        regex.setId("regex");
        regex.setTooltip(new Tooltip(t("regexHint")));
        var types = data.facts().stream().filter(this::accept)
                .map(f -> strings ? f.key() : f.kind()).distinct().sorted().toList();
        kind = choices(ui, mode + "Kind", "allTypes", types, k -> strings ? stringType(k) : t("kind." + k));
        if (types.contains(initialKind)) kind.setValue(initialKind);
        status = choices(ui, mode + "Status", "allStatuses",
                List.of("CONFIRMED", "LIKELY", "POSSIBLE", "UNKNOWN", "REFUTED"), c -> t("status." + c));
    }

    private boolean accept(Fact f) {
        if (strings) return "STRING".equals(f.kind());
        return !technology || TECH.contains(f.kind());
    }

    private String t(String key) { return ui.t(key); }
    private String stringType(String code) { return STRING_KEYS.contains(code) ? t("string." + code) : code; }

    Node view() {
        var tools = row(8, search, kind);
        if (strings) {
            var save = button(t("exportStrings"), () -> export.accept(query()), "compact");
            save.setId("exportStrings");
            save.disableProperty().bind(grid.pager.disableProperty()
                    .or(javafx.beans.binding.Bindings.isEmpty(grid.table.getItems())));
            tools.getChildren().addAll(regex, save);
        } else tools.getChildren().add(status);
        kind.setOnAction(e -> grid.reset());
        status.setOnAction(e -> grid.reset());
        regex.setOnAction(e -> grid.reset());

        var info = detail(ui, "evidence");
        grid.table.getItems().addListener((javafx.collections.ListChangeListener<Fact>) change -> {
            if (!grid.table.getItems().isEmpty()) grid.table.getSelectionModel().selectFirst();
        });
        info.setId(grid.table.getId() + "-detail");
        VBox.setVgrow(info, Priority.ALWAYS);
        var heading = label(t("evidence"), "section");
        var verdict = label("", "muted");
        grid.table.getSelectionModel().selectedItemProperty().addListener((o, old, f) -> {
            heading.setText(t(f == null ? "evidence" : "kind." + f.kind()));
            verdict.setText(f == null ? "" : t("status." + f.status()));
            verdict.getStyleClass().setAll("label", f != null && f.status().equals("CONFIRMED") ? "success" : "warning");
            info.setText(f == null ? "" : describe(f));
        });
        var pin = button(t("inqPin"), () -> {
            var fact = grid.selected();
            int position = data.facts().indexOf(fact);
            String title = t("kind." + fact.kind()) + "   #" + runId + " · " + (position + 1);
            var book = new openthedoor.storage.Inquiries(ui.store(), ui.project());
            ui.async(() -> book.pin(runId, position, title), id -> ui.navigate("investigation"));
        }, "compact");
        pin.setId("pinFact");
        pin.disableProperty().bind(grid.table.getSelectionModel().selectedItemProperty().isNull());
        var locate = button(t("sourceFile"), () -> openFile.accept(grid.selected().path()), "compact");
        locate.setId("locate-" + grid.table.getId());
        locate.disableProperty().bind(pin.disableProperty());
        var actions = new FlowPane(5, 5, locate, pin, button(t("investigation"), () -> ui.navigate("investigation"), "compact"));
        var details = new VBox(7, row(5, heading, space(), verdict), info, actions);
        details.getStyleClass().add("inspection");
        details.setMinWidth(196);
        if (strings) {
            grid.column(null, t("kind"), 110, f -> stringType(f.key()));
            grid.column(null, t("encoding"), 98, f -> encoding(ui, f.encoding()));
        } else {
            grid.column(null, t("kind"), 126, f -> t("kind." + f.kind()));
            grid.column(null, t("key"), 125, this::key);
        }
        grid.column(null, t("factValue"), 213, f -> value(f).replace('\n', ' ').replace('\r', ' '));
        var list = new VBox(6, grid.table, grid.pager);
        list.setMinWidth(280);
        var split = new SplitPane(list, details);
        split.setDividerPositions(0.61);
        VBox.setVgrow(split, Priority.ALWAYS);
        var body = new VBox(7);
        if (technology) {
            var candidates = data.facts().stream().filter(f -> "ENGINE".equals(f.kind()) && !"Unknown".equals(f.key()))
                    .map(f -> engineName(ui, f.key()) + " · " + t("status." + f.status()))
                    .distinct().limit(4).collect(java.util.stream.Collectors.joining("     /     "));
            if (!candidates.isEmpty()) body.getChildren().add(label(candidates, "section"));
            var hint = note(t("techHint"));
            hint.setMinHeight(Region.USE_PREF_SIZE);
            body.getChildren().add(hint);
        }
        if (!path.isEmpty()) {
            var restriction = row(8, label(displayPath(ui, path), "mono", "muted"), space());
            restriction.getChildren().add(button(t("clearPath"), () -> {
                path = "";
                body.getChildren().remove(restriction);
                grid.reset();
            }, "compact"));
            body.getChildren().add(restriction);
        }
        body.getChildren().addAll(tools, split);
        grid.load(this::load);
        return body;
    }

    private Query query() { return new Query(search.getText(), regex.isSelected(), kind.getValue()); }

    private void load() {
        int offset = grid.offset();
        String scope = path, certainty = status.getValue();
        var query = query();
        grid.request(() -> {
            if (strings) {
                try {
                    return page(Research.strings(data, query.text(), query.regex(), query.category()), offset);
                } catch (IllegalArgumentException | com.google.re2j.PatternSyntaxException invalid) {
                    return new ExplorerControls.Rows<>(List.of(), 0, "invalidQuery");
                }
            }
            String term = query.text().strip().toLowerCase(Locale.ROOT);
            var results = data.facts().stream().filter(this::accept)
                    .filter(f -> scope.isEmpty() || scope.equals(f.path()))
                    .filter(f -> query.category().isEmpty() || query.category().equals(f.kind()))
                    .filter(f -> certainty.isEmpty() || certainty.equals(f.status()))
                    .filter(f -> matches(term, f.key(), f.value(), f.path(), f.context(), f.encoding(), f.analyzer(), f.analyzerVersion()))
                    .toList();
            if (technology) results = results.stream().sorted(java.util.Comparator.comparingInt(f -> switch (f.kind()) {
                case "ENGINE" -> 0;
                case "PROTOCOL" -> 1;
                case "WARNING" -> 2;
                default -> 3;
            })).toList();
            if (!technology && !term.isEmpty()) results = results.stream().sorted(java.util.Comparator
                    .comparingInt(f -> f.value().equalsIgnoreCase(term) ? 0 : 1)).toList();
            return page(results, offset);
        });
    }

    private String key(Fact fact) {
        if (fact.kind().equals("ENGINE")) return engineName(ui, fact.key());
        if (fact.kind().equals("SCOPE")) return ui.translated("kind.", fact.key());
        if (fact.kind().equals("STRING")) return stringType(fact.key());
        return fact.key();
    }

    private String value(Fact fact) {
        if (fact.kind().equals("WARNING")) return warning(ui, fact);
        if (fact.kind().equals("SCOPE")) return t("analysisDisabled");
        if (!fact.kind().equals("ENGINE")) return fact.value();
        if (fact.key().equals("Unknown")) return t("unknownEngine");
        return fact.value().replace("PRIMARY?", t("enginePrimary")).replace("RUNTIME", t("engineRuntime"))
                .replace("ASSET", t("engineAsset")).replace("COMPONENT", t("engineComponent"))
                .replace("UNKNOWN", "—");
    }

    private String describe(Fact f) {
        String client = run.name().isBlank() ? t("sampleName") : run.name();
        String module = f.analyzer().isBlank() ? t("unrecorded") : f.analyzer() + "  " + f.analyzerVersion();
        StringBuilder text = new StringBuilder(key(f)).append("\n").append(value(f))
                .append("\n\n").append(t("staticEvidence")).append("   ·   #").append(runId)
                .append("\n").append(ExplorerControls.date(run.created()));
        if (run.cached()) text.append("   ·   ").append(t("cacheHit"));
        text.append("\n").append(client).append("\n").append(displayPath(ui, f.path()))
                .append("\n").append(t("reader")).append("   ").append(module)
                .append("\n").append(t("offset")).append("   ");
        if (f.offset() >= 0) text.append(f.offset()).append("   (0x").append(Long.toHexString(f.offset())).append(")");
        else text.append(t("unrecorded"));
        if (f.length() > 0) text.append("\n").append(t("length")).append("   ").append(f.length());
        if (!f.encoding().isBlank()) text.append("\n").append(t("encoding")).append("   ").append(encoding(ui, f.encoding()));
        if (!f.context().isBlank() && !"UNKNOWN".equals(f.context()))
            text.append("\n").append(t("endpointContext")).append("   ").append(ui.translated("context.", f.context()));
        data.artifacts().stream().filter(a -> a.path().equals(f.path())).findFirst().ifPresent(file -> {
            text.append("\n\n").append(format(ui, file.format())).append(" · ").append(t("support." + file.support()));
            if (!file.cpu().isBlank() && !"UNKNOWN".equals(file.cpu())) text.append("\nCPU   ").append(file.cpu());
            text.append("\nSHA-256\n").append(file.sha256());
        });
        if ("ENDPOINT".equals(f.kind())) {
            data.endpoints().stream().filter(e -> e.value().equals(f.value())).findFirst().ifPresent(e -> {
                text.append("\n\n").append(t("suggestedRole")).append("   ")
                        .append(ui.translated("endpointClass.", e.category())).append("   ·   ")
                        .append(ui.translated("status.", e.status())).append("\n")
                        .append(new EndpointPane(ui).reason(e.reason()));
            });
            text.append("\n").append(t("literalHint"));
        }
        if ("WARNING".equals(f.kind())) text.append("\n").append(f.value());
        if ("FRAGMENT".equals(f.kind())) text.append("\n\n").append(t("fragmentHint"));
        return text.toString();
    }
}
