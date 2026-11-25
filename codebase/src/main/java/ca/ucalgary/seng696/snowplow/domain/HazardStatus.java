package ca.ucalgary.seng696.snowplow.domain;

/** Review status; only the Orchestrator changes it (New -> Verified|Dismissed, Verified -> Resolved). */
public enum HazardStatus {
    NEW, VERIFIED, DISMISSED, RESOLVED
}
