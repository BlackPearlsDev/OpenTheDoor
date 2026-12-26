package openthedoor.desktop;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import static openthedoor.desktop.Controls.*;

/** A virtualized, server-sorted table. Each request owns a snapshot of its filters. */
final class ExplorerControls<T> {
    static final int SIZE = 50;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    final TableView<T> table = new TableView<>();
    final HBox pager;
    private final Workspace ui;
    private final Label range = label("", "muted");
    private final Button previous, next, first, last;
    private final String empty;
    private Runnable reload;
    private boolean sortScheduled;
    private int page, lastPage;
    private long request;

    record Rows<T>(List<T> rows, long total, String message) {
        Rows(List<T> rows, long total) { this(rows, total, null); }
    }

    ExplorerControls(Workspace ui, String id, String empty) {
        this.ui = ui;
        this.empty = empty;
        table.setId(id);
        table.setMinHeight(92);
        VBox.setVgrow(table, Priority.ALWAYS);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        first = navigation("«", "firstPage", () -> move(0));
        previous = navigation("‹", "previousPage", () -> move(page - 1));
        next = navigation("›", "nextPage", () -> move(page + 1));
        last = navigation("»", "lastPage", () -> move(lastPage));
        pager = row(6, range, space(), first, previous, next, last);
    }

    private Button navigation(String caption, String key, Runnable action) {
        var b = button(caption, action, "compact");
        b.setId(table.getId() + "-" + key);
        b.setAccessibleText(ui.t(key));
        b.setTooltip(new Tooltip(ui.t(key)));
        return b;
    }

    private void move(int target) {
        page = Math.max(0, Math.min(lastPage, target));
        reload.run();
    }

    int page() { return page; }
    int offset() { return page * SIZE; }
    void reset() { move(0); }
    void refresh() { reload.run(); }
    void load(Runnable reload) {
        this.reload = reload;
        // A narrow window must still allow the full date and event counters to be read.
        double preferred = table.getColumns().stream().mapToDouble(TableColumn::getPrefWidth).sum();
        table.widthProperty().addListener((o, before, now) -> {
            var policy = now.doubleValue() < preferred
                    ? TableView.UNCONSTRAINED_RESIZE_POLICY : TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN;
            if (policy != table.getColumnResizePolicy()) table.setColumnResizePolicy(policy);
        });
        refresh();
    }

    void request(Callable<Rows<T>> fetch) {
        long ticket = ++request;
        table.getItems().clear();
        table.setPlaceholder(note(ui.t("checking")));
        range.setText("");
        pager.setDisable(true);
        ui.async(fetch, result -> {
            if (request != ticket) return;
            lastPage = (int) (Math.max(0L, result.total() - 1) / SIZE);
            if (page > lastPage) {
                move(lastPage);
                return;
            }
            table.setPlaceholder(note(ui.t(result.message() == null ? empty : result.message())));
            table.getItems().setAll(result.rows());
            range.setText(result.total() == 0 ? "0" :
                    (offset() + 1) + "–" + (offset() + result.rows().size()) + "   /   " + result.total());
            first.setDisable(page == 0);
            previous.setDisable(page == 0);
            next.setDisable(page >= lastPage);
            last.setDisable(page >= lastPage);
            pager.setDisable(false);
        }, () -> {
            if (request == ticket) table.setPlaceholder(note(ui.t("explorerReadError")));
        });
    }

    void column(String sort, String title, int width, Function<T, ?> display) {
        var col = new TableColumn<T, String>(title);
        col.setUserData(sort);
        col.setSortable(sort != null);
        col.setMinWidth(Math.min(75, width));
        col.setPrefWidth(width);
        col.setCellValueFactory(row -> {
            Object value = display.apply(row.getValue());
            return new ReadOnlyStringWrapper(value == null ? "—" : value.toString());
        });
        col.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String text, boolean empty) {
                super.updateItem(text, empty);
                setText(empty ? null : text);
                setTooltip(empty ? null : new Tooltip(text));
            }
        });
        table.getColumns().add(col);
    }

    void sortBy(String key, boolean ascending, BiConsumer<String, Boolean> onSort) {
        table.getColumns().stream().filter(c -> key.equals(c.getUserData())).findFirst().ifPresent(c -> {
            c.setSortType(ascending ? TableColumn.SortType.ASCENDING : TableColumn.SortType.DESCENDING);
            table.getSortOrder().add(c);
        });
        table.setSortPolicy(v -> {
            if (reload != null) {
                var col = v.getSortOrder().isEmpty() ? null : v.getSortOrder().getLast();
                onSort.accept(col == null ? key : col.getUserData().toString(),
                        col == null ? ascending : col.getSortType() == TableColumn.SortType.ASCENDING);
                // TableView restores selected indices synchronously after a sort. Replacing the
                // rows during that operation can invalidate its selection before it is restored.
                if (!sortScheduled) {
                    sortScheduled = true;
                    Platform.runLater(() -> {
                        sortScheduled = false;
                        if (table.getScene() != null) reset();
                    });
                }
            }
            return true;
        });
    }

    void openWith(Consumer<T> action) {
        table.setRowFactory(t -> {
            var row = new TableRow<T>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()
                        && e.getButton() == javafx.scene.input.MouseButton.PRIMARY) action.accept(row.getItem());
            });
            return row;
        });
        table.setOnKeyPressed(e -> {
            var selected = selected();
            if (e.getCode() == KeyCode.ENTER && selected != null) {
                e.consume();
                action.accept(selected);
            }
        });
    }

    T selected() { return table.getSelectionModel().getSelectedItem(); }

    TextField search(String existing, String hint, Consumer<String> onSearch) {
        TextField field = new TextField(existing);
        field.setId(table.getId() + "-search");
        field.setPromptText(ui.t(hint));
        field.setAccessibleText(ui.t(hint));
        HBox.setHgrow(field, Priority.ALWAYS);
        var delay = new PauseTransition(Duration.millis(250));
        delay.setOnFinished(e -> {
            if (field.getScene() != null) reset();
        });
        field.textProperty().addListener((o, a, b) -> {
            onSearch.accept(b);
            delay.playFromStart();
        });
        field.setOnAction(e -> {
            delay.stop();
            reset();
        });
        return field;
    }

    static String date(long at) { return DATE.format(Instant.ofEpochMilli(at)); }

    static void style(Workspace ui, Dialog<?> dialog) {
        dialog.initOwner(ui.stage);
        var pane = dialog.getDialogPane();
        var scene = ui.stage.getScene();
        pane.getStylesheets().setAll(scene.getStylesheets());
        pane.getStyleClass().addAll("workspace", scene.getRoot().getStyleClass().contains("light") ? "light" : "dark");
    }
}
