package ca.ucalgary.seng696.snowplow.domain;

/**
 * Physical state of one Plow (A2 &sect;10.4 PlowState). Exactly one position representation:
 * at a node ({@code currentEdgeId == null}) or on a directed edge at {@code offsetM}.
 * Only the owning Plow agent publishes it; others read snapshots.
 */
public record PlowState(long plowId, PlowStatus status, Long currentNodeId, Long currentEdgeId,
                        double offsetM, double saltKg) {

    public static PlowState atNode(long plowId, PlowStatus status, long nodeId, double saltKg) {
        return new PlowState(plowId, status, nodeId, null, 0.0, saltKg);
    }
}
