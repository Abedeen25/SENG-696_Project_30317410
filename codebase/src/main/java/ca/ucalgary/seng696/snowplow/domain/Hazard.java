package ca.ucalgary.seng696.snowplow.domain;

/** Edge-specific hazard candidate. Status is a projection owned by the Orchestrator. */
public record Hazard(String hazardId, String eventId, long edgeId, String previousCandidateId,
                     HazardCategory category, HazardStatus status, int windowStart, int revision,
                     double confidence) {
}
