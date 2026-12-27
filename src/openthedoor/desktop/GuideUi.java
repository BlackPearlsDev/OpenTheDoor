package openthedoor.desktop;

import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Shared reading order, flexible text and keyboard-accessible controls for guided screens. */
final class GuideUi {
    private static final PseudoClass TALL = PseudoClass.getPseudoClass("tall");
    private static final PseudoClass EXTRA_TALL = PseudoClass.getPseudoClass("extra-tall");

    private GuideUi() {}

    static ScrollPane page(Node... nodes) {
        var frame = new StackPane(stack(nodes));
        frame.setAlignment(Pos.TOP_CENTER);
        frame.setMinWidth(0);
        var scroll = new ScrollPane(frame);
        scroll.setFitToWidth(true);
        scroll.setFocusTraversable(false);
        scroll.getStyleClass().add("guide-scroll");
        scroll.heightProperty().addListener((o, before, height) -> {
            scroll.pseudoClassStateChanged(TALL, height.doubleValue() >= 790);
            scroll.pseudoClassStateChanged(EXTRA_TALL, height.doubleValue() >= 1100);
        });
        return scroll;
    }

    static VBox stack(Node... nodes) {
        var box = new VBox(18, nodes);
        box.getStyleClass().add("guide-page");
        box.setMinWidth(0);
        box.setMaxWidth(1100);
        return box;
    }

    static VBox card(Node... nodes) {
        var box = new VBox(12, nodes);
        box.getStyleClass().add("guide-card");
        return box;
    }

    static Label heading(String title) { return copy(title, "guide-heading"); }
    static Label section(String title) { return copy(title, "section"); }
    static Label intro(String message) { return copy(message, "guide-intro"); }
    static Label text(String message) { return copy(message, "guide-text"); }
    static Label caption(String message) { return copy(message, "guide-caption"); }
    static Label warning(String message) { return copy(message, "warning"); }

    private static Label copy(String message, String style) {
        var label = Controls.label(message, style);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMaxWidth(Double.MAX_VALUE);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static Button primary(String id, String text, Runnable task) { return action(id, text, task, "primary"); }
    static Button secondary(String id, String text, Runnable task) { return action(id, text, task, "secondary"); }
    static Button link(String id, String text, Runnable task) { return action(id, text, task, "link"); }
    static Button danger(String id, String text, Runnable task) { return action(id, text, task, "danger"); }

    private static Button action(String id, String text, Runnable task, String style) {
        var button = Controls.button(text, task, "guide-action", style);
        button.setMnemonicParsing(false);
        button.setId(id);
        return button;
    }

    static FlowPane actions(Node... nodes) {
        var group = new FlowPane(10, 8, nodes);
        group.setAlignment(Pos.CENTER_LEFT);
        return group;
    }

    static TitledPane details(String title, Node content) {
        var pane = new TitledPane(title, content);
        pane.getStyleClass().add("guide-details");
        pane.setAnimated(false);
        pane.setExpanded(false);
        pane.setFocusTraversable(true);
        return pane;
    }

    static HBox fact(String name, String value) {
        var label = caption(name);
        label.setPrefWidth(200);
        var body = text(value);
        body.setPrefWidth(360);
        HBox.setHgrow(body, Priority.ALWAYS);
        var row = new HBox(18, label, body);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    static VBox empty(String icon, String title, String body, Node... buttons) {
        var symbol = Controls.icon(icon);
        var message = new VBox(8, heading(title), intro(body));
        if (buttons.length != 0) message.getChildren().add(actions(buttons));
        HBox.setHgrow(message, Priority.ALWAYS);
        var row = new HBox(16, symbol, message);
        var box = card(row);
        box.getStyleClass().add("guide-empty");
        return box;
    }
}
