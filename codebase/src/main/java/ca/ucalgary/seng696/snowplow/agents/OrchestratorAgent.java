package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.HazardReviewBehaviour;
import ca.ucalgary.seng696.snowplow.behaviours.PlanRequestBehaviour;
import ca.ucalgary.seng696.snowplow.behaviours.ServiceDiscovery;
import ca.ucalgary.seng696.snowplow.behaviours.StreamReceiver;
import ca.ucalgary.seng696.snowplow.behaviours.WeatherSubscriber;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.EventStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

import java.util.List;
import java.util.stream.Collectors;

/**
 * EventCoordinator + HazardReviewer (A2 &sect;4, UC-O1..O3). Opens/closes snow events, requests
 * plans, runs auctions, reviews hazards and repairs plans. Sole writer of the route board and
 * hazard review status.
 *
 * <p>Implemented: weather subscription, forecast trigger and single event opening with initial
 * demand, Plow discovery, RequestPlan conversation, stale-result check and publication of the
 * validated plan on the route board, receivers for progress and hazard proposals.
 * TODO: allocation (UC-O2), hazard review + repair (UC-O3), guarded closure and metrics export
 * (UC-O1).</p>
 */
public class OrchestratorAgent extends SnowAgent implements PlanRequestBehaviour.Listener {

    private AID planner;
    private List<AID> plows = List.of();
    private String eventId;
    private EventStatus status = EventStatus.MONITORING;
    private int planRevision;
    private String pendingRequestId;
    private double lastForecast;

    public OrchestratorAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_COORDINATION;
    }

    @Override
    protected void onSetup() {
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_ROUTE_PLANNING, found -> {
            planner = found.get(0);
            decision("discovered route planner: " + planner.getLocalName());
        }));
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_PLOWING, found -> {
            plows = found;
            decision("discovered " + plows.size() + " plow(s): "
                    + plows.stream().map(AID::getLocalName).collect(Collectors.joining(", ")));
            // TODO(FR14): DF subscription so Plows joining/leaving later are noticed.
        }));
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_WEATHER_FEED,
                found -> addBehaviour(new WeatherSubscriber(this, found.get(0), this::onWeather))));
        addBehaviour(new StreamReceiver(this, SnowVocabulary.PROTOCOL_PROGRESS,
                m -> decision("progress from " + m.getSender().getLocalName() + " received (reconciliation TODO)")));
        addBehaviour(new HazardReviewBehaviour(this));
        showState();
    }

    // ---- UC-O1: manage a snow event -----------------------------------------------------

    private void onWeather(WeatherReport w) {
        lastForecast = w.getForecastAccumulationCm();
        double trigger = ctx.config().getDouble("event.forecastTriggerCm");
        if (eventId == null && lastForecast >= trigger) {
            openEvent(w.getTick(), trigger);
        }
        if (w.isScenarioEnded()) {
            int outstanding = ctx.world().ledger().outstanding().size();
            decision(eventId == null
                    ? "scenario ended; no event was opened"
                    : String.format("scenario ended; %s is %s with %d of %d demands outstanding (closure TODO)",
                    eventId, status, outstanding, ctx.world().ledger().size()));
        }
        showState();
    }

    private void openEvent(int tick, double trigger) {
        eventId = "event-01";
        List<ServiceDemand> demands = ctx.world().ledger().createInitialDemand(eventId, ctx.world().network());
        decision(String.format("forecast %.1f cm ≥ %.1f cm trigger → opened %s with %d service demands on %d required edges",
                lastForecast, trigger, eventId, demands.size(), ctx.world().network().requiredEdgeCount()));
        status = EventStatus.PLANNING;
        requestPlan(tick);
    }

    private void requestPlan(int tick) {
        if (planner == null) {
            error("cannot request a plan: no route planner discovered");
            return;
        }
        planRevision++;
        WorldSnapshot snapshot = ctx.world().freezeSnapshot(planRevision, tick);
        String requestId = String.format("plan-%02d", planRevision);
        pendingRequestId = requestId;

        ComputePlan cp = stamp(new ComputePlan(), eventId, planRevision);
        cp.setRequestId(requestId);
        cp.setSnapshotRevision(planRevision);
        cp.setSnapshotId(snapshot.snapshotId());
        cp.setTimeLimitSeconds(ctx.config().getInt("planning.timeLimitSeconds"));
        cp.setSeed(ctx.inputs().scenario().seed());

        ACLMessage req = newMessage(ACLMessage.REQUEST, FIPANames.InteractionProtocol.FIPA_REQUEST,
                conversationId(eventId, requestId), planner);
        req.setReplyByDate(replyBy(ctx.config().getLong("protocol.planReplyMillis")));
        fill(req, new Action(planner, cp));
        addBehaviour(new PlanRequestBehaviour(this, req, requestId, this));
        decision("requested " + requestId + " over " + snapshot.outstandingDemands().size()
                + " outstanding demands (" + snapshot.snapshotId() + ")");
    }

    @Override
    public void planAgreed(String requestId) {
        showState();
    }

    @Override
    public void planReady(String requestId, PlanSummary plan) {
        if (!requestId.equals(pendingRequestId) || plan.getSnapshotRevision() != planRevision) {
            decision("discarded stale " + requestId + " (revision " + plan.getSnapshotRevision()
                    + ", current " + planRevision + ")");
            return;
        }
        if (!"PASS".equals(plan.getValidationStatus())) {
            planFailed(requestId, "plan arrived without a PASS validation report");
            return;
        }
        pendingRequestId = null;
        List<RoutePackage> packages = plan.getPackages() == null ? List.of()
                : plan.getPackages().stream().map(p -> PlanConversions.toDomain(p, plan.getPlanId())).toList();
        ctx.world().routeBoard().publishPlan(plan.getPlanId(), plan.getSnapshotRevision(), packages);

        double total = packages.stream().mapToDouble(RoutePackage::distanceM).sum();
        double service = packages.stream().flatMap(p -> p.steps().stream())
                .filter(s -> s.mode() == StepMode.SERVICE)
                .mapToDouble(s -> ctx.world().network().edge(s.edgeId()).lengthM()).sum();
        long passes = packages.stream().flatMap(p -> p.steps().stream()).map(RouteStep::demandId)
                .filter(java.util.Objects::nonNull).count();
        int deferred = plan.getDeferredDemandIds() == null ? 0 : plan.getDeferredDemandIds().size();
        status = EventStatus.ALLOCATING;
        decision(String.format("%s accepted: %d package(s) covering %d pass(es), %d deferred, %.1f km planned "
                        + "(%.0f%% deadhead) → published on route board rev %d; allocation (Contract Net) TODO",
                plan.getPlanId(), packages.size(), passes, deferred, total / 1000.0,
                total > 0 ? 100.0 * (total - service) / total : 0.0, plan.getSnapshotRevision()));
        showState();
    }

    @Override
    public void planFailed(String requestId, String reason) {
        if (requestId.equals(pendingRequestId)) {
            pendingRequestId = null;
        }
        decision(requestId + " failed: " + reason + " → dispatch suspended (UC-O1 alternative flow)");
        showState();
    }

    private void showState() {
        if (eventId == null) {
            state(String.format("Monitoring · forecast %.1f cm", lastForecast));
        } else {
            int total = ctx.world().ledger().size();
            int done = ctx.world().ledger().completedCount();
            state(String.format("%s · %s · %d/%d demands done", label(status), eventId, done, total));
        }
    }

    private static String label(EventStatus s) {
        return s.name().charAt(0) + s.name().substring(1).toLowerCase();
    }

    public String eventId() {
        return eventId;
    }
}
