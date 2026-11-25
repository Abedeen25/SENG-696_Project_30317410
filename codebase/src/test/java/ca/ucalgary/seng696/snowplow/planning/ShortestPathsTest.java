package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.edge;
import static ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.network;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShortestPathsTest {

    // 1 -> 2 -> 4 and 1 -> 3 -> 4, both 200 m; a direct 1 -> 4 of 500 m; 4 -> 1 back.
    private final StreetNetwork net = network(List.of(
            edge(10, 1, 2, 1, 0, 100), edge(11, 2, 4, 1, 0, 100),
            edge(5, 1, 3, 1, 0, 100), edge(6, 3, 4, 1, 0, 100),
            edge(20, 1, 4, 1, 0, 500), edge(30, 4, 1, 1, 0, 100)), 1, 2, 3, 4);

    @Test
    void equalLengthTieBrokenBySmallerEdgeId() {
        ShortestPaths.Route r = new ShortestPaths(net, Set.of()).route(1, 4);
        assertEquals(List.of(5L, 6L), r.edgeIds());
        assertEquals(200.0, r.lengthM());
    }

    @Test
    void blockedEdgesAreAvoided() {
        ShortestPaths.Route r = new ShortestPaths(net, Set.of(6L)).route(1, 4);
        assertEquals(List.of(10L, 11L), r.edgeIds());
        r = new ShortestPaths(net, Set.of(6L, 11L)).route(1, 4);
        assertEquals(List.of(20L), r.edgeIds());
    }

    @Test
    void edgesAreOnlyUsedInTheirOwnDirection() {
        // 2 -> 1 needs 2 -> 4 -> 1; reversing edge 10 is not allowed.
        assertEquals(List.of(11L, 30L), new ShortestPaths(net, Set.of()).route(2, 1).edgeIds());
    }

    @Test
    void reverseTreeGivesRoutesToTarget() {
        ShortestPaths.Tree toDepot = new ShortestPaths(net, Set.of()).to(1);
        assertEquals(List.of(11L, 30L), toDepot.routeFrom(2).edgeIds());
        assertEquals(200.0, toDepot.distance(2));
    }

    @Test
    void unreachableGivesNull() {
        ShortestPaths sp = new ShortestPaths(net, Set.of(30L));
        assertNull(sp.route(4, 1));
        assertFalse(sp.to(1).reaches(4));
    }
}
