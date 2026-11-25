package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.planning.GreedyPackageBuilder;
import ca.ucalgary.seng696.snowplow.planning.PlanResult;
import ca.ucalgary.seng696.snowplow.planning.PlanningDeadline;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The validator must catch each kind of corrupted plan (A2 §5.2, §12.1). */
class IndependentPlanValidatorTest {

    private InputBundle in;
    private WorldSnapshot snapshot;
    private PlanResult plan;
    private IndependentPlanValidator validator;

    @BeforeEach
    void buildValidPlan() throws Exception {
        in = PlanningFixtures.sample();
        snapshot = PlanningFixtures.sampleSnapshot(in);
        plan = new GreedyPackageBuilder(in.network()).build(snapshot, new PlanningDeadline(5));
        validator = new IndependentPlanValidator(in.network());
        assertEquals(ValidationReport.Status.PASS,
                validator.validate(snapshot, plan.packages(), plan.deferredDemandIds()).status());
    }

    /** Validates the plan with the first package replaced by {@code change(firstPackage)}. */
    private ValidationReport withFirst(UnaryOperator<RoutePackage> change) {
        List<RoutePackage> pkgs = new ArrayList<>(plan.packages());
        pkgs.set(0, change.apply(pkgs.get(0)));
        return validator.validate(snapshot, pkgs, plan.deferredDemandIds());
    }

    private static RoutePackage withSteps(RoutePackage p, List<RouteStep> steps) {
        return new RoutePackage(p.packageId(), p.planId(), p.priority(), p.saltRequiredKg(), p.distanceM(), steps);
    }

    private static List<RouteStep> renumber(List<RouteStep> steps) {
        List<RouteStep> out = new ArrayList<>();
        for (RouteStep s : steps) {
            out.add(new RouteStep(s.packageId(), out.size(), s.edgeId(), s.demandId(), s.mode()));
        }
        return out;
    }

    private static void assertViolation(ValidationReport r, String text) {
        assertEquals(ValidationReport.Status.FAIL, r.status());
        assertTrue(r.violations().stream().anyMatch(v -> v.contains(text)), r.violations().toString());
    }

    private static int firstService(RoutePackage p) {
        for (int i = 0; i < p.steps().size(); i++) {
            if (p.steps().get(i).mode() == StepMode.SERVICE) {
                return i;
            }
        }
        throw new AssertionError("no service step");
    }

    @Test
    void missingDemandIsReported() {
        ValidationReport r = withFirst(p -> {
            List<RouteStep> steps = new ArrayList<>(p.steps());
            RouteStep s = steps.get(firstService(p));
            steps.set(s.sequence(), new RouteStep(s.packageId(), s.sequence(), s.edgeId(), null, StepMode.DEADHEAD));
            return withSteps(p, steps);
        });
        assertViolation(r, "neither serviced nor deferred");
    }

    @Test
    void duplicateDemandIsReported() {
        List<RoutePackage> pkgs = new ArrayList<>(plan.packages());
        pkgs.add(pkgs.get(0));
        assertViolation(validator.validate(snapshot, pkgs, plan.deferredDemandIds()), "serviced more than once");
    }

    @Test
    void discontinuousRouteIsReported() {
        ValidationReport r = withFirst(p -> {
            List<RouteStep> steps = new ArrayList<>(p.steps());
            steps.remove(firstService(p) + 1);
            return withSteps(p, renumber(steps));
        });
        assertViolation(r, "discontinuous");
    }

    @Test
    void brokenSequenceIsReported() {
        ValidationReport r = withFirst(p -> {
            List<RouteStep> steps = new ArrayList<>(p.steps());
            RouteStep s = steps.get(0);
            steps.set(0, new RouteStep(s.packageId(), 7, s.edgeId(), s.demandId(), s.mode()));
            return withSteps(p, steps);
        });
        assertViolation(r, "not contiguous");
    }

    @Test
    void overCapacityIsReported() {
        WorldSnapshot small = new WorldSnapshot(snapshot.snapshotId(), snapshot.revision(), snapshot.tick(),
                snapshot.outstandingDemands(), snapshot.reservedDemandIds(), snapshot.blockedEdgeIds(),
                snapshot.fleetCount(), 50.0);
        assertViolation(validator.validate(small, plan.packages(), plan.deferredDemandIds()), "more than one load");
    }

    @Test
    void wrongClassIsReported() {
        ValidationReport r = withFirst(p -> new RoutePackage(p.packageId(), p.planId(), p.priority() + 1,
                p.saltRequiredKg(), p.distanceM(), p.steps()));
        assertViolation(r, "package");
    }

    @Test
    void blockedEdgeUseIsReported() {
        long used = plan.packages().get(0).steps().get(0).edgeId();
        WorldSnapshot blocked = PlanningFixtures.withBlocked(snapshot, Set.of(used));
        assertViolation(validator.validate(blocked, plan.packages(), plan.deferredDemandIds()), "blocked edge");
    }

    @Test
    void wrongDeclaredSaltIsReported() {
        ValidationReport r = withFirst(p -> new RoutePackage(p.packageId(), p.planId(), p.priority(),
                p.saltRequiredKg() + 1, p.distanceM(), p.steps()));
        assertViolation(r, "declares");
    }

    @Test
    void routeNotEndingAtDepotIsReported() {
        ValidationReport r = withFirst(p -> withSteps(p, p.steps().subList(0, p.steps().size() - 1)));
        assertViolation(r, "not at the depot");
    }
}
