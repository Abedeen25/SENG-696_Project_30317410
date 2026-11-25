package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.List;

/**
 * Greedy depot-to-depot package construction (A2 &sect;5.1-5.2): per priority class, repeatedly
 * take the nearest reachable unassigned demand, insert a deadhead path, add the service step,
 * stop before capacity Q is exceeded, append a depot return.
 *
 * <p>TODO(A2 &sect;5.2): implement. Until then it reports an explicit failure so the Orchestrator
 * never auctions a partial plan.</p>
 */
public final class GreedyPackageBuilder {

    private final StreetNetwork network;

    public GreedyPackageBuilder(StreetNetwork network) {
        this.network = network;
    }

    public PlanResult build(WorldSnapshot snapshot, PlanningDeadline deadline) {
        if (snapshot.outstandingDemands().isEmpty()) {
            return new PlanResult(List.of(), List.of(), null); // empty valid plan
        }
        return new PlanResult(List.of(), List.of(),
                "route construction not implemented yet (" + snapshot.outstandingDemands().size()
                        + " demands outstanding)");
    }
}
