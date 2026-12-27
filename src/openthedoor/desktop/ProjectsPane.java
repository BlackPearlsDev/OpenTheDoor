package openthedoor.desktop;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;
import openthedoor.config.ServerConfig;
import openthedoor.storage.*;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import static openthedoor.desktop.Controls.*;

final class ProjectsPane {
    private final Workspace ui;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm")
            .withZone(ZoneId.systemDefault());

    ProjectsPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }
    static String date(long time) { return DATE.format(Instant.ofEpochMilli(time)); }

    static String size(long n) {
        if (n < 1048576) return (n + 1023) / 1024 + " KiB";
        return String.format(Locale.ROOT,"%.1f MiB", n / 1048576.0);
    }

    private Button action(String key, Runnable job, String... classes) {
        Button b = button(t(key), job, classes);
        b.setId(key);
        return b;
    }

    Node view() {
        var p = ui.project();
        var store = ui.store();
        var picker = new ComboBox<Project>();
        picker.setId("projectList");
        picker.setMaxWidth(Double.MAX_VALUE);
        picker.setAccessibleText(t("projects"));
        picker.setConverter(display(item -> item.name() + (item.archived() ? " · " + t("archived") : "")
                + "   /   " + item.id().substring(0,8)));
        HBox.setHgrow(picker,Priority.ALWAYS);
        var open = action("openProject", () -> {
            var next = picker.getValue();
            if (next != null) ui.select(() -> next.archived() ? store.archive(next,false) : store.open(next.id()));
        });
        open.setDisable(true);
        picker.valueProperty().addListener((o,old,item) -> {
            open.setDisable(item == null || item.id().equals(p.id()));
            open.setText(t(item != null && item.archived() ? "reactivate" : "openProject"));
        });
        ui.async(store::list, all -> {
            picker.getItems().setAll(all);
            all.stream().filter(x -> x.id().equals(p.id())).findFirst().ifPresent(picker::setValue);
        });
        var bar = row(10,picker,open,action("newProject",() -> edit(null),"primary"));
        var tabs = new TabPane(tab("projectInfo",details(store,p)),tab("projectFiles",references(store,p)),
                tab("projectData",maintenance(store,p)));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs,Priority.ALWAYS);
        return new VBox(14,bar,tabs);
    }

    private Tab tab(String key, Node content) {
        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        var tab = new Tab(t(key),scroll);
        tab.setId(key);
        return tab;
    }

    private Node details(ProjectStore store, Project p) {
        var description = note(p.description().isBlank() ? t("noDescription") : p.description());
        var actions = new FlowPane(8,8,action("editProject",() -> edit(p),"primary"),
                action("duplicate",() -> askName("duplicate",p.name()+" 2", n -> store.duplicate(p,n))),
                action("archiveProject",() -> {
                    if (confirm("archiveProject", t("archiveHint"))) ui.select(() -> {
                        store.archive(p,true);
                        return fallback(store);
                    });
                }),
                action("deleteProject",() -> {
                    if (confirm("deleteProject", p.name() + "\n\n" + t("deleteWarning"))) ui.select(() -> {
                        store.delete(p);
                        return fallback(store);
                    });
                },"danger"));
        actions.getChildren().add(ui.discovery.importButton());
        var controls = panel(12,label(p.name(),"section"),description,
                label(t("created") + "   " + date(p.created()) + "       " + t("modified") + "   " + date(p.modified()),"muted"),
                actions);
        var notes = panel(8,label(t("notes"),"section"),readOnly(p.notes()),
                label(t("hypotheses"),"section"),readOnly(p.hypotheses()));
        return new VBox(12,controls,notes);
    }

    private TextArea readOnly(String text) {
        var area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(2);
        return area;
    }

    private Project fallback(ProjectStore store) {
        return store.list().stream().filter(p -> !p.archived()).findFirst()
                .orElseGet(() -> store.create(t("defaultProject"),""));
    }

    private void askName(String title, String value, Function<String,Project> create) {
        var dialog = new TextInputDialog(value);
        var ok = new ButtonType(t("saveProject"),ButtonBar.ButtonData.OK_DONE);
        var cancel = new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(ok,cancel);
        dialog.setResultConverter(key -> key == ok ? dialog.getEditor().getText() : null);
        style(dialog, title);
        dialog.setContentText(t("projectName"));
        dialog.showAndWait().filter(s -> !s.isBlank()).ifPresent(s -> ui.select(() -> create.apply(s.strip())));
    }

    void edit(Project p) {
        if (!ui.canSwitch()) return;
        var store = ui.store();
        if(p==null && ui.easy()) {
            askName("newProject","",title->store.create(title,""));
            return;
        }
        var dialog = new Dialog<ButtonType>();
        style(dialog,p == null ? "newProject" : "editProject");
        var name = new TextField(p == null ? "" : p.name());
        name.setId("projectName");
        var description = new TextField(p == null ? "" : p.description());
        var notes = new TextArea(p == null ? "" : p.notes());
        notes.setId("projectNotes");
        var hypotheses = new TextArea(p == null ? "" : p.hypotheses());
        for (var area : List.of(notes,hypotheses)) {
            area.setWrapText(true);
            area.setPrefRowCount(3);
        }
        var quota = new TextField(Long.toString((p == null ? Project.DEFAULT_QUOTA : p.quotaBytes()) >> 20));
        quota.setPrefColumnCount(8);
        var hint = note(t("quotaHint"));
        var fields = new VBox(7,label(t("projectName")),name,label(t("description")),description,
                label(t("notes")),notes,label(t("hypotheses")),hypotheses,row(12,label(t("quota")),quota,hint));
        fields.setPrefWidth(530);
        fields.setPadding(new Insets(4,4,8,4));
        var save = new ButtonType(t("saveProject"),ButtonBar.ButtonData.OK_DONE);
        var cancel = new ButtonType(t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(save,cancel);
        dialog.getDialogPane().setContent(fields);
        var accept = dialog.getDialogPane().lookupButton(save);
        accept.setId("saveProject");
        Runnable validate = () -> {
            boolean valid = !name.getText().isBlank() && name.getLength() <= 120 && description.getLength() <= 10000
                    && notes.getLength() <= 100000 && hypotheses.getLength() <= 100000;
            try {
                long n = Long.parseLong(quota.getText());
                valid &= n == 0 || (n >= 16 && n <= 1048576);
            } catch (NumberFormatException e) { valid = false; }
            accept.setDisable(!valid);
        };
        for (TextInputControl field : List.of(name,description,notes,hypotheses,quota)) {
            field.textProperty().addListener((o,a,b) -> validate.run());
        }
        validate.run();
        if (dialog.showAndWait().orElse(cancel) != save) return;
        String title = name.getText().strip(), desc = description.getText(), body = notes.getText(), ideas = hypotheses.getText();
        long bytes = Long.parseLong(quota.getText()) << 20;
        ui.select(() -> store.update(p == null ? store.create(title,desc) : p,title,desc,body,ideas,bytes));
    }

    private Node references(ProjectStore store, Project p) {
        var clients = new ComboBox<ProjectStore.Artifact>();
        clients.setConverter(display(a -> (a.missing() ? t("MISSING")+"   " : "") + a.path().getFileName()));
        clients.setId("clientList");
        clients.setAccessibleText(t("files"));
        clients.setPromptText(t("noClients"));
        clients.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(clients,Priority.ALWAYS);
        var info = note("");
        var check = action("verifyFile", () -> {
            var file = clients.getValue();
            ui.async(() -> store.verify(file), result -> {
                if (clients.getValue() == file) info.setText(t(result) + "\n" + file.path() + "\n" + file.sha256());
            });
        });
        var relink = action("locate",() -> {
            var file = clients.getValue();
            var choice = new FileChooser().showOpenDialog(ui.stage);
            if (choice == null) return;
            ui.async(() -> {
                store.relink(p,file.id(),choice.toPath());
                return store.artifacts(p);
            }, list -> {
                clients.getItems().setAll(list);
                list.stream().filter(a -> a.id()==file.id()).findFirst().ifPresent(clients::setValue);
                ui.log(t("linked"));
            },() -> ui.log(t("hashMismatch")));
        });
        clients.valueProperty().addListener((o,a,b) -> info.setText(b == null ? "" : b.path() + "\n" + b.sha256()));
        check.disableProperty().bind(clients.valueProperty().isNull());
        relink.disableProperty().bind(clients.valueProperty().isNull());
        ui.async(() -> store.artifacts(p), list -> {
            clients.getItems().setAll(list);
            clients.getSelectionModel().selectFirst();
        });
        var history = new ComboBox<ProjectStore.Report>();
        history.setConverter(display(r -> date(r.created()) + "    #" + r.runId() + "    "
                + (r.fileName().isBlank() ? t("sampleName") : r.fileName())));
        history.setId("reportList");
        history.setAccessibleText(t("reports"));
        history.setPromptText(t("noReports"));
        history.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(history,Priority.ALWAYS);
        var show = action("viewReport", () -> {
            var selected = history.getValue();
            ui.async(() -> store.report(p,selected.runId()), text -> {
                var dialog = new Dialog<ButtonType>();
                style(dialog,"reports");
                var area = readOnly(text);
                area.setPrefSize(760,470);
                dialog.getDialogPane().setContent(area);
                dialog.getDialogPane().getButtonTypes().add(ButtonType.OK);
                dialog.showAndWait();
            });
        });
        show.disableProperty().bind(history.valueProperty().isNull());
        ui.async(() -> store.reports(p), list -> {
            history.getItems().setAll(list);
            history.getSelectionModel().selectFirst();
        });
        return new VBox(12,panel(10,label(t("files"),"section"),note(t("referenceHint")),
                row(10,clients,check,relink),info),panel(12,label(t("reports"),"section"),row(10,history,show)));
    }

    private Node maintenance(ProjectStore store, Project p) {
        var usage = note(t("workingLocal"));
        Runnable update = () -> ui.async(() -> store.usedBytes(p), n -> usage.setText(
                size(n) + "   /   " + (p.quotaBytes()==0 ? t("unlimited") : size(p.quotaBytes()))));
        update.run();
        var actions = new FlowPane(8,8,
                action("integrity", () -> ui.async(() -> {
                    boolean ok = store.integrity(p);
                    if (ok) store.diagnostic(p,"INTEGRITY","PASS");
                    return ok;
                }, ok -> ui.log(t(ok ? "integrityOk" : "storageFailure")))),
                action("compact", () -> {
                    if (ui.canSwitch()) ui.async(() -> { store.compact(p); return true; }, ok -> {
                        ui.log(t("compacted"));
                        update.run();
                    });
                }),action("chooseWorkspace",this::folder));
        var portable = new FlowPane(8,8,action("exportConfig",() -> save("exportConfig","json","exports",file -> store.exportConfig(p,file))),
                action("importConfig",() -> load("importConfig","json",file ->
                        askName("importConfig",t("importName"),name -> store.importConfig(file,name)))),
                action("legacyConfig",() -> load("legacyConfig","properties",file -> ui.select(() -> {
                    var config = ServerConfig.load(file.toString());
                    String mode = switch (config.getMode().toLowerCase(Locale.ROOT)) {
                        case "http", "http-listen" -> "http-listen";
                        case "auto","tcp","listen","tcp-listen" -> "tcp-listen";
                        default -> throw new IllegalArgumentException("Only local listeners can be migrated");
                    };
                    return store.listener(p,mode,config.getPort(),"");
                }))));
        var backups = new FlowPane(8,8,action("backup",() -> {
            if (ui.canSwitch() && confirm("backup",t("backupHint"))) {
                save("backup","sqlite","backups",file -> store.backup(p,file));
            }
        }),action("restore",() -> load("restore","sqlite",file ->
                askName("restore",t("restoredName"),name -> store.restore(file,name)))));
        return new VBox(12,panel(10,label(t("workspaceDir"),"section"),note(store.root().toString()),usage,actions),
                panel(10,label(t("portable"),"section"),note(t("portableHint")),portable),
                panel(10,label(t("privateBackup"),"section"),note(t("backupHint")),backups));
    }

    void folder() {
        var picker = new DirectoryChooser();
        picker.setTitle(t("chooseWorkspace"));
        var selected = picker.showDialog(ui.stage);
        if (selected != null) ui.chooseWorkspace(selected.toPath());
    }

    private void load(String title, String extension, java.util.function.Consumer<Path> action) {
        FileChooser picker = choose(title,extension);
        var file = picker.showOpenDialog(ui.stage);
        if (file != null) action.accept(file.toPath());
    }

    private FileChooser choose(String title, String extension) {
        var picker = new FileChooser();
        picker.setTitle(t(title));
        picker.getExtensionFilters().add(new FileChooser.ExtensionFilter(extension.toUpperCase(Locale.ROOT),"*."+extension));
        return picker;
    }

    @FunctionalInterface interface Writer { void write(Path file) throws Exception; }

    private void save(String title,String extension,String subdir,Writer writer) {
        var picker = choose(title,extension);
        picker.setInitialFileName(title+"-"+System.currentTimeMillis()+"."+extension);
        var initial = ui.store().root().resolve(subdir).toFile();
        if (initial.isDirectory()) picker.setInitialDirectory(initial);
        var file = picker.showSaveDialog(ui.stage);
        if (file != null) ui.async(() -> {
            writer.write(file.toPath());
            return true;
        }, ok -> ui.log(t("fileSaved")+"   "+file.getName()), () -> ui.log(t("newFileError")));
    }

    void codex() {
        if (!ui.canSwitch()) return;
        var p = ui.project();
        var store = ui.store();
        if (confirm("codex", t("shareHint"))) save("codex","zip","exports",file -> ShareArchive.codexV8(store,p,file));
    }

    private void style(Dialog<?> dialog,String title) {
        dialog.initOwner(ui.stage);
        dialog.setTitle(t(title));
        dialog.setHeaderText(null);
        var pane = dialog.getDialogPane();
        pane.getStylesheets().setAll(ui.stage.getScene().getStylesheets());
        pane.getStyleClass().addAll("workspace",ui.stage.getScene().getRoot().getStyleClass().contains("light") ? "light":"dark");
    }

    private boolean confirm(String title,String message) {
        var confirm = new ButtonType(t(title),ButtonBar.ButtonData.OK_DONE);
        var cancel = new ButtonType(t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        var dialog = new Alert(Alert.AlertType.CONFIRMATION,message,confirm,cancel);
        style(dialog,title);
        dialog.getDialogPane().lookupButton(confirm).setId("confirmProject");
        dialog.getDialogPane().lookupButton(confirm).setDisable(false);
        if (title.equals("deleteProject")) {
            ((Button)dialog.getDialogPane().lookupButton(confirm)).setDefaultButton(false);
            ((Button)dialog.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        }
        return dialog.showAndWait().orElse(cancel)==confirm;
    }

    private static <T> StringConverter<T> display(Function<T,String> render) {
        return new StringConverter<>() {
            @Override public String toString(T value) { return value==null ? "" : render.apply(value); }
            @Override public T fromString(String value) { return null; }
        };
    }
}
