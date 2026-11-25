package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.PlanRequestResponder;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.ontology.PlanReady;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.planning.GreedyPackageBuilder;
import ca.ucalgary.seng696.snowplow.planning.PlanResult;
import ca.ucalgary.seng696.snowplow.planning.PlanningDeadline;
import ca.ucalgary.seng696.snowplow.validation.IndependentPlanValidator;
import ca.ucalgary.seng696.snowplow.validation.ValidationReport;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import jade.lang.acl.ACLMessage;

/**
 * RoutePlanner (A2 &sect;5, UC-R1). Stateless: reads an immutable snapshot, builds depot-to-depot
 * packages, validates them independently and returns PlanReady or an explicit failure.
 * Cannot award work, alter coverage or decide hazards.
 *
 * <p>Implemented: the full RequestPlan conversation. The builder and validator are stubs, so
 * every non-empty request currently ends in an explicit failure.</p>
 */
public class RoutePlannerAgent extends SnowAgent {

    private GreedyPackageBuilder builder;
    private IndependentPlanValidator validator;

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
        addBehaviour(new PlanRequestResponder(this, this::admit, this::compute));
        state("Idle");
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
        WorldSnapshot snapshot = ctx.world().snapshot(cp.getSnapshotId());
        PlanningDeadline deadline = new PlanningDeadline(cp.getTimeLimitSeconds());
        PlanResult result = builder.build(snapshot, deadline);
        ACLMessage reply = request.createReply();
        try {
            if (result.failed()) {
                reply.setPerformative(ACLMessage.FAILURE);
                reply.setContent(result.failureReason()); // TODO(A2 §11.1): encode as SL (action, reason)
                decision(cp.getRequestId() + " failed: " + result.failureReason());
                return reply;
            }
            ValidationReport report = validator.validate(snapshot, result.packages());
            if (report.status() != ValidationReport.Status.PASS) {
                reply.setPerformative(ACLMessage.FAILURE);
                reply.setContent("validation failed: " + String.join("; ", report.violations()));
                decision(cp.getRequestId() + " rejected by validator: " + report.violations());
                return reply;
            }
            PlanSummary ready = stamp(new PlanSummary(), cp.getEventId(), cp.getSnapshotRevision());
            ready.setRequestId(cp.getRequestId());
            ready.setSnapshotRevision(cp.getSnapshotRevision());
            ready.setPackageCount(result.packages().size());
            ready.setDeferredDemandIds(result.deferredDemandIds());
            ready.setValidationStatus(report.status().name());
            reply.setPerformative(ACLMessage.INFORM);
            fill(reply, new PlanReady(ready));
            decision(cp.getRequestId() + ": " + result.packages().size() + " validated package(s)");
            return reply;
        } finally {
            state("Idle");
        }
    }
}
