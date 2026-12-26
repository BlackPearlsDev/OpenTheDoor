package openthedoor.capture;

/** Bounded, structured summary. Body storage is a separate, explicit decision. */
public record Observation(String kind,String metadata,String format,String confidence,String reason,String alternatives) {}
