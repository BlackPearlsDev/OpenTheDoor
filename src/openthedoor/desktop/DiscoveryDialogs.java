package openthedoor.desktop;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import openthedoor.discovery.Discovery.*;
import openthedoor.discovery.nativecap.Npcap;
import openthedoor.discovery.nativecap.Npcap.Device;

import static openthedoor.desktop.Controls.*;
import static openthedoor.desktop.NetworkControls.*;
import static openthedoor.desktop.DiscoveryPane.visible;

/** Local consent and limits. Opening an interface list never starts a capture. */
final class DiscoveryDialogs {
    private final DiscoveryPane pane;
    private final Workspace ui;
    private String t(String key) { return pane.t(key); }

    DiscoveryDialogs(DiscoveryPane pane) { this.pane = pane; this.ui = pane.ui; }

    private Dialog<ButtonType> prompt(String title, String action, Node content, int width) {
        var dialog = dialog(ui, t(title), "dc-" + title + "Dialog", content, width);
        var ok = new ButtonType(t(action), ButtonBar.ButtonData.OK_DONE);
        var cancel = new ButtonType(ui.t("cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        var buttons = dialog.getDialogPane();
        buttons.getButtonTypes().setAll(ok, cancel);
        var commit = (Button)buttons.lookupButton(ok);
        commit.setDefaultButton(false);
        commit.setId("dc-" + action + "Confirm");
        return dialog;
    }

    private Button commit(Dialog<ButtonType> dialog) {
        var buttons = dialog.getDialogPane();
        return (Button)buttons.lookupButton(buttons.getButtonTypes().getFirst());
    }

    private boolean accepted(Dialog<ButtonType> dialog) {
        return dialog.showAndWait().orElse(null) == dialog.getDialogPane().getButtonTypes().getFirst();
    }

    void choose() {
        var choose = new FileChooser();
        choose.setTitle(t("import"));
        choose.getExtensionFilters().setAll(
                new FileChooser.ExtensionFilter("PCAP / PCAPNG", "*.pcap", "*.pcapng", "*.cap"),
                new FileChooser.ExtensionFilter(t("allFiles"), "*.*"));
        var file = choose.showOpenDialog(ui.stage);
        if (file != null) authorize(file.toPath());
    }

    private CheckBox option(String key) {
        var check = new CheckBox(t(key));
        check.setId("dc-" + key);
        check.setWrapText(true);
        return check;
    }

    void authorize(Path path) {
        var copy = option("copy");
        var consent = option("authorized");
        var alert = note(t("privacy"));
        alert.getStyleClass().add("warning");
        var content = new VBox(10, label(ui.project().name(), "section"), note(path.getFileName().toString()),
                alert, note(t("referenceHint")), copy, note(t("copyHint")), consent);
        var dialog = prompt("import", "import", content, 512);
        commit(dialog).disableProperty().bind(consent.selectedProperty().not());
        if (accepted(dialog)) pane.file(path, copy.isSelected());
    }

    void export(Summary summary) {
        var format = new ComboBox<Export>();
        format.getItems().addAll(Export.JSON, Export.CSV, Export.MARKDOWN);
        if (summary.rawAvailable()) format.getItems().addAll(Export.PCAP, Export.PCAPNG);
        format.setId("dc-exportFormat");
        format.getSelectionModel().selectFirst();
        var raw = option("rawConsent");
        var warning = note(t("rawHint"));
        warning.getStyleClass().add("warning");
        var content = new VBox(10, note(summary.name()), labeled(t("outputFormat"), format), note(t("exportHint")),
                warning, raw);
        if (!summary.rawAvailable()) content.getChildren().add(note(t("noRaw")));
        var dialog = prompt("export", "export", content, 532);
        Runnable update = () -> {
            boolean binary = format.getValue() == Export.PCAP || format.getValue() == Export.PCAPNG;
            visible(warning, binary);
            visible(raw, binary);
            commit(dialog).setDisable(binary && !raw.isSelected());
        };
        format.setOnAction(e -> { raw.setSelected(false); update.run(); });
        raw.setOnAction(e -> update.run());
        update.run();
        if (!accepted(dialog)) return;
        var selected = format.getValue();
        String ext = selected == Export.MARKDOWN ? "md" : selected.name().toLowerCase(Locale.ROOT);
        var choose = new FileChooser();
        choose.setTitle(t("export"));
        choose.setInitialFileName("capture-" + summary.progress().id() + "." + ext);
        choose.getExtensionFilters().add(new FileChooser.ExtensionFilter(selected.toString(), "*." + ext));
        var target = choose.showSaveDialog(ui.stage);
        if (target == null) return;
        var data = pane.service().data();
        boolean include = raw.isSelected();
        ui.async(() -> {
            try {
                data.export(summary.progress().id(), selected, target.toPath(), include);
                return "saved";
            } catch (IOException e) {
                String code = Objects.toString(e.getMessage(), "");
                return code.equals("CHANGED") ? code : "exportError";
            }
        }, result -> ui.log(t(result)));
    }

    private record Probe(String status, String version, List<Device> devices) {}

    void live() {
        var source = pane.service();
        ui.async(() -> {
            var status = Npcap.status();
            var version = Npcap.version();
            try { return new Probe(status, version, Npcap.devices()); }
            catch (IOException e) { return new Probe("ENUMERATION", version, List.of()); }
        }, probe -> {
            if (source == pane.service() && ui.discoveryVisible()) new Live(probe).open();
        }, () -> ui.log(t("LOAD_ERROR")));
    }

    private final class Live {
        private final Probe probe;
        private final TableView<Device> devices = table(ui, "dc-devices", "absent");
        private final CheckBox consent = option("authorized"), copy = option("retain"), processes = option("processes");
        private final CheckBox expert = option("expert");
        private final TextField filter = field("dc-bpf", "", "udp and host 127.0.0.1 and port 23456");
        private final TextField port = field("dc-port", "", "23456");
        private final ComboBox<String> protocol = new ComboBox<>();
        private final TextField seconds = field("dc-seconds", "60", t("seconds"));
        private final TextField snaplen = field("dc-snaplen", "65535", t("col.snaplen"));
        private final TextField max = field("dc-max", "256", t("quota"));
        private final TextField part = field("dc-partSize", "32", t("partSize"));
        private final Label error = note(""), info = note(t("chooseDevice"));
        private Options options;
        private String expression;

        Live(Probe probe) { this.probe = probe; }

        void open() {
            boolean ready = "READY".equals(probe.status());
            var status = note("Npcap " + probe.version() + "   ·   " + t(probe.status()));
            status.getStyleClass().add(ready ? "success" : "warning");
            var form = new VBox(9, status);
            if (!ready) {
                var link = new Hyperlink("https://npcap.com/");
                link.setOnAction(e -> ui.async(() -> {
                    java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://npcap.com/"));
                    return true;
                }, ok -> {}, () -> ui.log("https://npcap.com/")));
                form.getChildren().addAll(note(t("nativeHelp")), link);
            }
            column(devices, t("col.name"), 195, Device::name);
            column(devices, t("col.type"), 112, Device::type);
            column(devices, t("col.state"), 90, Device::state);
            column(devices, t("available"), 110, d -> yes(d.available()));
            column(devices, t("virtual"), 100, d -> yes(d.virtual()));
            column(devices, "Loopback", 104, d -> yes(d.loopback()));
            column(devices, t("addresses"), 188, d -> String.join("  ", d.addresses()));
            column(devices, t("col.description"), 260, Device::description);
            column(devices, t("id"), 320, Device::id);
            devices.getItems().setAll(probe.devices());
            devices.setPrefHeight(145);
            form.getChildren().addAll(label(t("interfaces"), "section"), devices, info);
            protocol.getItems().setAll("TCP", "UDP");
            protocol.setValue("TCP");
            protocol.setId("dc-transport");
            var simple = row(8, labeled(t("col.transport"), protocol), labeled(t("servicePort"), port));
            var advanced = new VBox(8, labeled(t("scope"), filter), note(t("filterRules")),
                    row(8, labeled(t("col.snaplen"), snaplen), labeled(t("partSize"), part)));
            visible(advanced, false);
            expert.setOnAction(e -> {
                visible(simple, !expert.isSelected());
                visible(advanced, expert.isSelected());
                consent.setSelected(false);
            });
            error.getStyleClass().add("warning");
            if (ready) form.getChildren().addAll(expert, simple, advanced,
                    row(8, labeled(t("seconds"), seconds), labeled(t("quota"), max)),
                    note(t("privacy")), note(t("liveHint")), copy, processes, consent, error);
            var dialog = prompt("live", "start", form, 690);
            var start = commit(dialog);
            start.setDisable(true);
            devices.getSelectionModel().selectedItemProperty().addListener((o,b,d) -> {
                consent.setSelected(false);
                info.setText(d == null ? t("chooseDevice") : d.id() + "\n" + d.description() + "\n"
                        + String.join("  ", d.addresses()));
            });
            consent.selectedProperty().addListener((o,b,allowed) -> {
                var device = devices.getSelectionModel().getSelectedItem();
                start.setDisable(!ready || !allowed || device == null || !device.available());
                if (allowed && start.isDisabled()) error.setText(t("chooseDevice"));
            });
            start.addEventFilter(ActionEvent.ACTION, e -> {
                try {
                    String portValue = port.getText().strip();
                    if (!expert.isSelected() && !portValue.matches("[0-9]{1,5}")) throw new IllegalArgumentException();
                    expression = Npcap.validate(expert.isSelected() ? filter.getText()
                            : protocol.getValue() + " and port " + portValue);
                } catch (IllegalArgumentException ex) {
                    error.setText(t("filterRules"));
                    e.consume();
                    return;
                }
                try {
                    long quota = Math.multiplyExact(Long.parseLong(max.getText().strip()), 1048576L);
                    long rotation = expert.isSelected() ? Math.multiplyExact(Long.parseLong(part.getText().strip()), 1048576L)
                            : Math.min(quota, 32L << 20);
                    options = new Options(copy.isSelected(), processes.isSelected(),
                            expert.isSelected() ? Integer.parseInt(snaplen.getText().strip()) : 65535,
                            Integer.parseInt(seconds.getText().strip()), quota, rotation);
                } catch (IllegalArgumentException | ArithmeticException ex) {
                    error.setText(t("limitRules"));
                    e.consume();
                }
            });
            if (accepted(dialog) && options != null) {
                String id = devices.getSelectionModel().getSelectedItem().id();
                pane.start(() -> pane.service().live(id, expression, options));
            }
        }

        private String yes(boolean value) { return t(value ? "yes" : "no"); }
    }
}
