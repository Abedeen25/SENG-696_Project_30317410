package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Route-board award invariants (A2 &sect;4.2) and unique service receipts (T6). */
class RouteBoardTest {

    private static RouteBoard board() {
        RouteBoard b = new RouteBoard();
        b.publishPlan("plan-01", 1, List.of(
                new RoutePackage("pkg-01", "plan-01", 1, 100, 1000, List.of()),
                new RoutePackage("pkg-02", "plan-01", 2, 100, 1000, List.of())));
        return b;
    }

    @Test
    void awardCommitsOneActiveAssignment() {
        RouteBoard b = board();
        Assignment a = b.award("pkg-01", 1, 2, 30);
        assertEquals("asg-001", a.assignmentId());
        assertEquals(RouteBoard.PackageStatus.AWARDED, b.status("pkg-01"));
        assertEquals(a, b.activeForPlow(2).orElseThrow());
        assertTrue(b.busyPlows().contains(2L));
    }

    @Test
    void atMostOneActivePerPlowAndPerPackage() {
        RouteBoard b = board();
        b.award("pkg-01", 1, 2, 30);
        assertThrows(RouteBoard.BoardException.class, () -> b.award("pkg-02", 1, 2, 31)); // plow busy
        assertThrows(RouteBoard.BoardException.class, () -> b.award("pkg-01", 1, 3, 31)); // package taken
        assertThrows(RouteBoard.BoardException.class, () -> b.award("pkg-02", 0, 3, 31)); // stale revision
        assertEquals(1, b.assignments().size());
    }

    @Test
    void finishingEndsTheAssignmentOnceAndFreesThePlow() {
        RouteBoard b = board();
        Assignment a = b.award("pkg-01", 1, 2, 30);
        b.finish(a.assignmentId(), true, 50);
        assertEquals(RouteBoard.PackageStatus.COMPLETED, b.status("pkg-01"));
        assertEquals(Assignment.Status.COMPLETED, b.assignment(a.assignmentId()).status());
        // A duplicate (here contradictory) result has no further effect.
        b.finish(a.assignmentId(), false, 51);
        assertEquals(RouteBoard.PackageStatus.COMPLETED, b.status("pkg-01"));
        assertEquals(50, b.assignment(a.assignmentId()).endedTick());
        assertNotNull(b.award("pkg-02", 1, 2, 52));
    }

    @Test
    void eachDemandIsCreditedOnce() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        World w = new World(in);
        w.ledger().createInitialDemand("event-01", in.network());
        w.addSnow(3.0);
        String demand = w.ledger().all().get(0).demandId();
        long edge = w.ledger().all().get(0).edgeId();
        ServiceReceipt r = w.commitService("asg-001", "pkg-01", 1, demand, 40);
        assertNotNull(r);
        assertEquals(0.0, w.depthCm(edge), 1e-9);            // the pass cleared the edge
        assertNull(w.commitService("asg-002", "pkg-02", 4, demand, 41)); // duplicate completion
        assertEquals(1, w.ledger().completedCount());
        assertEquals(r, w.ledger().receipt(demand));
        assertNull(w.commitService("asg-001", "pkg-01", 2, "demand-unknown", 41));
    }
}
