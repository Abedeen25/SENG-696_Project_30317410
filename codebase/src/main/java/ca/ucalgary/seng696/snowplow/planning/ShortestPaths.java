package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.List;
import java.util.Set;

/**
 * Directed Dijkstra over the street network that excludes blocked edges (A2 &sect;5.2).
 *
 * <p>TODO(A2 &sect;5.2): implement; ties broken by edge id.</p>
 */
public final class ShortestPaths {

    private final StreetNetwork network;
    private final Set<Long> blockedEdges;

    public ShortestPaths(StreetNetwork network, Set<Long> blockedEdges) {
        this.network = network;
        this.blockedEdges = blockedEdges;
    }

    /** Ordered edge ids from {@code fromNode} to {@code toNode}, or null if unreachable. */
    public List<Long> path(long fromNode, long toNode) {
        throw new UnsupportedOperationException("ShortestPaths not implemented yet (A2 5.2)");
    }
}
