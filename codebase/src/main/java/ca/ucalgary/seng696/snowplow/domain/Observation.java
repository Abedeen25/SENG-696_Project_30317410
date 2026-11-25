package ca.ucalgary.seng696.snowplow.domain;

/** Immutable typed evidence about one edge from one reporter. */
public record Observation(String observationId, String reporterId, long edgeId, int observedTick,
                          HazardCategory category, Severity severity, double ruleConfidence, String note) {
}
