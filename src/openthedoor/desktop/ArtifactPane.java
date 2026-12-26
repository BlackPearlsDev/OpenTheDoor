package openthedoor.desktop;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import openthedoor.scan.Analysis;
import openthedoor.scan.Analysis.Artifact;
import openthedoor.scan.Analysis.Fact;

import java.util.*;
import java.util.function.Consumer;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;

/** A virtual file tree. Only expanded folders get TreeItems. No filesystem operations. */
final class ArtifactPane {
    private static final List<String> FILTERS = List.of("INTERESTING", "CONFIG", "NATIVE", "ASSEMBLY", "METADATA",
            "NETWORK", "MANIFEST", "ENDPOINT", "ARCHIVE", "CODE", "RESOURCE", "OTHER");
    private final Workspace ui;
    private final Analysis data;
    private final Consumer<String> inspect;
    private final TreeView<Entry> tree = new TreeView<>();
    private final ComboBox<String> kind;
    private final TextField search = new TextField(), extension = new TextField();
    private final TextArea info, text, hex;
    private final Button open;
    private final Label count = label("", "muted");
    private Map<String, List<Fact>> observations;
    private long revision;

    ArtifactPane(Workspace ui, Analysis data, Consumer<String> inspect) {
        this.ui = ui;
        this.data = data;
        this.inspect = inspect;
        kind = choices(ui, "artifactKind", "allTypes", FILTERS, c -> t("kind." + c));
        info = detail(ui, "fileDetails");
        info.setId("fileDetails");
        text = detail(ui, "textPreview");
        text.setId("fileText");
        hex = detail(ui, "hexPreview");
        hex.setId("fileHex");
        text.getStyleClass().add("mono");
        hex.getStyleClass().add("mono");
        open = button(t("inspect"), () -> this.inspect.accept(selected().path()), "compact");
        open.setId("fileInspect");
        open.setDisable(true);
    }

    private String t(String key) { return ui.t(key); }

    Node view(String focus) {
        if (!focus.isEmpty()) search.setText(focus);
        search.setId("artifactSearch");
        search.setPromptText(t("fileSearch"));
        search.setAccessibleText(t("fileSearch"));
        extension.setId("artifactExtension");
        extension.setPrefColumnCount(8);
        extension.setPromptText(t("extension"));
        extension.setAccessibleText(t("extension"));
        var pause = new PauseTransition(Duration.millis(250));
        pause.setOnFinished(e -> { if (tree.getScene() != null) refresh(); });
        for (var field : List.of(search, extension)) {
            field.textProperty().addListener((o, a, b) -> pause.playFromStart());
            field.setOnAction(e -> {
                pause.stop();
                refresh();
            });
        }
        kind.setOnAction(e -> refresh());
        HBox.setHgrow(search, Priority.ALWAYS);
        tree.setId("artifactTree");
        tree.setMinWidth(190);
        tree.setAccessibleText(t("artifacts"));
        tree.setCellFactory(view -> new TreeCell<>() {
            private final Node folder = icon("folder");
            @Override protected void updateItem(Entry entry, boolean empty) {
                super.updateItem(entry, empty);
                getStyleClass().remove("marked");
                setGraphic(null);
                setText(null);
                setTooltip(null);
                if (empty || entry == null) return;
                setText(entry.name());
                if (entry.file() == null || !entry.children().isEmpty()) setGraphic(folder);
                if (entry.file() != null) {
                    var file = entry.file();
                    if (file.interesting()) getStyleClass().add("marked");
                    setTooltip(new Tooltip(displayPath(ui, file.path()) + "   ·   " + format(ui, file.format())));
                }
            }
        });
        tree.getSelectionModel().selectedItemProperty().addListener((o, previous, current) -> describe(selected()));
        var tabs = new TabPane(new Tab(t("fileDetails"), info), new Tab(t("textPreview"), text), new Tab(t("hexPreview"), hex));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getStyleClass().add("research");
        tabs.setId("previewTabs");
        VBox.setVgrow(tabs, Priority.ALWAYS);
        var preview = new VBox(7, tabs, row(6, label(t("previewLimit"), "muted"), space(), open));
        preview.setMinWidth(285);
        var left = new VBox(7, tree, count);
        VBox.setVgrow(tree, Priority.ALWAYS);
        var split = new SplitPane(left, preview);
        split.setDividerPositions(0.39);
        VBox.setVgrow(split, Priority.ALWAYS);
        count.setText(t("workingLocal"));
        ui.async(() -> {
            Map<String, List<Fact>> index = new HashMap<>();
            for (var fact : data.facts()) index.computeIfAbsent(fact.path(), p -> new ArrayList<>()).add(fact);
            return index;
        }, index -> {
            observations = index;
            refresh(focus);
        }, () -> count.setText(t("explorerReadError")));
        var clear = button(t("clearPath"), () -> {
            search.clear();
            extension.clear();
            kind.getSelectionModel().selectFirst();
            pause.stop();
            refresh();
        }, "compact");
        clear.setId("clearArtifact");
        clear.disableProperty().bind(search.textProperty().isEmpty().and(extension.textProperty().isEmpty())
                .and(kind.valueProperty().isEqualTo("")));
        return new VBox(8, row(8, search, extension, kind, clear), split);
    }

    private Artifact selected() {
        var item = tree.getSelectionModel().getSelectedItem();
        return item == null ? null : item.getValue().file();
    }

    private void refresh() { refresh(""); }

    private void refresh(String focus) {
        if (observations == null) return;
        long ticket = ++revision;
        String term = search.getText().strip().toLowerCase(Locale.ROOT);
        String ext = extension.getText().strip().toLowerCase(Locale.ROOT);
        String suffix = ext.isEmpty() || ext.startsWith(".") ? ext : "." + ext;
        String group = kind.getValue();
        boolean filtered = !(term.isEmpty() && ext.isEmpty() && group.isEmpty());
        ui.async(() -> data.artifacts().stream().filter(file -> {
            if (!focus.isEmpty()) return file.path().equals(focus);
            String name = file.path().toLowerCase(Locale.ROOT);
            if (!name.contains(term) || !name.endsWith(suffix)) return false;
            var facts = observations.getOrDefault(file.path(), List.of());
            return switch (group) {
                case "" -> true;
                case "INTERESTING" -> file.interesting();
                case "ENDPOINT" -> facts.stream().anyMatch(f -> f.kind().equals("ENDPOINT"));
                case "NETWORK" -> facts.stream().anyMatch(f -> f.kind().equals("PROTOCOL")
                        || f.kind().equals("ENDPOINT") || f.key().equals("android.networkSecurityConfig"));
                case "METADATA" -> file.category().equals(group) || facts.stream().anyMatch(f -> f.kind().equals(group));
                default -> file.category().equals(group);
            };
        }).sorted(Comparator.comparing(Artifact::path)).toList(), files -> {
            if (ticket != revision) return;
            var top = files.stream().filter(f -> f.path().equals("@")).findFirst().orElse(null);
            var contents = filtered ? files : files.stream().filter(f -> !f.path().equals("@")).toList();
            var root = new Branch(new Entry(t("inputFile") + "  ·  " + format(ui, data.format()), filtered ? null : top,
                    contents, 0), filtered);
            tree.setRoot(root);
            tree.setShowRoot(!filtered);
            root.setExpanded(true);
            count.setText(files.size() + " / " + data.artifacts().size() + "   ·   " + t("markedHint"));
            if (files.isEmpty()) describe(null);
            else tree.getSelectionModel().selectFirst();
        });
    }

    private void describe(Artifact file) {
        open.setDisable(file == null || !observations.containsKey(file.path()));
        if (file == null) {
            for (var field : List.of(info, text, hex)) field.clear();
            return;
        }
        var details = new StringBuilder(displayPath(ui, file.path())).append("\n\n")
                .append(format(ui, file.format())).append("   ·   ").append(t("kind." + file.category())).append("\n")
                .append(t("support." + file.support()));
        if (!file.cpu().isBlank() && !"UNKNOWN".equals(file.cpu())) details.append("\nCPU    ").append(file.cpu());
        details.append("\n\n").append(t("uncompressed")).append("   ").append(bytes(file.size()))
                .append("\n").append(t("compressed")).append("   ").append(bytes(file.compressed()))
                .append("\n\nSHA-256\n").append(file.sha256());
        var facts = observations.getOrDefault(file.path(), List.of());
        int n = 0;
        for (var fact : facts) {
            if (!fact.kind().equals("METADATA") && !fact.kind().equals("WARNING")) continue;
            if (++n > 40) {
                details.append("\n").append(t("moreFacts"));
                break;
            }
            details.append("\n\n").append(fact.key()).append("    ").append(fact.value());
            if (fact.kind().equals("WARNING")) details.append("\n").append(warning(ui, fact));
        }
        info.setText(details.toString());
        text.setText(file.text().isBlank() ? t("noPreview") : file.text());
        hex.setText(file.hex().isBlank() ? t("noPreview") : file.hex());
    }

    private String bytes(long value) { return value < 0 ? "—" : value + " " + t("bytes").toLowerCase(Locale.ROOT); }

    private record Entry(String name, Artifact file, List<Artifact> children, int start) {}

    private static final class Branch extends TreeItem<Entry> {
        private boolean loaded;
        private final List<Entry> group;

        Branch(Entry value, boolean flat) {
            this(value, flat, List.of());
        }

        private Branch(Entry value, boolean flat, List<Entry> group) {
            super(value);
            this.group = group;
            expandedProperty().addListener((o, old, expanded) -> {
                if (expanded && !loaded) {
                    loaded = true;
                    var entries = group.isEmpty() ? entries(value, flat) : group;
                    if (entries.size() <= 512) {
                        for (var item : entries) getChildren().add(new Branch(item, false));
                    } else {
                        // Batch siblings, never split the contents of an archive across unrelated groups.
                        for (int i = 0; i < entries.size(); i += 512) {
                            int last = Math.min(i + 512, entries.size());
                            var batch = new Entry((i + 1) + " – " + last, null, List.of(), 0);
                            getChildren().add(new Branch(batch, false, entries.subList(i, last)));
                        }
                    }
                }
            });
        }

        @Override public boolean isLeaf() { return group.isEmpty() && getValue().children().isEmpty(); }

        private static List<Entry> entries(Entry entry, boolean flat) {
            var entries = new LinkedHashMap<String, Entry>();
            for (var child : entry.children()) {
                String path = child.path();
                int slash = flat ? -1 : path.indexOf('/', entry.start());
                String name = slash < 0 ? path.substring(entry.start()) : path.substring(entry.start(), slash);
                boolean nested = slash > 0 && name.endsWith("!");
                if (nested) name = name.substring(0, name.length() - 1);
                var existing = entries.computeIfAbsent(name, k -> new Entry(k, null, new ArrayList<>(), slash + 1));
                if (slash < 0) entries.put(name, new Entry(name, child, existing.children(), existing.start()));
                else {
                    existing.children().add(child);
                    if (existing.start() == 0) entries.put(name, new Entry(name, existing.file(), existing.children(), slash + 1));
                }
            }
            return List.copyOf(entries.values());
        }
    }
}
