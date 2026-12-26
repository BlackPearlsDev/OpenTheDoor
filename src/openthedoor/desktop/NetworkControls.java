package openthedoor.desktop;

import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import static openthedoor.desktop.Controls.*;

final class NetworkControls {
    private NetworkControls() {}

    static FlowPane actions(Node... nodes) {
        var line = new FlowPane(7, 6, nodes);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    static Button action(Workspace ui, String key, String id, Runnable task, String... classes) {
        var button = button(ui.t(key), task, classes);
        if (!button.getStyleClass().contains("compact")) button.getStyleClass().add("compact");
        button.setId(id);
        return button;
    }

    static TextField field(String id, String initial, String description) {
        var value = new TextField(initial);
        value.setId(id);
        value.setPromptText(description);
        value.setAccessibleText(description);
        value.setPrefColumnCount(12);
        HBox.setHgrow(value, Priority.ALWAYS);
        return value;
    }

    static VBox labeled(String title, Node control) {
        var name = label(title,"muted");
        name.setLabelFor(control);
        var box = new VBox(4, name, control);
        box.setMinWidth(0);
        HBox.setHgrow(box, Priority.ALWAYS);
        return box;
    }

    static <T> StringConverter<T> display(Function<T, String> formatter) {
        return new StringConverter<>() {
            @Override public String toString(T value) { return value == null ? "" : formatter.apply(value); }
            @Override public T fromString(String value) { return null; }
        };
    }

    static <T> TableView<T> table(Workspace ui, String id, String empty) {
        var table = new TableView<T>();
        table.setId(id);
        table.setPlaceholder(note(ui.t(empty)));
        table.setMinHeight(116);
        table.setPrefHeight(210);
        table.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(table, Priority.ALWAYS);
        table.widthProperty().addListener((o, before, now) -> {
            double wanted = table.getColumns().stream().mapToDouble(TableColumn::getPrefWidth).sum();
            var policy = now.doubleValue() < wanted ? TableView.UNCONSTRAINED_RESIZE_POLICY
                    : TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN;
            if (policy!=table.getColumnResizePolicy()) table.setColumnResizePolicy(policy);
        });
        return table;
    }

    static <T,R> void column(TableView<T> table, String title, int width, Function<T, R> value) {
        var c = new TableColumn<T,R>(title);
        c.setPrefWidth(width);
        c.setCellValueFactory(e -> new ReadOnlyObjectWrapper<>(value.apply(e.getValue())));
        c.setCellFactory(tc -> new TableCell<>() {
            @Override protected void updateItem(R item, boolean empty) {
                super.updateItem(item,empty);
                var text = empty || item == null ? null : item.toString();
                setText(text);
                setTooltip(text == null ? null : new Tooltip(text));
            }
        });
        table.getColumns().add(c);
    }

    static Dialog<ButtonType> dialog(Workspace ui,String title,String id,Node content,int width) {
        var dialog = new Dialog<ButtonType>();
        dialog.setTitle(title);
        ExplorerControls.style(ui,dialog);
        dialog.setResizable(true);
        var pane = dialog.getDialogPane();
        pane.setId(id);
        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPadding(new Insets(8));
        scroll.setPrefViewportWidth(Math.min(width, Math.max(410, ui.stage.getWidth()-120)));
        scroll.setMaxHeight(Math.max(280,Math.min(570, ui.stage.getHeight()-190)));
        pane.setContent(scroll);
        return dialog;
    }

    static boolean confirm(Workspace ui,String title,String message,boolean destructive) {
        var confirm = new ButtonType(title,ButtonBar.ButtonData.OTHER);
        var cancel = new ButtonType(ui.t("cancel"),ButtonBar.ButtonData.CANCEL_CLOSE);
        var alert = new Alert(Alert.AlertType.CONFIRMATION,message,cancel,confirm);
        ExplorerControls.style(ui,alert);
        alert.setTitle(title);
        alert.setHeaderText(null);
        var button = (Button)alert.getDialogPane().lookupButton(confirm);
        if(destructive) button.getStyleClass().add("danger");
        button.setDefaultButton(false);
        button.setId("networkConfirm");
        ((Button)alert.getDialogPane().lookupButton(cancel)).setDefaultButton(true);
        return alert.showAndWait().orElse(cancel)==confirm;
    }
}
