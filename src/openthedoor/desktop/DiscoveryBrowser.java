package openthedoor.desktop;

import java.util.*;
import java.util.function.BiConsumer;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.discovery.Discovery.*;
import openthedoor.storage.DiscoveryStore;
import openthedoor.storage.Inquiries;
import openthedoor.storage.ProjectStore.Source;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.DiscoveryPane.visible;

/** Pages read on the workspace executor. A revision guards against stale completions. */
final class DiscoveryBrowser {
    private static final int SIZE = 100;
    private final DiscoveryPane pane;
    private final Workspace ui;
    private final DiscoveryStore data;
    private final BiConsumer<View, Filter> remember;
    private final ComboBox<View> views = new ComboBox<>();
    private final TableView<Row> table = new TableView<>();
    private final CheckBox mask = new CheckBox();
    private final TextField search, flow, seq, endpoint, part;
    private final Button inspect, previous, next, packet, packets, evidence, review, recalculate;
    private final Label range = label("", "mono"), hint = note("");
    private final VBox body = new VBox(7);
    private final TitledPane expert = new TitledPane();
    private String id;
    private Filter filter = Filter.all();
    private View view;
    private int offset, revision, loading;
    private boolean selecting;

    DiscoveryBrowser(DiscoveryPane pane, BiConsumer<View,Filter> remember) {
        this.pane = pane;
        this.ui = pane.ui;
        this.data = pane.service().data();
        this.remember = remember;
        table.setId("dc-table");
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(245);
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setMinHeight(168);
        search = field("dc-search", "", t("search"));
        search.setPrefColumnCount(18);
        flow = numeric("flow");
        seq = numeric("seq");
        endpoint = numeric("endpoint");
        part = numeric("part");
        inspect = action(ui, "inspector", "dc-inspect", this::inspect, "primary");
        previous = pane.control("previous", () -> move(-SIZE));
        next = pane.control("next", () -> move(SIZE));
        packet = pane.control("packet", this::packet);
        packets = pane.control("packets", () -> openFlow(selected().flow()));
        evidence = pane.control("evidence", this::evidence);
        review = pane.control("review", this::review);
        recalculate = pane.control("recalculate", this::recalculate);
    }

    private String t(String key) { return pane.t(key); }
    private TextField numeric(String key) {
        var value = field("dc-" + key, "", t("col." + key));
        value.setOnAction(e -> filter());
        return value;
    }

    VBox build() {
        views.setId("dc-view");
        views.getItems().setAll(View.values());
        views.setAccessibleText(t("view"));
        views.setConverter(display(v -> t("view." + v)));
        views.setOnAction(e -> {
            if (!selecting && views.getValue() != null && views.getValue() != view)
                open(id, views.getValue(), Filter.all());
        });
        search.setOnAction(e -> filter());
        expert.setId("dc-advanced");
        expert.setAnimated(false);
        expert.setText(t("advanced"));
        expert.setContent(new VBox(6, row(8, labeled(t("col.flow"), flow), labeled(t("col.seq"), seq),
                labeled(t("col.endpoint"), endpoint), labeled(t("col.part"), part)), note(t("filterHint"))));
        var controls = row(8, views, search, pane.control("apply", this::filter),
                pane.control("clear", () -> open(id, view, Filter.all())));
        var paging = row(5, previous, range, next);
        paging.setAlignment(Pos.CENTER_LEFT);
        mask.setText(t("mask"));
        mask.setId("dc-mask");
        mask.setTooltip(new Tooltip(t("maskHint")));
        mask.setOnAction(e -> table.refresh());
        var tools = actions(paging, inspect, packet, packets, evidence, review, recalculate, mask);
        range.setId("dc-range");
        table.getSelectionModel().selectedItemProperty().addListener((o,b,a) -> selection());
        table.setRowFactory(ignored -> {
            var line = new TableRow<Row>();
            line.setOnMouseClicked(e -> {
                if (line.isEmpty() || e.getClickCount() != 2) return;
                if (view == View.FLOWS) openFlow(line.getItem().flow());
                else if (line.getItem().seq() > 0) packet();
            });
            return line;
        });
        body.getChildren().addAll(controls, expert, hint, table, tools);
        body.setDisable(true);
        VBox.setVgrow(body, Priority.ALWAYS);
        return body;
    }

    private Row selected() { return table.getSelectionModel().getSelectedItem(); }

    void mask(boolean value) { mask.setSelected(value); }

    private void selection() {
        var row = selected();
        visible(inspect,view != null && switch(view) {
            case FLOWS, PACKETS, DNS, TLS, PROCESSES, CORRELATIONS -> true;
            default -> false;
        });
        inspect.setDisable(row==null||row.seq()<=0);
        packet.setDisable(row == null || row.seq() == 0);
        packets.setDisable(row == null || row.flow() == 0);
        evidence.setDisable(row == null || row.endpoint() == 0);
        review.setDisable(row == null || row.endpoint() == 0 || row.flow() == 0);
        visible(packet, view != View.PACKETS && view != View.MAP && view != View.INTERFACES && view != View.NAMES);
        visible(packets, view != null && view.columns.contains("flow") && view != View.MAP);
        visible(evidence, view == View.CORRELATIONS);
        visible(review, view == View.CORRELATIONS);
        visible(recalculate, view == View.CORRELATIONS);
        visible(mask, view != View.MAP);
    }

    private long number(TextField field) {
        return field.getText().isBlank() ? 0 : Long.parseLong(field.getText().strip());
    }

    private void filter() {
        try {
            var f = new Filter(search.getText(), number(flow), number(seq), number(endpoint), Math.toIntExact(number(part)));
            if (f.flow() > 0 && !view.columns.contains("flow")
                    || f.seq() > 0 && !view.columns.contains("seq")
                    || f.endpoint() > 0 && view != View.CORRELATIONS
                    || f.part() > 0 && !Set.of(View.PACKETS, View.DNS, View.TLS, View.PROCESSES).contains(view))
                throw new IllegalArgumentException("FILTER");
            open(id, view, f);
        } catch (IllegalArgumentException | ArithmeticException e) {
            ui.log(t("invalidFilter"));
        }
    }

    private static String value(long n) { return n == 0 ? "" : Long.toString(n); }

    void open(String capture, View nextView, Filter nextFilter) {
        id = capture;
        view = nextView;
        filter = nextFilter;
        remember.accept(view, filter);
        selecting = true;
        views.setValue(view);
        selecting = false;
        search.setText(filter.text());
        flow.setText(value(filter.flow()));
        seq.setText(value(filter.seq()));
        endpoint.setText(value(filter.endpoint()));
        part.setText(value(filter.part()));
        expert.setExpanded(filter.flow() + filter.seq() + filter.endpoint() + filter.part() > 0);
        flow.setDisable(!view.columns.contains("flow"));
        seq.setDisable(!view.columns.contains("seq"));
        endpoint.setDisable(view != View.CORRELATIONS);
        part.setDisable(!Set.of(View.PACKETS, View.DNS, View.TLS, View.PROCESSES).contains(view));
        body.setDisable(id == null);
        var warning = switch (view) {
            case CORRELATIONS -> t("matchHint");
            case PROCESSES -> t("processHint");
            case TLS -> t("tlsHint");
            case DNS -> t("dnsHint");
            case MAP -> t("mapHint");
            default -> "";
        };
        hint.setText(warning);
        visible(hint, !warning.isEmpty());
        table.getColumns().clear();
        List<String> order = switch (view) {
            case FLOWS -> List.of("flow", "domain", "destination", "dport", "transport", "application", "packets");
            case PACKETS -> List.of("seq", "time", "source", "destination", "transport", "application", "length");
            default -> List.of();
        };
        var columns = new LinkedHashSet<>(order);
        columns.addAll(view.columns);
        for (String key : columns) {
            int index = view.columns.indexOf(key);
            int width = switch (key) {
                case "time", "first", "last" -> 181;
                case "process", "issue", "reason" -> 195;
                case "source", "destination", "application" -> 136;
                case "length" -> 88;
                case "dport", "sport", "transport", "packets" -> 101;
                case "domain" -> 190;
                case "endpoint", "description", "annotation", "sni", "value" -> 230;
                case "seq", "flow", "part", "ttl", "pid" -> 86;
                default -> 146;
            };
            column(table, t("col." + key), width, r -> format(key, r.fields().get(index)));
            table.getColumns().getLast().setSortable(false);
            ui.layout.column(table,"discovery-"+view,key,order.isEmpty()||order.contains(key));
        }
        selection();
        offset = 0;
        move(0);
    }

    private String format(String key, String value) {
        if (value.isBlank()) return key.equals("process") ? t("unknownProcess") : "—";
        if (mask.isSelected() && switch (key) {
            case "source", "destination", "domain", "endpoint", "annotation", "sni", "value",
                    "process", "name", "description", "pid" -> true;
            default -> false;
        }) return "•••";
        return switch (key) {
            case "first", "last", "time" -> DiscoveryDetails.date(Long.valueOf(value));
            case "verdict" -> ui.translated("status.", value);
            case "confidence", "reason", "issue", "state" -> t(value);
            case "response" -> t(value.equals("1") ? "yes" : "no");
            default -> value;
        };
    }

    private void inspect() {
        var row=selected();
        if(row==null || id==null)return;
        // A DNS answer that explains a TCP link lives outside that TCP flow.
        ui.inspector.capture(id,view==View.CORRELATIONS?0:row.flow(),row.seq());
    }

    private void packet() { open(id, View.PACKETS, new Filter("", 0, selected().seq(), 0, 0)); }
    private void openFlow(long n) { open(id, View.PACKETS, new Filter("", n, 0, 0, 0)); }

    private void move(int delta) {
        offset = Math.max(0, offset + delta);
        table.getItems().clear();
        previous.setDisable(true);
        next.setDisable(true);
        range.setText("");
        table.setPlaceholder(note(id == null ? t("empty") : ui.t("workingLocal")));
        if (body.getChildren().get(3) != table) body.getChildren().set(3, table);
        reload();
    }

    void tick() { if (loading == 0 && view != View.MAP) reload(); }

    void reload() {
        int request = ++revision;
        if (id == null) return;
        var capture = id;
        var page = view;
        var query = filter;
        int start = offset;
        loading++;
        ui.async(() -> data.page(capture, page, query, start, SIZE + 1), result -> {
            loading--;
            if (revision != request || body.getScene() == null) return;
            var rows = result.subList(0, Math.min(SIZE, result.size()));
            previous.setDisable(offset == 0);
            next.setDisable(result.size() <= SIZE);
            range.setText(rows.isEmpty() ? "0" : (offset + 1) + " – " + (offset + rows.size()));
            if (page == View.MAP && !rows.isEmpty()) {
                var map = DiscoveryMap.view(ui, rows, this::openFlow);
                body.getChildren().set(3, map);
                VBox.setVgrow(map, Priority.ALWAYS);
                return;
            }
            if (body.getChildren().get(3) != table) body.getChildren().set(3, table);
            table.setPlaceholder(note(page == View.PROCESSES ? t("unknownProcess") : t("noRows")));
            if (rows.equals(table.getItems())) return;
            var old = selected();
            table.getItems().setAll(rows);
            if (old != null && rows.contains(old)) table.getSelectionModel().select(old);
        }, () -> {
            loading--;
            if (request == revision) table.setPlaceholder(note(ui.t("explorerReadError")));
        });
    }

    private void recalculate() {
        String capture = id;
        recalculate.setDisable(true);
        ui.async(() -> { data.correlate(capture); return true; }, ok -> {
            recalculate.setDisable(false);
            if (capture.equals(id)) reload();
        }, () -> recalculate.setDisable(false));
    }

    private void evidence() {
        var match = selected();
        var project = ui.project();
        var store = ui.store();
        var dialogView = new ExplorerControls<Source>(ui, "dc-sources", "endpointEmpty");
        dialogView.column(null, ui.t("endpointRun"), 86, Source::runId);
        dialogView.column(null, ui.t("sessionDate"), 162, s -> ExplorerControls.date(s.discovered()));
        dialogView.column(null, ui.t("endpointFile"), 268, Source::source);
        dialogView.column(null, ui.t("endpointContext"), 130, Source::context);
        dialogView.load(() -> {
            int start = dialogView.offset();
            dialogView.request(() -> {
                var sources = store.sources(project, match.endpoint(), start, ExplorerControls.SIZE);
                return new ExplorerControls.Rows<>(sources, store.sourceCount(project, match.endpoint()));
            });
        });
        String value = match.fields().getFirst();
        var dialog = dialog(ui, t("evidence"), "dc-sourcesDialog",
                new VBox(8, note(value), dialogView.table, dialogView.pager), 680);
        var inspect = new ButtonType(ui.t("inspect"), ButtonBar.ButtonData.OK_DONE);
        var buttons = dialog.getDialogPane();
        buttons.getButtonTypes().setAll(inspect, new ButtonType(ui.t("netClose"), ButtonBar.ButtonData.CANCEL_CLOSE));
        buttons.lookupButton(inspect).disableProperty().bind(dialogView.table.getSelectionModel().selectedItemProperty().isNull());
        if (dialog.showAndWait().orElse(null) == inspect) ui.inspect(dialogView.selected().runId(), value);
    }

    private void review() {
        var match = selected();
        var capture = id;
        var inquiries = new Inquiries(ui.store(), ui.project());
        ui.async(() -> match.inquiry() == 0 ? "" : inquiries.list().stream()
                .filter(i -> i.id() == match.inquiry()).findFirst().orElseThrow().note(), previous -> {
            if (!ui.discoveryVisible() || body.getScene() == null || !capture.equals(id)) return;
            var status = new ComboBox<String>();
            status.setId("dc-verdict");
            status.getItems().setAll(Inquiries.STATES);
            status.setConverter(display(v -> ui.translated("status.", v)));
            status.setValue(match.fields().get(View.CORRELATIONS.columns.indexOf("verdict")));
            var note = new TextArea(previous);
            note.setWrapText(true);
            note.setId("dc-note");
            note.setPrefRowCount(4);
            var contents = new VBox(8, note(match.fields().getFirst() + "   ·   " + t("col.flow") + " " + match.flow()),
                    note(t("reviewHint")), labeled(t("col.verdict"), status), labeled(ui.t("humanNote"), note));
            var dialog = dialog(ui, t("review"), "dc-reviewDialog", contents, 515);
            var save = new ButtonType(ui.t("explorerSave"), ButtonBar.ButtonData.OK_DONE);
            var buttons = dialog.getDialogPane();
            buttons.getButtonTypes().setAll(save, new ButtonType(ui.t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
            buttons.lookupButton(save).setId("dc-saveReview");
            buttons.lookupButton(save).disableProperty().bind(note.lengthProperty().greaterThan(10000));
            if (dialog.showAndWait().orElse(null) != save) return;
            String verdict = status.getValue(), body = note.getText();
            ui.async(() -> data.review(capture, match.endpoint(), match.flow(), verdict, body), inquiry -> {
                ui.log(ui.t("investigation") + "   #" + inquiry);
                reload();
            });
        });
    }
}
