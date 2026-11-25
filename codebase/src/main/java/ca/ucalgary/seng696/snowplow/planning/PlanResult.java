package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;

import java.util.List;

/**
 * Outcome of package construction.
 *
 * @param failureReason null on success; otherwise why no complete plan exists (A2 UC-R1 failure flows)
 */
public record PlanResult(List<RoutePackage> packages, List<String> deferredDemandIds, String failureReason) {

    public boolean failed() {
        return failureReason != null;
    }
}
