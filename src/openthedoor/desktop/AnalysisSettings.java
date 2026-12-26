package openthedoor.desktop;

import javafx.event.ActionEvent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import openthedoor.scan.Analysis.Options;
import openthedoor.scan.ScanLimits;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static openthedoor.desktop.Controls.*;

final class AnalysisSettings {
    private final Workspace ui;
    private final Map<String, TextField> fields = new LinkedHashMap<>();
    private final CheckBox metadata, engines, protocols;
    private final TextArea signatures = new TextArea();

    AnalysisSettings(Workspace ui) {
        this.ui = ui;
        metadata = new CheckBox(ui.t("kind.METADATA"));
        engines = new CheckBox(ui.t("technologies"));
        protocols = new CheckBox(ui.t("kind.PROTOCOL"));
    }

    void edit(Options current, Consumer<Options> onSave) {
        var dialog = new Dialog<Void>();
        dialog.setTitle(ui.t("expert"));
        ExplorerControls.style(ui, dialog);
        var pane = dialog.getDialogPane();
        var apply = new ButtonType(ui.t("apply"), ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().setAll(apply, new ButtonType(ui.t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE));
        var limits = new GridPane();
        limits.setHgap(12);
        limits.setVgap(6);
        field(limits, "entryMiB", "1–2048");
        field(limits, "totalMiB", "1–8192");
        field(limits, "depth", "0–8");
        field(limits, "maxEntries", "1–50000");
        field(limits, "maxFacts", "1–50000");
        field(limits, "maxStrings", "0–50000");
        field(limits, "minLength", "2–128");
        signatures.setAccessibleText(ui.t("signatures"));
        signatures.setId("signatures");
        signatures.setPromptText("example.test=API");
        signatures.setPrefRowCount(3);
        signatures.setPrefColumnCount(34);
        signatures.getStyleClass().add("mono");
        var reset = button(ui.t("defaults"), () -> populate(Options.DEFAULT), "compact");
        reset.setId("defaultSettings");
        var error = note("");
        error.getStyleClass().add("warning");
        var options = new VBox(10, row(5, label(ui.t("nextScan"), "section"), space(), reset),
                note(ui.t("expertHint")), row(16, metadata, engines, protocols), new Separator(),
                limits, new Separator(), label(ui.t("signatures"), "section"),
                note(ui.t("signatureHint")), signatures,
                note(String.join(" · ", Options.CATEGORIES.stream().sorted().toList())), error);
        populate(current);
        var scroll = new ScrollPane(options);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportWidth(515);
        scroll.setPrefViewportHeight(Math.min(650, ui.stage.getHeight() - 150));
        pane.setContent(scroll);
        var save = pane.lookupButton(apply);
        save.getStyleClass().add("primary");
        save.setId("applySettings");
        save.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                var limitsValue = new ScanLimits((long) number("entryMiB") << 20, (long) number("totalMiB") << 20,
                        number("maxEntries"), number("depth"), number("maxFacts"));
                onSave.accept(new Options(limitsValue, number("maxStrings"), number("minLength"),
                        metadata.isSelected(), engines.isSelected(), protocols.isSelected(), signatures.getText().strip()));
            } catch (IllegalArgumentException ex) {
                event.consume();
                error.setText(ui.t("invalidSettings"));
                scroll.setVvalue(1);
            }
        });
        dialog.showAndWait();
    }

    private void field(GridPane grid, String key, String range) {
        var input = new TextField();
        input.setPrefColumnCount(7);
        input.getStyleClass().add("compact-field");
        input.setId(key);
        input.setAccessibleText(ui.t(key));
        grid.addRow(fields.size(), label(ui.t(key)), input, label(range, "muted"));
        fields.put(key, input);
    }

    private int number(String key) { return Integer.parseInt(fields.get(key).getText().strip()); }

    private void populate(Options options) {
        var limits = options.limits();
        fields.get("entryMiB").setText(String.valueOf(limits.maxEntryBytes() >> 20));
        fields.get("totalMiB").setText(String.valueOf(limits.maxTotalBytes() >> 20));
        fields.get("maxEntries").setText(String.valueOf(limits.maxEntries()));
        fields.get("depth").setText(String.valueOf(limits.maxDepth()));
        fields.get("maxFacts").setText(String.valueOf(limits.maxFindings()));
        fields.get("maxStrings").setText(String.valueOf(options.maxStrings()));
        fields.get("minLength").setText(String.valueOf(options.minLength()));
        signatures.setText(options.signatures());
        metadata.setSelected(options.metadata());
        engines.setSelected(options.engines());
        protocols.setSelected(options.protocols());
    }
}
