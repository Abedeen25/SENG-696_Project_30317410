package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import ca.ucalgary.seng696.snowplow.validation.IndependentPlanValidator;
import ca.ucalgary.seng696.snowplow.validation.ValidationReport;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stretch goal: local search keeps every pass, class and salt load, never lengthens a route, and validates. */
class LocalSearchImproverTest {

    private static void check(InputBundle in, WorldSnapshot snap) {
        PlanResult greedy = new GreedyPackageBuilder(in.network()).build(snap, new PlanningDeadline(5));
        List<RoutePackage> better = new LocalSearchImprover(in.network()).improve(greedy.packages(), Set.of(),
                new PlanningDeadline(5));
        assertEquals(greedy.packages().size(), better.size());
        for (int i = 0; i < better.size(); i++) {
            RoutePackage g = greedy.packages().get(i);
            RoutePackage b = better.get(i);
            assertEquals(g.packageId(), b.packageId());
            assertEquals(g.priority(), b.priority());
            assertEquals(g.saltRequiredKg(), b.saltRequiredKg(), 1e-9);
            assertEquals(demands(g), demands(b), "same passes");
            assertTrue(b.distanceM() <= g.distanceM() + 1e-6, "never longer");
        }
        ValidationReport rep = new IndependentPlanValidator(in.network()).validate(snap, better, greedy.deferredDemandIds());
        assertEquals(ValidationReport.Status.PASS, rep.status(), rep.violations().toString());
    }

    private static Set<String> demands(RoutePackage p) {
        return p.steps().stream().map(RouteStep::demandId).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    @Test
    void improvesTheSampleGridWithoutChangingWork() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        WorldSnapshot snap = PlanningFixtures.sampleSnapshot(in);
        check(in, snap);
        double greedy = new GreedyPackageBuilder(in.network()).build(snap, new PlanningDeadline(5)).packages().stream()
                .mapToDouble(RoutePackage::distanceM).sum();
        double improved = new LocalSearchImprover(in.network()).improve(
                new GreedyPackageBuilder(in.network()).build(snap, new PlanningDeadline(5)).packages(), Set.of(),
                new PlanningDeadline(5)).stream().mapToDouble(RoutePackage::distanceM).sum();
        assertTrue(improved < greedy, "local search shortens the greedy plan (" + greedy + " → " + improved + ")");
    }

    @Test
    void validOnTheRepresentativeDistrict() throws Exception {
        InputBundle in = InputLoader.load(Path.of("data/calgary/beltline-district.json"),
                Path.of("data/sample/fleet-3.json"), Path.of("data/calgary/storm-6h.json"));
        ca.ucalgary.seng696.snowplow.environment.World w = new ca.ucalgary.seng696.snowplow.environment.World(in);
        w.openEvent("event-01", 0);
        check(in, w.freezeSnapshot(1, 0));
    }
}
