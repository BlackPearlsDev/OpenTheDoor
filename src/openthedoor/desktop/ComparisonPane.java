package openthedoor.desktop;

import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.storage.Research;
import openthedoor.storage.Research.Change;
import openthedoor.storage.Research.Summary;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.ResearchControls.*;

final class ComparisonPane {
    private final Workspace ui;
    private final Research research;
    private final BorderPane body = new BorderPane();
    private final ComboBox<Summary> before, after;
    private final Button compare;

    ComparisonPane(Workspace ui) {
        this.ui = ui;
        research = new Research(ui.store(), ui.project());
        before = history(ui, "versionA", "before");
        after = history(ui, "versionB", "after");
        compare = button(t("compare"), this::compare, "primary");
        compare.setId("compare");
    }

    private String t(String key) { return ui.t(key); }

    Node view() {
        body.setCenter(note(t("workingLocal")));
        ui.async(research::runs, runs -> {
            if (runs.size() < 2) {
                body.setCenter(panel(12, label(t("needPair"), "section"), note(t("needPairHint")),
                        button(t("analysis"), () -> ui.navigate("analysis"), "primary")));
                return;
            }
            body.setTop(row(8, label("A", "section"), before, label("→", "muted"), label("B", "section"), after, compare));
            before.getItems().setAll(runs);
            after.getItems().setAll(runs);
            before.getSelectionModel().select(1);
            after.getSelectionModel().selectFirst();
            before.setOnAction(e -> clear());
            after.setOnAction(e -> clear());
            clear();
        }, this::error);
        return body;
    }

    private void clear() {
        boolean same = before.getValue().id() == after.getValue().id();
        body.setCenter(note(t(same ? "needPair" : "readyPair")));
        compare.setDisable(same);
    }

    private void error() {
        if (body.getTop() != null) body.getTop().setDisable(false);
        body.setCenter(note(t("explorerReadError")));
    }

    private record Diff(List<Change> rows, Map<String, Long> totals) {}

    private void compare() {
        long a = before.getValue().id(), b = after.getValue().id();
        body.getTop().setDisable(true);
        body.setCenter(note(t("workingLocal")));
        ui.async(() -> {
            var rows = research.compare(a, b);
            return new Diff(rows, rows.stream().collect(Collectors.groupingBy(Change::state, Collectors.counting())));
        }, diff -> {
            body.getTop().setDisable(false);
            render(diff);
        }, this::error);
    }

    private void render(Diff diff) {
        var grid = new ExplorerControls<Change>(ui, "changes", "noRows");
        var states = List.of("ADDED", "REMOVED", "CHANGED", "SAME");
        var totals = row(10);
        for (String code : states) {
            totals.getChildren().addAll(label(t("diff." + code), "muted"),
                    label(String.valueOf(diff.totals().getOrDefault(code, 0L)), "metric"));
            if (!code.equals("SAME")) totals.getChildren().add(space());
        }
        totals.getStyleClass().add("metrics");
        var kind = choices(ui, "changeType", "allTypes", List.of("FILE", "CONFIG", "LIBRARY", "ENGINE",
                "PROTOCOL", "METADATA", "CLASS", "METHOD", "ENDPOINT", "ASSEMBLY"), c -> t("kind." + c));
        var state = choices(ui, "changeState", "allChanges", states, c -> t("diff." + c));
        var find = grid.search("", "diffSearch", s -> {});
        kind.setOnAction(e -> grid.reset());
        state.setOnAction(e -> grid.reset());
        grid.column(null, t("difference"), 108, c -> t("diff." + c.state()));
        grid.column(null, t("kind"), 117, c -> t("kind." + c.kind()));
        grid.column(null, t("factValue"), 207, c -> displayPath(ui, c.key()));
        grid.column(null, "A", 125, c -> value(c.kind(), c.before()));
        grid.column(null, "B", 125, c -> value(c.kind(), c.after()));
        var detail = detail(ui, "difference");
        detail.setId("diffDetails");
        detail.setPrefRowCount(3);
        detail.setMinHeight(75);
        grid.table.getSelectionModel().selectedItemProperty().addListener((o, old, c) -> {
            if (c == null) detail.clear();
            else detail.setText(displayPath(ui, c.key()) + "\nA    " + value(c.kind(), c.before())
                    + "\nB    " + value(c.kind(), c.after()));
        });
        grid.load(() -> {
            int offset = grid.offset();
            String k = kind.getValue(), s = state.getValue(), term = find.getText().strip().toLowerCase(Locale.ROOT);
            grid.request(() -> page(diff.rows().stream().filter(c -> (k.isEmpty() || k.equals(c.kind()))
                    && (s.isEmpty() || s.equals(c.state())) && matches(term, c.key(), c.before(), c.after())).toList(), offset));
        });
        var content = new VBox(7, totals, row(8, find, kind, state), grid.table, grid.pager, detail);
        content.setPadding(new javafx.geometry.Insets(10, 0, 0, 0));
        body.setCenter(content);
    }

    private String value(String kind, String text) {
        if (text == null || text.isBlank()) return "—";
        if (kind.equals("ENDPOINT")) {
            String[] parts = text.split(" · ", 3);
            if (parts.length == 3) return ui.translated("status.", parts[0]) + " · "
                    + ui.translated("endpointClass.", parts[1]) + " · " + ui.translated("status.", parts[2]);
        }
        return switch (kind) {
            case "ASSEMBLY", "CLASS", "METHOD", "LIBRARY" -> ui.translated("status.", text);
            default -> text;
        };
    }
}
