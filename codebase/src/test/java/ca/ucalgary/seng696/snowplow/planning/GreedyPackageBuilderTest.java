package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.validation.IndependentPlanValidator;
import ca.ucalgary.seng696.snowplow.validation.ValidationReport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.edge;
import static ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.network;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** UC-R1 and acceptance check T4 (A2 Table 10). */
class GreedyPackageBuilderTest {

    private static PlanResult build(StreetNetwork net, WorldSnapshot s) {
        return new GreedyPackageBuilder(net).build(s, new PlanningDeadline(5));
    }

    private static ValidationReport validate(StreetNetwork net, WorldSnapshot s, PlanResult r) {
        return new IndependentPlanValidator(net).validate(s, r.packages(), r.deferredDemandIds());
    }

    @Test
    void sampleDistrictPlanCoversEveryDemandAndValidates() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        WorldSnapshot s = PlanningFixtures.sampleSnapshot(in);
        PlanResult r = build(in.network(), s);

        assertFalse(r.failed(), r.failureReason());
        assertEquals(ValidationReport.Status.PASS, validate(in.network(), s, r).status());
        long serviced = r.packages().stream().flatMap(p -> p.steps().stream())
                .map(RouteStep::demandId).filter(Objects::nonNull).count();
        assertEquals(72, serviced);
        for (RoutePackage p : r.packages()) {
            assertTrue(p.saltRequiredKg() <= in.fleet().capacityKg());
        }
        // Classes are built in priority order: all class-1 packages come first.
        List<Integer> classes = r.packages().stream().map(RoutePackage::priority).toList();
        assertEquals(classes.stream().sorted().toList(), classes);
        assertEquals(Set.of(1, 2), Set.copyOf(classes));
    }

    @Test
    void sameSnapshotGivesSamePlan() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        WorldSnapshot s = PlanningFixtures.sampleSnapshot(in);
        assertEquals(build(in.network(), s).packages(), build(in.network(), s).packages());
    }

    @Test
    void blockedDemandIsDeferredAndNeverTraversed() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        WorldSnapshot s = PlanningFixtures.withBlocked(PlanningFixtures.sampleSnapshot(in), Set.of(15L));
        PlanResult r = build(in.network(), s);

        assertFalse(r.failed(), r.failureReason());
        List<String> onEdge15 = s.outstandingDemands().stream().filter(d -> d.edgeId() == 15)
                .map(ServiceDemand::demandId).toList();
        assertEquals(Set.copyOf(onEdge15), Set.copyOf(r.deferredDemandIds()));
        assertTrue(r.packages().stream().flatMap(p -> p.steps().stream()).noneMatch(st -> st.edgeId() == 15));
        assertEquals(ValidationReport.Status.PASS, validate(in.network(), s, r).status());
    }

    @Test
    void t4DirectedCycleWithTwoPassEdgeCoversBothPasses() {
        // depot 1 -> 2 (two passes) -> 3 -> 1
        StreetNetwork net = network(List.of(edge(1, 1, 2, 1, 2, 100), edge(2, 2, 3, 3, 0, 100),
                edge(3, 3, 1, 3, 0, 100)), 1, 2, 3);
        WorldSnapshot s = PlanningFixtures.snapshot(net, 400);
        PlanResult r = build(net, s);

        assertFalse(r.failed(), r.failureReason());
        assertEquals(1, r.packages().size());
        List<RouteStep> steps = r.packages().get(0).steps();
        assertEquals(List.of(1L, 2L, 3L, 1L, 2L, 3L), steps.stream().map(RouteStep::edgeId).toList());
        assertEquals(2, steps.stream().filter(st -> st.mode() == StepMode.SERVICE).count());
        assertEquals(ValidationReport.Status.PASS, validate(net, s, r).status());
    }

    @Test
    void t4RemovedReturnConnectorGivesExplicitFailure() {
        StreetNetwork net = network(List.of(edge(1, 1, 2, 1, 2, 100), edge(2, 2, 3, 3, 0, 100)), 1, 2, 3);
        PlanResult r = build(net, PlanningFixtures.snapshot(net, 400));

        assertTrue(r.failed());
        assertTrue(r.packages().isEmpty(), "no partial plan");
        assertEquals(List.of("demand-1", "demand-2"), r.failedDemandIds());
    }

    @Test
    void t4TimeoutGivesExplicitFailure() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        PlanResult r = new GreedyPackageBuilder(in.network())
                .build(PlanningFixtures.sampleSnapshot(in), new PlanningDeadline(0));
        assertTrue(r.failed());
        assertTrue(r.failureReason().contains("budget"));
        assertTrue(r.packages().isEmpty());
    }

    @Test
    void packagesSplitAtCapacity() {
        // Five 10 kg passes with a 25 kg load: at most two passes per package -> three packages.
        StreetNetwork net = network(List.of(edge(1, 1, 2, 1, 5, 100), edge(2, 2, 1, 3, 0, 100)), 1, 2);
        WorldSnapshot s = PlanningFixtures.snapshot(net, 25);
        PlanResult r = build(net, s);

        assertFalse(r.failed(), r.failureReason());
        assertEquals(3, r.packages().size());
        assertEquals(ValidationReport.Status.PASS, validate(net, s, r).status());
    }

    @Test
    void emptySnapshotGivesEmptyValidPlan() {
        StreetNetwork net = network(List.of(edge(1, 1, 2, 3, 0, 100), edge(2, 2, 1, 3, 0, 100)), 1, 2);
        WorldSnapshot s = PlanningFixtures.snapshot(net, 25);
        PlanResult r = build(net, s);
        assertNotNull(r.packages());
        assertTrue(r.packages().isEmpty());
        assertEquals(ValidationReport.Status.PASS, validate(net, s, r).status());
    }
}
