package openthedoor.desktop;

import java.util.*;
import java.util.function.Supplier;
import javafx.animation.*;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.Duration;
import openthedoor.capture.CaptureStats;
import static openthedoor.desktop.Controls.*;

/** Samples writer counters without holding a service lock or waiting for the storage thread. */
final class SaveProgress {
    record Counts(long pending, long written, boolean failed) {
        static final Counts EMPTY = new Counts(0,0,false);
        static Counts of(CaptureStats stats) {
            return stats == null ? EMPTY : new Counts(stats.pending(), stats.recorded(),
                    stats.storageFailure() || stats.incomplete() + stats.rejected() > 0);
        }
        Counts plus(Counts other) {
            return new Counts(pending + other.pending, written + other.written, failed || other.failed);
        }
    }

    private final Workspace ui;
    private final BorderPane root;
    private final ProgressBar bar = new ProgressBar();
    private final Label message = note("");
    private final HBox box = row(12, bar, message);
    private final Timeline timer = new Timeline(new KeyFrame(Duration.millis(250), e -> sample()));
    private final Map<Object,Supplier<Counts>> sources = new HashMap<>();
    private boolean failed;
    private long initial;

    SaveProgress(Workspace ui, BorderPane root) {
        this.ui = ui;
        this.root = root;
        bar.setId("saveProgress");
        message.setId("saveMessage");
        box.setPadding(new Insets(10,16,10,16));
        box.getStyleClass().add("metrics");
        timer.setCycleCount(Animation.INDEFINITE);
    }

    void watch(Object owner, Supplier<Counts> source) {
        if (sources.isEmpty()) failed = false;
        sources.put(owner, source);
        initial = total().written;
        root.setTop(box);
        sample();
        timer.play();
    }

    private Counts total() {
        return sources.values().stream().map(Supplier::get).reduce(Counts.EMPTY, Counts::plus);
    }

    private void sample() {
        Counts counts = total();
        long written = Math.max(0, counts.written - initial);
        long pending = Math.max(0, counts.pending);
        bar.setProgress(pending == 0 ? -1 : (double) written / (written + pending));
        message.setText(ui.t("draining") + "   ·   " + pending + " " + ui.t("remaining")
                + (counts.failed ? "   ·   " + ui.t("captureWarning") : ""));
    }

    void done(Object owner, boolean error) {
        var source = sources.remove(owner);
        if (source == null) return;
        failed |= error || source.get().failed;
        if (!sources.isEmpty()) return;
        timer.stop();
        root.setTop(null);
        ui.log(ui.t(failed ? "drainError" : "drained"));
    }

    void closing() {
        sources.clear();
        watch(ui, () -> ui.network.counts(null).plus(ui.listener.counts()).plus(ui.discovery.counts()));
        root.getCenter().setDisable(true);
        root.getLeft().setDisable(true);
    }

    void finished(boolean error) {
        failed |= error || total().failed;
        timer.stop();
        sources.clear();
        bar.setProgress(1);
        message.setText(ui.t(failed ? "drainError" : "drained"));
        ui.stage.setOnCloseRequest(null);
        if (failed) {
            message.getStyleClass().add("warning");
            box.getChildren().add(button(ui.t("netClose"), ui.stage::hide, "compact"));
        } else {
            var delay = new PauseTransition(Duration.millis(900));
            delay.setOnFinished(e -> ui.stage.hide());
            delay.play();
        }
    }
}
