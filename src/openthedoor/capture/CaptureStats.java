package openthedoor.capture;

/**
 * Atomic view of one session. Only data events are counted, never connect/disconnect
 * notifications. Rates are events per second. Pending includes the transaction in flight.
 */
public record CaptureStats(long received, long recorded, long pending, long incomplete, long rejected,
                           long bytes, long recordedBytes, long pendingBytes, long activeConnections,
                           long connections, long pauses, double incomingRate, double writeRate,
                           boolean saturated, String error) {
    public boolean storageFailure(){
        return error!=null && java.util.Set.of("STORAGE","STORAGE_BUSY","QUOTA","SQLITE_FULL","CONNECTION_LIMIT","INTERRUPTED").contains(error);
    }
}
