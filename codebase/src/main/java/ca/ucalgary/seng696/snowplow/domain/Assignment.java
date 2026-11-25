package ca.ucalgary.seng696.snowplow.domain;

/** Historical Plow/Package relation; at most one ACTIVE per Plow and per package. */
public record Assignment(String assignmentId, String packageId, long plowId, int awardedTick,
                         Integer endedTick, Status status) {

    public enum Status { ACTIVE, COMPLETED, FAILED, REVOKED }
}
