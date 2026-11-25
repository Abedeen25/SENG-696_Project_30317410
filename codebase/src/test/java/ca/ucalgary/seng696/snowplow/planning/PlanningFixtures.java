package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.Depot;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Shared test inputs for planning and validation. */
public final class PlanningFixtures {

    private PlanningFixtures() {
    }

    public static InputBundle sample() throws Exception {
        return InputLoader.load(Path.of("data/sample/district-grid.json"), Path.of("data/sample/fleet-3.json"),
                Path.of("data/sample/storm-6h.json"));
    }

    /** Sample network with the initial event demand, frozen as revision 1. */
    public static WorldSnapshot sampleSnapshot(InputBundle in) {
        World world = new World(in);
        world.ledger().createInitialDemand("event-01", in.network());
        return world.freezeSnapshot(1, 20);
    }

    public static WorldSnapshot withBlocked(WorldSnapshot s, Set<Long> blocked) {
        return new WorldSnapshot(s.snapshotId(), s.revision(), s.tick(), s.outstandingDemands(),
                s.reservedDemandIds(), blocked, s.fleetCount(), s.capacityKg());
    }

    public static DirectedEdge edge(long id, long from, long to, int priority, int passes, double length) {
        return new DirectedEdge(id, from, to, null, length, priority, passes, 10.0, List.of());
    }

    public static StreetNetwork network(List<DirectedEdge> edges, long... nodeIds) {
        List<Node> nodes = new ArrayList<>();
        for (long n : nodeIds) {
            nodes.add(new Node(n, -114.0 + n * 0.001, 51.0));
        }
        return new StreetNetwork("test", new Depot(1, nodeIds[0]), nodes, edges);
    }

    /** One demand per required pass, like CoverageLedger.createInitialDemand. */
    public static List<ServiceDemand> demands(StreetNetwork net) {
        List<ServiceDemand> out = new ArrayList<>();
        int n = 1;
        for (DirectedEdge e : net.edges().values()) {
            for (int pass = 1; pass <= e.basePasses(); pass++) {
                out.add(new ServiceDemand("demand-" + n++, "event-01", e.edgeId(), 1, pass, e.basePriority(), null));
            }
        }
        return out;
    }

    public static WorldSnapshot snapshot(StreetNetwork net, double capacityKg) {
        return new WorldSnapshot("snapshot-01", 1, 0, demands(net), Set.of(), Set.of(), 1, capacityKg);
    }
}
