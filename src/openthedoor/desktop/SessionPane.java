package openthedoor.desktop;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.storage.Project;
import openthedoor.storage.Sessions;
import openthedoor.storage.Sessions.Event;
import openthedoor.storage.Sessions.Summary;

import java.util.List;
import java.util.Locale;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ExplorerControls.*;

/** History is deliberately scoped to one project and one visible page at a time. */
final class SessionPane {
    private static final List<String> STATES =
            List.of("ALL", "ACTIVE", "COMPLETE", "INCOMPLETE", "ERROR", "INTERRUPTED");
    private final Workspace ui;

    SessionPane(Workspace ui) { this.ui = ui; }

    private String t(String key) { return ui.t(key); }

    Node view() {
        var project = ui.project();
        return project == null ? note(t("explorerNeedsProject")) : new Browser(project).view();
    }

    private final class Browser {
        private final Project project;
        private final Sessions sessions;
        private final StackPane body = new StackPane();
        private final ExplorerControls<Summary> grid = new ExplorerControls<>(ui, "sessionsTable", "sessionEmpty");
        private final Label headline = label("", "muted");
        private final Label comparing = label("", "muted");
        private final Button cancelComparison = button(t("cancel"), this::clearComparison, "compact");
        private final HBox compareBar = row(10, comparing, space(), cancelComparison);
        private final Button compare = button(t("sessionCompare"), this::compare);
        private Summary pinned;
        private String sort = "started", search = "", status = "";
        private boolean ascending;

        Browser(Project project) {
            this.project = project;
            sessions = new Sessions(project);
        }

        Node view() {
            var field = grid.search(search, "sessionSearch", text -> search = text);
            var filter = new ComboBox<String>();
            filter.setId("sessionFilter");
            filter.setAccessibleText(t("sessionState"));
            for (String code : STATES) filter.getItems().add(state(code));
            filter.getSelectionModel().selectFirst();
            filter.setOnAction(e -> {
                int i = filter.getSelectionModel().getSelectedIndex();
                status = i > 0 ? STATES.get(i) : "";
                grid.reset();
            });
            var refresh = button(t("explorerRefresh"), grid::refresh);
            var filters = row(8, field, filter, refresh);
            grid.column("name", t("sessionName"), 170, SessionPane::name);
            grid.column("started", t("sessionDate"), 169, s -> date(s.started()));
            grid.column("mode", t("kind"), 86, s -> mode(s.mode()));
            grid.column("duration", t("sessionDuration"), 117, SessionPane::duration);
            grid.column("recorded", t("sessionWritten"), 108, Summary::recorded);
            grid.column("bytes", t("bytes"), 98, Summary::bytes);
            grid.column("status", t("sessionState"), 116, s -> state(s.status()));
            grid.sortBy(sort, ascending, (key, asc) -> { sort = key; ascending = asc; });
            var open = button(t("sessionOpen"), () -> open(grid.selected()), "primary");
            open.setId("sessionOpen");
            var rename = button(t("sessionRename"), () -> rename(grid.selected()));
            rename.setId("sessionRename");
            var export = button(t("sessionExport"), () -> export(grid.selected()));
            export.setId("sessionExport");
            var remove = button(t("sessionDelete"), () -> delete(grid.selected()), "danger");
            remove.setId("sessionDelete");
            compare.setId("sessionCompare");
            var selection = grid.table.getSelectionModel().selectedItemProperty();
            open.disableProperty().bind(selection.isNull());
            var protect = Bindings.createBooleanBinding(() -> selection.get() == null
                    || "ACTIVE".equals(selection.get().status()), selection);
            for (var b : List.of(rename, export, remove)) b.disableProperty().bind(protect);
            selection.addListener((o, before, selected) -> updateSelection());
            compareBar.managedProperty().bind(compareBar.visibleProperty());
            clearComparison();
            grid.openWith(this::open);
            var actions = NetworkControls.actions(open, rename, export, compare, ui.discovery.importButton(), remove);
            var list = new VBox(8, filters, compareBar, grid.table, grid.pager, headline, actions);
            grid.load(() -> {
                int page = grid.page();
                String q = search.strip(), s = status, order = sort;
                boolean desc = !ascending;
                grid.request(() -> {
                    var found = sessions.list(q, s, order, desc, page, SIZE);
                    return new Rows<>(found.rows(), found.total());
                });
            });
            body.getChildren().setAll(list);
            return body;
        }

        private void updateSelection() {
            var s = grid.selected();
            headline.setText(s == null ? project.name() : project.name() + "   ·   " + stats(s));
            headline.setTooltip(new Tooltip(headline.getText()));
            compare.setDisable(s == null || "ACTIVE".equals(s.status()) ||
                    (pinned != null && pinned.id().equals(s.id())));
        }

        private String stats(Summary s) {
            return t("captureConnections") + " " + s.connections() + "   /   "
                    + t("captureReceived") + " " + s.received() + "   /   "
                    + t("captureMissing") + " " + s.incomplete() + "   /   "
                    + t("captureRejected") + " " + s.rejected();
        }

        private void showDetail(Node detail) {
            body.getChildren().add(detail);
            body.getChildren().getFirst().setVisible(false);
            body.getChildren().getFirst().setManaged(false);
        }

        private void back() {
            body.getChildren().removeLast();
            body.getChildren().getFirst().setManaged(true);
            body.getChildren().getFirst().setVisible(true);
            grid.refresh();
        }

        private void open(Summary summary) {
            var detail = new ExplorerControls<Event>(ui, "sessionEvents", "sessionNoEvents");
            detail.column(null, "#", 57, Event::seq);
            detail.column(null, t("sessionDate"), 165, e -> date(e.at()));
            detail.column(null, t("sessionConnection"), 98, Event::connection);
            detail.column(null, t("sessionDirection"), 124, e -> direction(e.direction()));
            detail.column(null, t("kind"), 165, e -> kind(e.kind()));
            detail.column(null, t("bytes"), 83, Event::size);
            detail.column(null, t("sessionPayload"), 78, e -> e.payload() ? t("sessionStored") : "—");
            var back = button(t("explorerBack"), this::back);
            back.setId("sessionBack");
            var top = row(10, back, label(name(summary), "section"), space(),
                    label(mode(summary.mode())), label(state(summary.status()), "muted"));
            var view = button(t("netPackets"), () -> ui.network.inspect(summary.id(),0));
            view.setId("netSessionPackets");
            var link = button(t("netLink"), () -> ui.network.link(summary.id(),detail.selected().seq()));
            link.setId("netSessionLink");
            link.disableProperty().bind(detail.table.getSelectionModel().selectedItemProperty().isNull());
            var inspect=NetworkControls.action(ui, "inspector", "sessionInspect", () -> {
                var event=detail.selected();
                ui.inspector.listener(summary.id(),event==null?0:event.connection(),event==null?0:event.seq());
            },"primary");
            var box = new VBox(8, top, NetworkControls.actions(inspect,view,link), note(project.name() + "   ·   " + date(summary.started()) + "   ·   "
                    + duration(summary) + "   ·   " + t("sessionWritten") + " " + summary.recorded()
                    + "   ·   " + t("bytes") + " " + summary.bytes()), note(stats(summary)));
            if ("tcp-listen".equalsIgnoreCase(summary.mode())) box.getChildren().add(note(t("eventTcpHint")));
            if (summary.error() != null && !summary.error().isBlank()) {
                box.getChildren().add(note("INTERRUPTED".equals(summary.status()) ? t("interruptionHint") : t("captureError") + "  " + summary.error()));
            }
            box.getChildren().addAll(detail.table, detail.pager);
            detail.load(() -> {
                int page = detail.page();
                detail.request(() -> {
                    var events = sessions.events(summary.id(), page, SIZE);
                    return new Rows<>(events.rows(), events.total());
                });
            });
            showDetail(box);
        }

        private void rename(Summary selected) {
            var dialog = new Dialog<ButtonType>();
            style(ui, dialog);
            dialog.setTitle(t("sessionRename"));
            dialog.setHeaderText(t("sessionName"));
            var field = new TextField(name(selected));
            field.setAccessibleText(t("sessionName"));
            field.setId("sessionNewName");
            field.setPrefColumnCount(32);
            dialog.getDialogPane().setContent(field);
            var confirm = new ButtonType(t("explorerSave"), ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().setAll(confirm, cancel());
            var name = field.textProperty();
            dialog.getDialogPane().lookupButton(confirm).disableProperty()
                    .bind(Bindings.createBooleanBinding(() -> name.get().isBlank() || name.get().length() > 120
                            || name.get().chars().anyMatch(Character::isISOControl), name));
            if (dialog.showAndWait().orElse(null) != confirm) return;
            String updated = field.getText().strip();
            ui.async(() -> {
                sessions.rename(selected.id(), updated);
                return true;
            }, ignored -> {
                clearComparison();
                grid.refresh();
                ui.log(t("sessionRenamed"));
            });
        }

        private void delete(Summary selected) {
            var dialog = new Dialog<ButtonType>();
            style(ui, dialog);
            dialog.setTitle(t("sessionDelete"));
            dialog.setHeaderText(name(selected));
            var confirm = new ButtonType(t("sessionDelete"), ButtonBar.ButtonData.OTHER);
            dialog.getDialogPane().setContentText(t("sessionConfirmDelete"));
            dialog.getDialogPane().getButtonTypes().setAll(cancel(), confirm);
            dialog.getDialogPane().lookupButton(confirm).getStyleClass().add("danger");
            if (dialog.showAndWait().orElse(null) != confirm) return;
            ui.async(() -> {
                sessions.delete(selected.id());
                return true;
            }, ignored -> {
                clearComparison();
                grid.refresh();
                ui.log(t("sessionDeleted"));
            });
        }

        private void export(Summary selected) {
            boolean raw = false;
            if (selected.raw()) {
                var dialog = new Dialog<ButtonType>();
                style(ui, dialog);
                dialog.setTitle(t("sessionExport"));
                dialog.setHeaderText(name(selected));
                var include = new CheckBox(t("sessionIncludeRaw"));
                var warning = note(t("sessionRawWarning"));
                warning.setPrefWidth(400);
                dialog.getDialogPane().setContent(new VBox(12, warning, include));
                var confirm = new ButtonType(t("sessionExport"), ButtonBar.ButtonData.OK_DONE);
                dialog.getDialogPane().getButtonTypes().setAll(confirm, cancel());
                if (dialog.showAndWait().orElse(null) != confirm) return;
                raw = include.isSelected();
            }
            var chooser = new FileChooser();
            chooser.setTitle(t("sessionExport"));
            var exports = ui.store().root().resolve("exports").toFile();
            if (exports.isDirectory()) chooser.setInitialDirectory(exports);
            chooser.setInitialFileName("OpenTheDoor-session-" + selected.started() + ".zip");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP", "*.zip"));
            var file = chooser.showSaveDialog(ui.stage);
            if (file == null) return;
            boolean saveRaw = raw;
            ui.log(t("sessionExporting"));
            ui.async(() -> {
                sessions.export(selected.id(), file.toPath(), saveRaw);
                return true;
            }, ignored -> ui.log(t("sessionExported")), () -> ui.log(t("sessionExportError")));
        }

        private void clearComparison() {
            pinned = null;
            compareBar.setVisible(false);
            updateSelection();
        }

        private void compare() {
            Summary selected = grid.selected();
            if (pinned == null) {
                pinned = selected;
                comparing.setText(t("sessionChooseSecond") + "   ·   " + name(selected));
                comparing.setTooltip(new Tooltip(comparing.getText()));
                compareBar.setVisible(true);
                updateSelection();
                return;
            }
            var rows = new GridPane();
            rows.setHgap(15);
            rows.setVgap(10);
            rows.setPadding(new Insets(14));
            rows.getStyleClass().add("panel");
            for (int i = 0; i < 3; i++) {
                var width = new ColumnConstraints();
                width.setPercentWidth(i == 0 ? 26 : 37);
                rows.getColumnConstraints().add(width);
            }
            add(rows, "sessionName", name(pinned), name(selected));
            add(rows, "sessionDate", date(pinned.started()), date(selected.started()));
            add(rows, "kind", mode(pinned.mode()), mode(selected.mode()));
            add(rows, "sessionState", state(pinned.status()), state(selected.status()));
            add(rows, "sessionDuration", duration(pinned), duration(selected));
            add(rows, "captureConnections", pinned.connections(), selected.connections());
            add(rows, "captureReceived", pinned.received(), selected.received());
            add(rows, "sessionWritten", pinned.recorded(), selected.recorded());
            add(rows, "captureMissing", pinned.incomplete(), selected.incomplete());
            add(rows, "captureRejected", pinned.rejected(), selected.rejected());
            add(rows, "bytes", pinned.bytes(), selected.bytes());
            var scroll = new ScrollPane(rows);
            scroll.setFitToWidth(true);
            VBox.setVgrow(scroll, Priority.ALWAYS);
            var back = button(t("explorerBack"), () -> { clearComparison(); back(); });
            back.setId("comparisonBack");
            showDetail(new VBox(10, row(12, back, label(t("sessionComparison"), "section"), space(), label(project.name())), scroll));
        }

        private void add(GridPane grid, String key, Object left, Object right) {
            grid.addRow(grid.getRowCount(), label(t(key), "muted"), note(left.toString()), note(right.toString()));
        }
    }

    private ButtonType cancel() { return new ButtonType(t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE); }
    private String state(String code) { return STATES.contains(code) ? t("sessionState." + code) : code; }

    private static String name(Summary s) {
        return s.name() == null || s.name().isBlank() ? mode(s.mode()) + "  " + date(s.started()) : s.name();
    }

    private static String mode(String value) {
        return switch (value.toLowerCase(Locale.ROOT).replace('_', '-')) {
            case "tcp-listen" -> "TCP";
            case "http-listen" -> "HTTP";
            case "https-listen" -> "HTTPS";
            case "udp-listen" -> "UDP";
            case "ws-listen" -> "WS";
            case "wss-listen" -> "WSS";
            case "tcp-proxy" -> "TCP proxy";
            default -> value;
        };
    }

    private String direction(String code) {
        return switch (code) {
            case "CLIENT_TO_SERVER", "CLIENT_TO_LISTENER" -> t("eventIncoming");
            case "SERVER_TO_CLIENT" -> t("eventOutgoing");
            case "HTTP_REQUEST" -> t("eventRequest");
            case "HTTP_RESPONSE" -> t("eventResponse");
            default -> code;
        };
    }

    private String kind(String code) {
        String prefix = "TCP read, hypothesis ";
        if (!code.startsWith(prefix)) return NetworkText.kind(ui,code);
        var type = code.substring(prefix.length());
        return "TCP · " + switch (type) {
            case "EMPTY", "TLS_HANDSHAKE", "WEBSOCKET_HANDSHAKE", "LENGTH_PREFIXED",
                    "NULL_TERMINATED_TEXT", "TEXT", "BINARY" -> t("eventType." + type);
            default -> type;
        };
    }

    private static String duration(Summary s) {
        if (s.ended()==0 && !"ACTIVE".equals(s.status())) return "—";
        long elapsed = Math.max(0, (s.ended() == 0 ? System.currentTimeMillis() : s.ended()) - s.started());
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", elapsed / 3_600_000,
                elapsed / 60_000 % 60, elapsed / 1000 % 60, elapsed % 1000);
    }
}
