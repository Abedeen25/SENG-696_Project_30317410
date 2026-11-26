package ca.ucalgary.seng696.snowplow.execution;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tick-budget execution of one package (A2 &sect;3.4, UC-P2). */
class RouteExecutionTest {

    // Depot 1 → 2 (service, 900 m) → 3 (deadhead, 300 m) → 1 (deadhead, 600 m)
    private final StreetNetwork net = PlanningFixtures.network(List.of(
            PlanningFixtures.edge(10, 1, 2, 1, 1, 900),
            PlanningFixtures.edge(11, 2, 3, 3, 0, 300),
            PlanningFixtures.edge(12, 3, 1, 3, 0, 600)), 1, 2, 3);

    private final RoutePackage pkg = new RoutePackage("pkg-01", "plan-01", 1, 10, 1800, List.of(
            new RouteStep("pkg-01", 1, 10, "demand-1", StepMode.SERVICE),
            new RouteStep("pkg-01", 2, 11, null, StepMode.DEADHEAD),
            new RouteStep("pkg-01", 3, 12, null, StepMode.DEADHEAD)));

    /** Service at 10 m/s, travel at 30 m/s: steps take 90 s, 10 s and 20 s. */
    private RouteExecution run() {
        return new RouteExecution(pkg, net, 30, 10);
    }

    private static final class Recorder implements RouteExecution.Hooks {
        final List<String> serviced = new ArrayList<>();
        final List<Integer> ticks = new ArrayList<>();
        Long blockedEdge;

        @Override
        public String entryGuard(RouteStep step) {
            return blockedEdge != null && blockedEdge == step.edgeId() ? "edge " + step.edgeId() + " is blocked" : null;
        }

        @Override
        public void serviced(RouteStep step, int tick) {
            serviced.add(step.demandId());
            ticks.add(tick);
        }
    }

    @Test
    void residualEdgeTimeCarriesIntoTheNextTick() {
        RouteExecution r = run();
        Recorder h = new Recorder();
        assertEquals(0.0, r.advance(60, 1, h), 1e-9);
        assertEquals(10L, r.edgeId());
        assertEquals(600.0, r.offsetM(), 1e-6);  // 60 s of a 90 s step
        assertEquals(List.of(), h.serviced);      // a partly driven edge is not credited
        // The second tick finishes the 90 s step after 30 s and goes on with the rest.
        assertEquals(0.0, r.advance(60, 2, h), 1e-9);
        assertEquals(List.of("demand-1"), h.serviced);
        assertEquals(List.of(2), h.ticks);
        assertEquals(RouteExecution.Outcome.FINISHED, r.outcome());
        assertEquals(1L, r.nodeId());             // back at the depot
        assertEquals(1800.0, r.distanceDoneM(), 1e-6);
    }

    @Test
    void unusedBudgetIsReturnedWhenThePackageFinishes() {
        RouteExecution r = run();
        assertEquals(180 - 120, r.advance(180, 1, new Recorder()), 1e-9);
        assertEquals(RouteExecution.Outcome.FINISHED, r.outcome());
    }

    @Test
    void entryGuardStopsThePlowAtTheNodeBeforeABlockedEdge() {
        RouteExecution r = run();
        Recorder h = new Recorder();
        h.blockedEdge = 11L;
        r.advance(120, 1, h);
        assertEquals(RouteExecution.Outcome.STOPPED, r.outcome());
        assertEquals(2L, r.nodeId());
        assertNull(r.edgeId());
        assertEquals(List.of("demand-1"), h.serviced);
        assertEquals(List.of(), r.unfinishedDemandIds());
    }

    @Test
    void unfinishedDemandExcludesCompletedPasses() {
        RouteExecution r = run();
        assertEquals(List.of("demand-1"), r.unfinishedDemandIds());
        r.advance(30, 1, new Recorder());
        assertEquals(List.of("demand-1"), r.unfinishedDemandIds()); // mid-edge: still unfinished
    }

    @Test
    void edgeLengthsUseTheirOwnSpeeds() {
        DirectedEdge service = net.edge(10);
        assertEquals(900.0, service.lengthM());
        RouteExecution r = run();
        r.advance(90, 1, new Recorder());          // exactly the service step
        assertEquals(1, r.servicedCount());
        assertEquals(1, r.stepIndex());
        assertEquals(2L, r.nodeId());
    }
}
