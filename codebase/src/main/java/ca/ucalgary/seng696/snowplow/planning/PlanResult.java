package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;

import java.util.List;

/**
 * Outcome of package construction.
 *
 * @param planId            plan identifier (one per snapshot revision)
 * @param packages          depot-to-depot packages in award order (class, then construction order)
 * @param deferredDemandIds demand on blocked edges: still outstanding, not planned now
 * @param failureReason     null on success; otherwise why no complete plan exists (A2 UC-R1 failure flows)
 * @param failedDemandIds   demands that caused the failure (unreachable, too heavy), if any
 */
public record PlanResult(String planId, List<RoutePackage> packages, List<String> deferredDemandIds,
                         String failureReason, List<String> failedDemandIds) {

    public static PlanResult failure(String planId, String reason, List<String> demandIds) {
        return new PlanResult(planId, List.of(), List.of(), reason, List.copyOf(demandIds));
    }

    public boolean failed() {
        return failureReason != null;
    }
}
