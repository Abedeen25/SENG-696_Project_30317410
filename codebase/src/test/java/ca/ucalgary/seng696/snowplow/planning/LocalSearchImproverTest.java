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

    /** Moves between packages: same passes overall, classes kept, one load each, never longer, valid. */
    private static double[] interPackage(InputBundle in, WorldSnapshot snap) {
        PlanResult greedy = new GreedyPackageBuilder(in.network()).build(snap, new PlanningDeadline(5));
        List<RoutePackage> intra = new LocalSearchImprover(in.network()).improve(greedy.packages(), Set.of(),
                new PlanningDeadline(5));
        List<RoutePackage> inter = new LocalSearchImprover(in.network()).improve(greedy.packages(), Set.of(),
                new PlanningDeadline(5), in.fleet().capacityKg());
        assertEquals(greedy.packages().size(), inter.size(), "no package appears or disappears");
        java.util.Map<String, Integer> classOf = new java.util.HashMap<>();
        greedy.packages().forEach(p -> demands(p).forEach(d -> classOf.put(d, p.priority())));
        Set<String> all = new java.util.HashSet<>();
        for (RoutePackage p : inter) {
            assertTrue(p.saltRequiredKg() <= in.fleet().capacityKg() + 1e-9, p.packageId() + " fits one load");
            assertTrue(demands(p).size() >= 1, p.packageId() + " keeps at least one pass");
            for (String d : demands(p)) {
                assertEquals(classOf.get(d), p.priority(), d + " stays in its class");
                assertTrue(all.add(d), d + " is in one package only");
            }
        }
        assertEquals(classOf.keySet(), all, "every pass is still planned");
        ValidationReport rep = new IndependentPlanValidator(in.network()).validate(snap, inter, greedy.deferredDemandIds());
        assertEquals(ValidationReport.Status.PASS, rep.status(), rep.violations().toString());
        double intraM = intra.stream().mapToDouble(RoutePackage::distanceM).sum();
        double interM = inter.stream().mapToDouble(RoutePackage::distanceM).sum();
        assertTrue(interM <= intraM + 1e-6, "moves between packages never lengthen the plan");
        return new double[]{intraM, interM};
    }

    @Test
    void movesBetweenPackagesShortenThePlanAndStayValid() throws Exception {
        InputBundle grid = PlanningFixtures.sample();
        double[] g = interPackage(grid, PlanningFixtures.sampleSnapshot(grid));
        InputBundle belt = InputLoader.load(Path.of("data/calgary/beltline-district.json"),
                Path.of("data/sample/fleet-3.json"), Path.of("data/calgary/storm-6h.json"));
        ca.ucalgary.seng696.snowplow.environment.World w = new ca.ucalgary.seng696.snowplow.environment.World(belt);
        w.openEvent("event-01", 0);
        double[] b = interPackage(belt, w.freezeSnapshot(1, 0));
        System.out.printf("inter-package local search: grid %.0f → %.0f m, Beltline %.0f → %.0f m%n", g[0], g[1], b[0], b[1]);
        assertTrue(g[1] < g[0] - 1 || b[1] < b[0] - 1, "moving passes between packages shortens at least one plan");
    }
}
