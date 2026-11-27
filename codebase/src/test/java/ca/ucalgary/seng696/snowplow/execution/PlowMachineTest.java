package ca.ucalgary.seng696.snowplow.execution;

import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Plow's physical behaviour: T6 (capacity, refill only at the depot) and T8 (block, breakdown). */
class PlowMachineTest {

    // depot 1 → 2 (service 900 m) → 3 (service 300 m) → 1 (deadhead 600 m); 2 → 1 return connector 2700 m
    private final StreetNetwork net = PlanningFixtures.network(List.of(
            PlanningFixtures.edge(10, 1, 2, 1, 1, 900),
            PlanningFixtures.edge(11, 2, 3, 1, 1, 300),
            PlanningFixtures.edge(12, 3, 1, 3, 0, 600),
            PlanningFixtures.edge(13, 2, 1, 3, 0, 2700)), 1, 2, 3);

    /** Salt 10 kg per pass (fixture): the package needs 20 kg. Service 10 m/s, travel 30 m/s. */
    private RoutePackage pkg() {
        return new RoutePackage("pkg-01", "plan-01", 1, 20, 1800, List.of(
                new RouteStep("pkg-01", 0, 10, "demand-1", StepMode.SERVICE),
                new RouteStep("pkg-01", 1, 11, "demand-2", StepMode.SERVICE),
                new RouteStep("pkg-01", 2, 12, null, StepMode.DEADHEAD)));
    }

    private static final class Recorder implements PlowMachine.Listener {
        final List<String> serviced = new ArrayList<>();
        final List<Long> entered = new ArrayList<>();
        final Set<Long> blocked = new HashSet<>();
        String finished;
        String stopped;
        String failed;
        int returned;
        RouteExecution failedRun;

        @Override
        public String entryGuard(PlowMachine.Award a, RouteStep step) {
            return blocked.contains(step.edgeId()) ? "edge " + step.edgeId() + " is blocked" : null;
        }

        @Override
        public void entered(long edgeId, int tick) {
            entered.add(edgeId);
        }

        @Override
        public void serviced(PlowMachine.Award a, RouteStep step, int tick) {
            serviced.add(step.demandId());
        }

        @Override
        public void finished(PlowMachine.Award a, RouteExecution run, int tick) {
            finished = a.assignmentId() + "@" + tick;
        }

        @Override
        public void stopped(PlowMachine.Award a, RouteExecution run, String reason, int tick) {
            stopped = reason;
        }

        @Override
        public void failed(PlowMachine.Award a, RouteExecution run, int tick, String code) {
            failed = code;
            failedRun = run;
        }

        @Override
        public void returned(int tick) {
            returned++;
        }

        @Override
        public List<Long> returnPath(long node) {
            return node == 2 ? List.of(13L) : node == 3 ? List.of(12L) : List.of();
        }

        @Override
        public boolean blocked(long edgeId) {
            return blocked.contains(edgeId);
        }
    }

    private PlowMachine machine(double capacity, int refillSeconds, Recorder r) {
        return new PlowMachine(7, net, capacity, refillSeconds, 30, 10, r);
    }

    private static void run(PlowMachine m, int fromTick, int ticks) {
        for (int t = fromTick; t < fromTick + ticks; t++) {
            m.tick(t, 60);
            m.step();
        }
    }

    @Test
    void packageAtFullCapacityRunsWithoutNegativeSalt() {
        Recorder r = new Recorder();
        PlowMachine m = machine(20, 600, r);
        assertNull(m.start(new PlowMachine.Award("asg-1", 1, pkg())), "a package of exactly Q is accepted");
        run(m, 0, 5);
        assertEquals(List.of("demand-1", "demand-2"), r.serviced);
        assertEquals(0.0, m.saltKg(), 1e-9, "used to zero, never below");
        assertEquals("asg-1@2", r.finished, "90 s + 30 s + 20 s: done in tick 2");
        assertEquals(PlowStatus.IDLE, m.status());
        assertTrue(m.atDepot());
        assertNotNull(m.start(new PlowMachine.Award("asg-2", 1,
                new RoutePackage("big", "p", 1, 21, 0, pkg().steps()))), "more than Q is refused");
    }

    @Test
    void nextPackageRefillsAtTheDepotForItsFullDuration() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 120, r);
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        run(m, 0, 3);                                  // 30 → 10 kg left
        assertEquals(10.0, m.saltKg(), 1e-9);
        assertNull(m.start(new PlowMachine.Award("asg-2", 1, pkg())));
        m.tick(3, 60);
        m.step();
        assertEquals(PlowStatus.REFILLING, m.status(), "20 kg needed, 10 kg left: refill first");
        assertTrue(m.atDepot(), "refilling happens at the depot");
        m.tick(4, 60);
        m.step();                                      // 120 s of refill consumed over ticks 3-4
        assertEquals(30.0, m.saltKg(), 1e-9);
        assertEquals(PlowStatus.DRIVING, m.status());
        assertEquals(List.of("demand-1", "demand-2"), r.serviced, "no service while refilling");
    }

    @Test
    void refillIsNeverStartedAwayFromTheDepot() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 120, r);
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        r.blocked.add(11L);                            // stops at node 2 after the first pass
        run(m, 0, 2);
        assertNotNull(m.start(new PlowMachine.Award("asg-2", 1, pkg())), "not at the depot: no new package");
    }

    @Test
    void blockedNextEdgeIsNeverEnteredAndThePlowReturns() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 120, r);
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        r.blocked.add(11L);
        run(m, 0, 2);
        assertEquals("edge 11 is blocked", r.stopped);
        assertFalse(r.entered.contains(11L), "no entry into the blocked edge");
        assertEquals(List.of("demand-1"), r.serviced, "the completed pass keeps its receipt");
        assertEquals(PlowStatus.RETURNING, m.status());
        run(m, 2, 2);
        assertEquals(1, r.returned, "validated recovery path back to the depot");
        assertTrue(m.atDepot());
        assertEquals(PlowStatus.IDLE, m.status());
    }

    @Test
    void breakdownHalfwayThroughAnEdgeEarnsNoCredit() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 120, r);
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        m.tick(0, 60);
        m.step();                                      // 60 s into the 90 s first pass
        m.breakdown(1);
        assertEquals("BREAKDOWN", r.failed);
        assertEquals(10L, r.failedRun.edgeId(), "frozen on the edge");
        assertEquals(List.of("demand-1", "demand-2"), r.failedRun.unfinishedDemandIds());
        run(m, 1, 5);
        assertTrue(r.serviced.isEmpty(), "partly driven edge: no completed-pass credit");
        assertEquals(PlowStatus.FAILED, m.status());
        assertFalse(m.tick(9, 60), "a failed plow does not move");
    }

    @Test
    void leavingTheFleetHandsBackTheHeldPackage() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 120, r);
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        run(m, 0, 1);
        m.leave(1);
        assertEquals("LEFT_FLEET", r.failed);
        assertEquals(PlowStatus.LEFT, m.status());
        assertNotNull(m.start(new PlowMachine.Award("asg-2", 1, pkg())));
    }

    @Test
    void operatorRepairTowsAFailedPlowToTheDepotReadyToWork() {
        Recorder r = new Recorder();
        PlowMachine m = machine(30, 600, r);
        assertFalse(m.repair(0), "a healthy Plow is not repaired");
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        run(m, 0, 1);                                  // 600 m into edge 10
        m.breakdown(1);
        assertEquals(PlowStatus.FAILED, m.status());
        assertEquals("BREAKDOWN", r.failed);
        double service = m.serviceM();
        assertTrue(m.repair(3));
        assertEquals(PlowStatus.IDLE, m.status());
        assertTrue(m.atDepot(), "towed to the depot");
        assertEquals(30.0, m.saltKg(), 1e-9, "refilled");
        assertEquals(service, m.serviceM(), 1e-9, "odometer keeps the distance driven; the tow is not on it");
        assertNull(m.start(new PlowMachine.Award("asg-2", 2, pkg())), "accepts work again");
        run(m, 4, 3);
        assertEquals(List.of("demand-1", "demand-2"), r.serviced);
    }

    @Test
    void speedFactorAppliesToNewRunsAndMidEdge() {
        Recorder fast = new Recorder();
        PlowMachine m = machine(30, 600, fast);
        m.setSpeedFactor(2.0);                         // 45 s + 15 s + 10 s = 70 s
        m.start(new PlowMachine.Award("asg-1", 1, pkg()));
        run(m, 0, 3);
        assertEquals("asg-1@1", fast.finished, "twice as fast: done in tick 1 instead of tick 2");

        Recorder slow = new Recorder();
        PlowMachine s = machine(30, 600, slow);
        s.start(new PlowMachine.Award("asg-1", 1, pkg()));
        run(s, 0, 1);
        assertEquals(600, s.offsetM(), 1e-6);
        s.setSpeedFactor(0.5);                         // the remaining 300 m at 5 m/s: 60 s
        assertEquals(600, s.offsetM(), 1e-6, "the part already driven is kept");
        run(s, 1, 1);
        assertEquals(List.of("demand-1"), slow.serviced, "edge 10 completed exactly at the end of tick 1");
    }
}
