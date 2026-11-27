package ca.ucalgary.seng696.snowplow.domain;

/**
 * Physical state of one Plow (A2 &sect;10.4 PlowState). Exactly one position representation:
 * at a node ({@code currentEdgeId == null}) or on a directed edge at {@code offsetM}.
 * Only the owning Plow agent publishes it; others read snapshots.
 *
 * @param assignmentId    assignment being executed, or null
 * @param stepIndex       index of the step being driven (or next to enter) in that package
 * @param currentDemandId demand of the SERVICE step currently being driven, or null; an entered
 *                        edge may still be completed after a revocation (A2 &sect;4.2)
 * @param serviceM        odometer: metres driven while plowing
 * @param deadheadM       odometer: metres driven without plowing (incl. return paths)
 */
public record PlowState(long plowId, PlowStatus status, Long currentNodeId, Long currentEdgeId,
                        double offsetM, double saltKg, String assignmentId, int stepIndex,
                        String currentDemandId, double serviceM, double deadheadM) {

    public static PlowState atNode(long plowId, PlowStatus status, long nodeId, double saltKg) {
        return new PlowState(plowId, status, nodeId, null, 0.0, saltKg, null, 0, null, 0, 0);
    }
}
