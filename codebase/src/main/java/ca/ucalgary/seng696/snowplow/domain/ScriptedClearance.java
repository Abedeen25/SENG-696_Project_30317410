package ca.ucalgary.seng696.snowplow.domain;

/** Scripted clear condition for an earlier occurrence (e.g. a stalled vehicle is towed). */
public record ScriptedClearance(String occurrenceId, long edgeId) {
}
