package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;

import java.util.List;
import java.util.Set;

/**
 * Immutable planning snapshot referenced by ComputePlan.snapshotId (A2 &sect;11.4).
 * Holds the residual demand, reservations and overrides of one revision.
 */
public record WorldSnapshot(String snapshotId, int revision, int tick, List<ServiceDemand> outstandingDemands,
                            Set<String> reservedDemandIds, Set<Long> blockedEdgeIds, int fleetCount,
                            double capacityKg) {
}
