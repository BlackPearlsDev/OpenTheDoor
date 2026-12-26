package openthedoor.log;

import openthedoor.capture.CaptureStats;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

/** A successful append acknowledges the entire batch. */
interface SessionSink {
    void append(List<CaptureEntry> batch) throws IOException, SQLException;
    default void finish(CaptureStats stats) throws SQLException {}
}
