package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Plan revisions, superseding, revocation and history on the route board (A2 §4.2). */
class RouteBoardRevisionTest {

    private static RoutePackage pkg(String id, String plan, String demand) {
        return new RoutePackage(id, plan, 1, 10, 100, List.of(new RouteStep(id, 0, 1, demand, StepMode.SERVICE)));
    }

    @Test
    void newRevisionSupersedesOpenPackagesButKeepsAwardedOnes() {
        RouteBoard b = new RouteBoard();
        b.publishPlan("plan-01", 1, List.of(pkg("p1", "plan-01", "d1"), pkg("p2", "plan-01", "d2")), 5, true, "initial");
        Assignment a = b.award("p1", 1, 1, 5);
        b.publishPlan("plan-02", 2, List.of(pkg("p3", "plan-02", "d2")), 9, true, "repair");
        assertEquals(RouteBoard.PackageStatus.AWARDED, b.status("p1"), "running package keeps going");
        assertEquals(RouteBoard.PackageStatus.SUPERSEDED, b.status("p2"));
        assertEquals(RouteBoard.PackageStatus.OPEN, b.status("p3"));
        assertThrows(RouteBoard.BoardException.class, () -> b.award("p2", 1, 2, 9), "superseded: not awardable");
        assertThrows(RouteBoard.BoardException.class, () -> b.award("p3", 1, 2, 9), "wrong revision");
        b.award("p3", 2, 2, 9);
        assertEquals(List.of("d1", "d2"), List.copyOf(b.demandIdsOf(RouteBoard.PackageStatus.AWARDED)));
        b.revoke(a.assignmentId(), 10);
        assertEquals(RouteBoard.PackageStatus.REVOKED, b.status("p1"));
        assertEquals(Assignment.Status.REVOKED, b.assignment(a.assignmentId()).status());
        b.finish(a.assignmentId(), false, 11);
        assertEquals(RouteBoard.PackageStatus.REVOKED, b.status("p1"), "a late result does not undo a revocation");
        assertEquals(2, b.revisions().size());
        assertEquals(3, b.allPackages().size(), "history is kept");
    }

    @Test
    void fixedPolicyKeepsEarlierOpenPackages() {
        RouteBoard b = new RouteBoard();
        b.publishPlan("plan-01", 1, List.of(pkg("p1", "plan-01", "d1")), 0, false, "initial");
        b.publishPlan("plan-02", 2, List.of(pkg("p2", "plan-02", "d2")), 5, false, "new snow");
        assertEquals(2, b.openPackages().size());
        b.award("p1", 1, 1, 6);
    }
}
