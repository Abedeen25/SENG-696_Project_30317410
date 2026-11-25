package ca.ucalgary.seng696.snowplow.domain;

/** The single depot of a run; unlimited salt supply in this model. */
public record Depot(long depotId, long nodeId) {
}
