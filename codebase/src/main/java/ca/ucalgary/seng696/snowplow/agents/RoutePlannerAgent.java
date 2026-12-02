package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.behaviours.PlanRequestResponder;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.FailureDetail;
import ca.ucalgary.seng696.snowplow.ontology.FailureReported;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.PlanReady;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.ValidationInfo;
import ca.ucalgary.seng696.snowplow.planning.GreedyPackageBuilder;
import ca.ucalgary.seng696.snowplow.planning.LocalSearchImprover;
import ca.ucalgary.seng696.snowplow.planning.PlanResult;
import ca.ucalgary.seng696.snowplow.planning.PlanningDeadline;
import ca.ucalgary.seng696.snowplow.validation.IndependentPlanValidator;
import ca.ucalgary.seng696.snowplow.validation.ValidationReport;
import jade.content.ContentElementList;
import jade.content.onto.basic.Action;
import jade.lang.acl.ACLMessage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * RoutePlanner (A2 &sect;5, UC-R1). Stateless: reads an immutable snapshot, builds depot-to-depot
 * packages (greedy construction, then optional local-search improvement), validates them
 * independently and returns PlanReady with the validation report, or an explicit FAILURE whose
 * content is the FIPA pair {@code ((action …) (FailureReported …))}. Cannot award work, alter
 * coverage or decide hazards.
 *
 * <p>Construction, improvement and validation run in a worker future bounded by the request's
 * time budget, with cooperative cancellation; the agent thread polls it and stays responsive.
 * The worker only reads the snapshot: it never mutates World or sends ACL.</p>
 */
public class RoutePlannerAgent extends SnowAgent implements PlanRequestResponder.Planner {

    private GreedyPackageBuilder builder;
    private LocalSearchImprover improver;
    private IndependentPlanValidator validator;
    private ExecutorService worker;
    private final Map<String, Job> jobs = new HashMap<>();

    private record Outcome(PlanResult result, ValidationReport report, long computeMillis, double greedyM) {
    }

    private record Job(Future<Outcome> future, PlanningDeadline deadline, long start) {
    }

    public RoutePlannerAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_ROUTE_PLANNING;
    }

    private boolean localSearch;
    private int plansComputed;

    @Override
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        if (!DirectiveKind.SET_LOCAL_SEARCH.name().equals(d.getKind())) {
            return super.onDirective(d);
        }
        boolean on = switch (d.getValue().toLowerCase(java.util.Locale.ROOT)) {
            case "on", "true" -> true;
            case "off", "false" -> false;
            default -> throw new IllegalArgumentException("value must be on or off");
        };
        if (on == localSearch) {
            return DirectiveOutcome.refused("local search is already " + (on ? "on" : "off"));
        }
        localSearch = on;
        property("Local search", on ? "on (2-opt, relocate, between packages)" : "off (greedy construction only)");
        return DirectiveOutcome.applied("local search " + (on ? "on: plans are improved by 2-opt and relocate moves"
                : "off: plans are the greedy construction") + " from the next request");
    }

    @Override
    protected void onSetup() {
        localSearch = ctx.config().getBool("planning.localSearch");
        property("Local search", localSearch ? "on (2-opt, relocate, between packages)" : "off (greedy construction only)");
        property("Time budget", ctx.config().getInt("planning.timeLimitSeconds") + " s per plan");
        property("Plans computed", 0);
        property("Last plan", "none yet");
        builder = new GreedyPackageBuilder(ctx.world().network());
        improver = new LocalSearchImprover(ctx.world().network());
        validator = new IndependentPlanValidator(ctx.world().network());
        worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "planner-worker");
            t.setDaemon(true);
            return t;
        });
        addBehaviour(new PlanRequestResponder(this, this));
        state("Idle");
    }

    @Override
    protected void takeDown() {
        if (worker != null) {
            worker.shutdownNow();
        }
        super.takeDown();
    }

    @Override
    public String admit(ComputePlan cp) {
        if (cp.getTimeLimitSeconds() <= 0) {
            return "time budget must be positive";
        }
        if (ctx.world().snapshot(cp.getSnapshotId()) == null) {
            return "unknown snapshot " + cp.getSnapshotId();
        }
        busy("plan", true);
        state("Planning " + cp.getRequestId() + " (revision " + cp.getSnapshotRevision() + ")");
        return null;
    }

    @Override
    public void start(ComputePlan cp) {
        WorldSnapshot snapshot = ctx.world().snapshot(cp.getSnapshotId());
        PlanningDeadline deadline = new PlanningDeadline(cp.getTimeLimitSeconds());
        boolean improve = localSearch;
        long start = System.nanoTime();
        Future<Outcome> f = worker.submit(() -> {
            PlanResult r = builder.build(snapshot, deadline);
            double greedy = r.packages().stream().mapToDouble(RoutePackage::distanceM).sum();
            if (!r.failed() && improve) {
                try {
                    r = new PlanResult(r.planId(), improver.improve(r.packages(), snapshot.blockedEdgeIds(), deadline,
                            ctx.inputs().fleet().capacityKg()),
                            r.deferredDemandIds(), null, List.of());
                } catch (PlanningDeadline.Expired e) {
                    // keep the greedy packages: improvement is optional
                }
            }
            ValidationReport rep = r.failed() ? null : validator.validate(snapshot, r.packages(), r.deferredDemandIds());
            return new Outcome(r, rep, (System.nanoTime() - start) / 1_000_000, greedy);
        });
        jobs.put(cp.getRequestId(), new Job(f, deadline, start));
    }

    @Override
    public ACLMessage poll(ACLMessage request, ComputePlan cp) {
        Job job = jobs.get(cp.getRequestId());
        Outcome o;
        if (job.future().isDone()) {
            try {
                o = job.future().get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                o = failed(cp, "planner interrupted");
            } catch (ExecutionException e) {
                o = failed(cp, "planner error: " + e.getCause());
            }
        } else if (job.deadline().remainingMillis() < -50) {
            job.future().cancel(true);
            o = failed(cp, "planning time budget of " + cp.getTimeLimitSeconds() + " s exceeded");
        } else {
            return null;
        }
        jobs.remove(cp.getRequestId());
        try {
            return reply(request, cp, o);
        } finally {
            state("Idle");
            busy("plan", false);
        }
    }

    private ACLMessage reply(ACLMessage request, ComputePlan cp, Outcome o) {
        ACLMessage reply = request.createReply();
        PlanResult result = o.result();
        if (result.failed()) {
            return failure(reply, request, cp, "INFEASIBLE", result.failureReason(), result.failedDemandIds());
        }
        if (o.report().status() != ValidationReport.Status.PASS) {
            return failure(reply, request, cp, "VALIDATION_FAILED",
                    "validation failed: " + String.join("; ", o.report().violations()), List.of());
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
        ValidationInfo vi = new ValidationInfo();
        vi.setStatus(o.report().status().name());
        vi.setPackagesChecked(result.packages().size());
        vi.setDemandsCovered((int) result.packages().stream().flatMap(p -> p.steps().stream())
                .filter(s -> s.demandId() != null).count());
        vi.setDemandsDeferred(result.deferredDemandIds().size());
        vi.setViolations(o.report().violations());
        plan.setValidationReport(vi);
        plan.setComputeMillis(o.computeMillis());
        reply.setPerformative(ACLMessage.INFORM);
        fill(reply, new PlanReady(plan));
        double saved = o.greedyM() - plan.getDistanceM();
        plansComputed++;
        property("Plans computed", plansComputed);
        property("Last plan", String.format(java.util.Locale.ROOT, "%s: %d package(s), %.1f km, %d deferred",
                cp.getRequestId(), result.packages().size(), plan.getDistanceM() / 1000.0,
                result.deferredDemandIds().size()));
        decision(String.format("%s: %d validated package(s) %s, %d deferred, %.1f km%s, built + validated in %d ms",
                cp.getRequestId(), result.packages().size(), byClass(result), result.deferredDemandIds().size(),
                plan.getDistanceM() / 1000.0, saved > 1 ? String.format(" (local search saved %.1f km)", saved / 1000.0)
                        : "", o.computeMillis()));
        record("PLAN", "requestId=" + cp.getRequestId() + ";packages=" + result.packages().size() + ";distanceM="
                + Math.round(plan.getDistanceM()) + ";greedyM=" + Math.round(o.greedyM()) + ";computeMillis="
                + o.computeMillis() + ";deferred=" + result.deferredDemandIds().size());
        return reply;
    }

    private Outcome failed(ComputePlan cp, String reason) {
        return new Outcome(PlanResult.failure(String.format("plan-%02d", cp.getSnapshotRevision()), reason, List.of()),
                null, 0, 0);
    }

    /** FAILURE content as the FIPA pair (action, reason) (A2 &sect;11.1). */
    private ACLMessage failure(ACLMessage reply, ACLMessage request, ComputePlan cp, String code, String reason,
                               List<String> demandIds) {
        reply.setPerformative(ACLMessage.FAILURE);
        FailureDetail d = new FailureDetail();
        d.setCode(code);
        d.setReason(reason);
        d.setUnfinishedDemandIds(demandIds);
        try {
            ContentElementList pair = new ContentElementList();
            pair.add((Action) extract(request));
            pair.add(new FailureReported(d));
            fill(reply, pair);
        } catch (Exception e) {
            reply.setContent(reason);
        }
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
