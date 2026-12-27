package openthedoor.desktop;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

final class Controls {
    private Controls() {}

    static Label label(String text, String... classes) {
        Label l = new Label(text);
        l.getStyleClass().addAll(classes);
        return l;
    }

    static Label note(String text) {
        Label l = label(text, "muted");
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    static Button button(String text, Runnable action, String... classes) {
        var b = new Button(text);
        b.getStyleClass().addAll(classes);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    static HBox row(double gap, Node... nodes) {
        var row = new HBox(gap, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    static Region space() {
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    static VBox panel(double gap, Node... nodes) {
        var p = new VBox(gap, nodes);
        p.getStyleClass().add("panel");
        p.setPadding(new Insets(20));
        return p;
    }

    static SVGPath icon(String key) {
        var path = new SVGPath();
        path.setContent(switch (key) {
            case "overview" -> "M2 2H10V10H2Z M14 2H22V10H14Z M2 14H10V22H2Z M14 14H22V22H14Z";
            case "projects" -> "M2 21V4H10L13 7H22V21Z M2 11H22";
            case "sessions" -> "M3 5V11H9 M3 11A9.5 9.5 0 1 1 5 18 M12 7V13L16 15";
            case "endpoints" -> "M3 3H9V9H3Z M15 15H21V21H15Z M9 6H18V11 M6 13V18H15";
            case "analysis" -> "M10 2A8 8 0 1 1 9.99 2 M16 16L22 22 M6 10H14 M10 6V14";
            case "comparison" -> "M9 5H3V20H9Z M15 5H21V20H15Z M12 2V3 M12 7V9 M12 13V15 M12 19V22";
            case "investigation" -> "M18 10V3H4V21H10 M8 8H14 M8 12H10 M16 12A4 4 0 1 1 15.99 12 M19 19L22 22";
            case "servers" -> "M2 3H22V10H2Z M2 14H22V21H2Z M6 6.5H7 M6 17.5H7 M12 6.5H18 M12 17.5H18";
            case "lab" -> "M8 2H16 M10 2V9L3 20Q2 22 5 22H19Q22 22 21 20L14 9V2 M7 14H17 M10 18H11";
            case "inspector" -> "M2 5V2H7 M17 2H22V7 M22 17V22H17 M7 22H2V17 M7 8V16 M11 8V16 M15 8V16 M19 8V16";
            case "discovery" -> "M12 2 A10 10 0 1 1 2 12 M12 7 A5 5 0 1 1 7 12 M12 12 L3 3";
            case "listener" -> "M1 12H6L10 3L14 21L18 12H23";
            case "doctor" -> "M12 2L21 6V12Q21 19 12 23Q3 19 3 12V6Z M8 12L11 15L16 9";
            case "legacy" -> "M4 3H20Q22 3 22 5V19Q22 21 20 21H4Q2 21 2 19V5Q2 3 4 3Z M2 8H22 M7 12L10 15L7 18 M13 18H17";
            case "upload" -> "M12 16V2 M6 8L12 2L18 8 M2 15V20Q2 22 4 22H20Q22 22 22 20V15";
            case "folder" -> "M2 21V4H10L13 7H22V21Z M2 11H22";
            case "light" -> "M12 2V4 M12 20V22 M2 12H4 M20 12H22 M5 5L6 6 M18 18L19 19 M5 19L6 18 M18 6L19 5 M12 7A5 5 0 1 1 11.99 7";
            case "dark" -> "M20 16A10 10 0 1 1 8 3A10 10 0 0 0 20 16Z";
            default -> throw new IllegalArgumentException(key);
        });
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);
        path.getStyleClass().add("glyph");
        return path;
    }
}
