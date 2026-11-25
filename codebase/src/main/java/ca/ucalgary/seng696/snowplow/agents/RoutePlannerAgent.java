package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.PlanRequestResponder;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.PlanReady;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.planning.GreedyPackageBuilder;
import ca.ucalgary.seng696.snowplow.planning.PlanResult;
import ca.ucalgary.seng696.snowplow.planning.PlanningDeadline;
import ca.ucalgary.seng696.snowplow.validation.IndependentPlanValidator;
import ca.ucalgary.seng696.snowplow.validation.ValidationReport;
import jade.lang.acl.ACLMessage;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * RoutePlanner (A2 &sect;5, UC-R1). Stateless: reads an immutable snapshot, builds depot-to-depot
 * packages, validates them independently and returns PlanReady or an explicit failure.
 * Cannot award work, alter coverage or decide hazards.
 *
 * <p>Construction and validation run in a worker future bounded by the request's time budget,
 * with cooperative cancellation. The worker only reads the snapshot: it never mutates World
 * or sends ACL.</p>
 */
public class RoutePlannerAgent extends SnowAgent {

    private GreedyPackageBuilder builder;
    private IndependentPlanValidator validator;
    private ExecutorService worker;

    private record Outcome(PlanResult result, ValidationReport report, long computeMillis) {
    }

    public RoutePlannerAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_ROUTE_PLANNING;
    }

    @Override
    protected void onSetup() {
        builder = new GreedyPackageBuilder(ctx.world().network());
        validator = new IndependentPlanValidator(ctx.world().network());
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "planner-worker");
            t.setDaemon(true);
            return t;
        });
        addBehaviour(new PlanRequestResponder(this, this::admit, this::compute));
        state("Idle");
    }

    @Override
    protected void takeDown() {
        if (worker != null) {
            worker.shutdownNow();
        }
        super.takeDown();
    }

    /** Returns null to agree, or a refusal reason. */
    private String admit(ComputePlan cp) {
        if (cp.getTimeLimitSeconds() <= 0) {
            return "time budget must be positive";
        }
        if (ctx.world().snapshot(cp.getSnapshotId()) == null) {
            return "unknown snapshot " + cp.getSnapshotId();
        }
        state("Planning " + cp.getRequestId() + " (revision " + cp.getSnapshotRevision() + ")");
        return null;
    }

    private ACLMessage compute(ACLMessage request, ComputePlan cp) {
        ACLMessage reply = request.createReply();
        try {
            Outcome o = runBounded(ctx.world().snapshot(cp.getSnapshotId()), cp.getTimeLimitSeconds());
            PlanResult result = o.result();
            if (result.failed()) {
                return failure(reply, cp, result.failureReason());
            }
            if (o.report().status() != ValidationReport.Status.PASS) {
                return failure(reply, cp, "validation failed: " + String.join("; ", o.report().violations()));
            }

            PlanSummary plan = stamp(new PlanSummary(), cp.getEventId(), cp.getSnapshotRevision());
            plan.setRequestId(cp.getRequestId());
            plan.setPlanId(result.planId());
            plan.setSnapshotRevision(cp.getSnapshotRevision());
            plan.setPackages(result.packages().stream().map(PlanConversions::toInfo).collect(Collectors.toList()));
            plan.setDeferredDemandIds(result.deferredDemandIds());
            plan.setDistanceM(result.packages().stream().mapToDouble(RoutePackage::distanceM).sum());
            plan.setSaltRequiredKg(result.packages().stream().mapToDouble(RoutePackage::saltRequiredKg).sum());
            plan.setValidationStatus(o.report().status().name());
            plan.setComputeMillis(o.computeMillis());
            reply.setPerformative(ACLMessage.INFORM);
            fill(reply, new PlanReady(plan));
            decision(String.format("%s: %d validated package(s) %s, %d deferred, %.1f km, built + validated in %d ms",
                    cp.getRequestId(), result.packages().size(), byClass(result), result.deferredDemandIds().size(),
                    plan.getDistanceM() / 1000.0, o.computeMillis()));
            return reply;
        } finally {
            state("Idle");
        }
    }

    /** Builds and validates in the worker within the budget (A2 &sect;5.2). */
    private Outcome runBounded(WorldSnapshot snapshot, int seconds) {
        PlanningDeadline deadline = new PlanningDeadline(seconds);
        long start = System.nanoTime();
        Future<Outcome> f = worker.submit(() -> {
            PlanResult r = builder.build(snapshot, deadline);
            ValidationReport rep = r.failed() ? null : validator.validate(snapshot, r.packages(), r.deferredDemandIds());
            return new Outcome(r, rep, (System.nanoTime() - start) / 1_000_000);
        });
        try {
            return f.get(deadline.remainingMillis() + 50, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            return failed(snapshot, "planning time budget of " + seconds + " s exceeded");
        } catch (InterruptedException e) {
            f.cancel(true);
            Thread.currentThread().interrupt();
            return failed(snapshot, "planner interrupted");
        } catch (Exception e) {
            return failed(snapshot, "planner error: " + e.getCause());
        }
    }

    private static Outcome failed(WorldSnapshot s, String reason) {
        return new Outcome(PlanResult.failure(String.format("plan-%02d", s.revision()), reason,
                java.util.List.of()), null, 0);
    }

    private ACLMessage failure(ACLMessage reply, ComputePlan cp, String reason) {
        reply.setPerformative(ACLMessage.FAILURE);
        reply.setContent(reason); // TODO(A2 §11.1): encode as SL (action, reason)
        decision(cp.getRequestId() + " failed: " + reason);
        return reply;
    }

    private static String byClass(PlanResult r) {
        Map<Integer, Long> counts = new TreeMap<>(r.packages().stream()
                .collect(Collectors.groupingBy(RoutePackage::priority, Collectors.counting())));
        return counts.entrySet().stream().map(e -> "class " + e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining(", ", "(", ")"));
    }
}
