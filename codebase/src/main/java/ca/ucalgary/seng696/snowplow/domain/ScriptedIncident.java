package ca.ucalgary.seng696.snowplow.domain;

/**
 * A hazard occurrence placed on one directed edge by the storm script.
 * OFFICIAL_FEED occurrences are published by Weather; PLOW_SENSOR ones are sensed by a Plow
 * traversing the edge.
 */
public record ScriptedIncident(String occurrenceId, long edgeId, HazardCategory category,
                               Severity severity, DetectionSource detection, String note) {
}
