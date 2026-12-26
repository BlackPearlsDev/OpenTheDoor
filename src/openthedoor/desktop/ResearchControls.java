package openthedoor.desktop;

import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;
import openthedoor.scan.Analysis.Fact;
import openthedoor.storage.Research.Summary;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import static openthedoor.desktop.ExplorerControls.*;

final class ResearchControls {
    private ResearchControls() {}

    static ComboBox<Summary> history(Workspace ui, String id, String key) {
        var box = new ComboBox<Summary>();
        box.setId(id);
        box.setMinWidth(80);
        box.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(box, Priority.ALWAYS);
        box.setAccessibleText(ui.t(key));
        box.setPromptText(ui.t(key));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(Summary scan) {
                if (scan == null) return "";
                String name = scan.name().isBlank() ? ui.t("sampleName") : scan.name();
                return "#" + scan.id() + "  ·  " + date(scan.created()) + "  ·  " + name;
            }
            @Override public Summary fromString(String value) { throw new UnsupportedOperationException(); }
        });
        box.valueProperty().addListener((o, a, b) -> box.setTooltip(new Tooltip(box.getConverter().toString(b))));
        return box;
    }

    static ComboBox<String> choices(Workspace ui, String id, String title, List<String> codes,
                                     Function<String, String> translate) {
        var box = new ComboBox<String>();
        box.setId(id);
        box.setAccessibleText(ui.t(title));
        box.setConverter(new StringConverter<>() {
            @Override public String toString(String code) {
                return code == null || code.isEmpty() ? ui.t(title) : translate.apply(code);
            }
            @Override public String fromString(String value) { throw new UnsupportedOperationException(); }
        });
        box.getItems().add("");
        box.getItems().addAll(codes);
        box.getSelectionModel().selectFirst();
        return box;
    }

    static TextArea detail(Workspace ui, String key) {
        var text = new TextArea();
        text.setEditable(false);
        text.setWrapText(true);
        text.setAccessibleText(ui.t(key));
        text.setPrefColumnCount(18);
        text.setMinHeight(44);
        text.setPromptText(ui.t("selectRow"));
        return text;
    }

    static boolean matches(String term, String... values) {
        if (term.isEmpty()) return true;
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(term)) return true;
        }
        return false;
    }

    static <T> Rows<T> page(List<T> contents, int start) {
        return new Rows<>(contents.subList(Math.min(start, contents.size()), Math.min(start + SIZE, contents.size())),
                contents.size());
    }

    static String displayPath(Workspace ui, String path) {
        return "@".equals(path) ? ui.t("inputFile") : path;
    }

    static String format(Workspace ui, String code) {
        return "UNKNOWN".equals(code) ? ui.t("unknownFormat") : code;
    }

    static String warning(Workspace ui, Fact fact) {
        var message = ui.translated("warning.", fact.key());
        if (message.equals(fact.key())) message = ui.translated("warning.", fact.value());
        return message;
    }

    static String engineName(Workspace ui, String key) {
        return switch (key) {
            case "Unknown" -> ui.t("status.UNKNOWN");
            case "Android native" -> ui.t("nativeAndroid");
            default -> key;
        };
    }

    static String encoding(Workspace ui, String code) {
        return switch (code) {
            case "STRUCTURED" -> ui.t("structureEncoding");
            case "BINARY" -> ui.t("binaryEncoding");
            default -> code;
        };
    }
}
