package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.allocation.AwardPolicy;
import ca.ucalgary.seng696.snowplow.behaviours.HazardReviewBehaviour;
import ca.ucalgary.seng696.snowplow.behaviours.PackageAuctionBehaviour;
import ca.ucalgary.seng696.snowplow.behaviours.PlanRequestBehaviour;
import ca.ucalgary.seng696.snowplow.behaviours.ServiceDiscovery;
import ca.ucalgary.seng696.snowplow.behaviours.StreamReceiver;
import ca.ucalgary.seng696.snowplow.behaviours.WeatherSubscriber;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.EventStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.ExecutePackage;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.ProgressRecorded;
import ca.ucalgary.seng696.snowplow.ontology.ServiceProgress;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * EventCoordinator + HazardReviewer (A2 &sect;4, UC-O1..O3). Opens/closes snow events, requests
 * plans, runs auctions, reviews hazards and repairs plans. Sole writer of the route board and
 * hazard review status.
 *
 * <p>Implemented: weather subscription, forecast trigger and single event opening with initial
 * demand, Plow discovery, RequestPlan conversation, stale-result check and publication of the
 * validated plan on the route board; allocation (UC-O2): serialized Contract Net auctions in
 * priority order behind the award gate, bid selection, award commit, queueing and retry of unbid
 * packages; idempotent reconciliation of progress receipts; class completion ticks; guarded
 * closure (all demand complete, no active assignment) and the INCOMPLETE outcome at the horizon.
 * TODO: hazard review + repair (UC-O3): revocation, residual re-plan and re-auction after a
 * failure; metrics export (UC-O1).</p>
 */
public class OrchestratorAgent extends SnowAgent implements PlanRequestBehaviour.Listener,
        PackageAuctionBehaviour.Listener {

    private AID planner;
    private List<AID> plows = List.of();
    private String eventId;
    private EventStatus status = EventStatus.MONITORING;
    private int planRevision;
    private String pendingRequestId;
    private double lastForecast;

    // Allocation (UC-O2)
    private String auctionInProgress;
    private final Set<String> waiting = new HashSet<>();
    private int lastNoBidTick = -1;
    private String lastGateNote;

    // Reconciliation and outcomes
    private final Set<String> reconciledReceipts = new HashSet<>();
    private final Map<Integer, Integer> classCompletedTick = new TreeMap<>();
    private final Map<String, Integer> awardTick = new LinkedHashMap<>();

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
        addBehaviour(new StreamReceiver(this, SnowVocabulary.PROTOCOL_PROGRESS, this::onProgress));
        addBehaviour(new HazardReviewBehaviour(this));
        showState();
    }

    @Override
    protected void onTick(TickNotice t) {
        // Retry queued packages at the configured retry tick even if no availability change was seen.
        int retry = ctx.config().getInt("allocation.retryTicks");
        // Skipped while every discovered Plow holds an active package: nothing could have changed.
        if (!waiting.isEmpty() && auctionInProgress == null && lastNoBidTick >= 0
                && t.tick() - lastNoBidTick >= retry
                && ctx.world().routeBoard().busyPlows().size() < plows.size()) {
            waiting.clear();
            allocate("retry after " + retry + " ticks");
        }
    }

    // ---- UC-O1: manage a snow event -----------------------------------------------------

    private void onWeather(WeatherReport w) {
        lastForecast = w.getForecastAccumulationCm();
        double trigger = ctx.config().getDouble("event.forecastTriggerCm");
        if (eventId == null && lastForecast >= trigger) {
            openEvent(w.getTick(), trigger);
        }
        if (w.isScenarioEnded()) {
            horizonReached();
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

    private void horizonReached() {
        if (eventId == null) {
            decision("scenario ended; no event was opened");
            return;
        }
        if (status == EventStatus.CLOSED) {
            decision("scenario ended; " + eventId + " was closed at tick " + closedTick);
            return;
        }
        int outstanding = ctx.world().ledger().outstanding().size();
        status = EventStatus.INCOMPLETE;
        decision(String.format("scenario horizon reached → %s INCOMPLETE: %d of %d passes outstanding, "
                        + "%d package(s) still active, %d queued",
                eventId, outstanding, ctx.world().ledger().size(), ctx.world().routeBoard().activeCount(),
                ctx.world().routeBoard().count(RouteBoard.PackageStatus.OPEN)));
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
                        + "(%.0f%% deadhead) → published on route board rev %d",
                plan.getPlanId(), packages.size(), passes, deferred, total / 1000.0,
                total > 0 ? 100.0 * (total - service) / total : 0.0, plan.getSnapshotRevision()));
        showState();
        waiting.clear();
        allocate("new plan " + plan.getPlanId());
    }

    @Override
    public void planFailed(String requestId, String reason) {
        if (requestId.equals(pendingRequestId)) {
            pendingRequestId = null;
        }
        decision(requestId + " failed: " + reason + " → dispatch suspended (UC-O1 alternative flow)");
        showState();
    }

    // ---- UC-O2: allocate validated packages ------------------------------------------------

    /** Starts the next auction if none is running and the award gate allows one. */
    private void allocate(String why) {
        if (auctionInProgress != null || eventId == null) {
            return;
        }
        RouteBoard board = ctx.world().routeBoard();
        AwardPolicy.Candidate next = AwardPolicy.next(board.packages(), board::status, waiting);
        if (next.pkg() == null) {
            if (next.blockedBy() != null) {
                String note = "award gate closed: class-" + next.blockedBy().priority() + " "
                        + shortId(next.blockedBy().packageId()) + " is unawarded, so lower classes wait";
                if (!note.equals(lastGateNote)) {
                    lastGateNote = note;
                    decision(note);
                }
            }
            return;
        }
        lastGateNote = null;
        if (plows.isEmpty()) {
            error("cannot auction " + next.pkg().packageId() + ": no plows discovered");
            return;
        }
        RoutePackage pkg = next.pkg();
        auctionInProgress = pkg.packageId();

        ExecutePackage ep = stamp(new ExecutePackage(), eventId, board.revision());
        ep.setPackageId(pkg.packageId());
        ep.setPlanRevision(board.revision());
        ep.setPriority(pkg.priority());
        ep.setSaltRequiredKg(pkg.saltRequiredKg());
        pkg.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).findFirst()
                .ifPresent(s -> ep.setFirstServiceEdgeId(s.edgeId()));
        ep.setRoutePackage(PlanConversions.toInfo(pkg));

        ACLMessage cfp = newMessage(ACLMessage.CFP, FIPANames.InteractionProtocol.FIPA_CONTRACT_NET,
                conversationId(eventId, SnowVocabulary.CONV_ALLOCATE_ROUTES + "/" + pkg.packageId()),
                plows.toArray(new AID[0]));
        cfp.setReplyByDate(replyBy(ctx.config().getLong("protocol.cfpDeadlineMillis")));
        fill(cfp, new Action(getAID(), ep));
        addBehaviour(new PackageAuctionBehaviour(this, cfp, pkg, board.revision(), ep, this));
        decision(String.format("cfp %s (class %d, %d passes, %.0f kg salt) to %d plow(s) — %s",
                shortId(pkg.packageId()), pkg.priority(),
                pkg.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count(), pkg.saltRequiredKg(),
                plows.size(), why));
    }

    @Override
    public Assignment award(RoutePackage pkg, int revision, List<AwardPolicy.Offer> offers, List<String> refusals) {
        RouteBoard board = ctx.world().routeBoard();
        AwardPolicy.Selection sel = AwardPolicy.choose(pkg.packageId(), board.revision(), offers, board.busyPlows());
        String others = refusals.isEmpty() && sel.discarded().isEmpty() ? ""
                : " (" + String.join("; ", concat(refusals, sel.discarded())) + ")";
        if (sel.winner() == null) {
            decision("no feasible bid for " + shortId(pkg.packageId()) + others
                    + " → queued until a plow becomes available");
            return null;
        }
        try {
            Assignment a = board.award(pkg.packageId(), revision, sel.winner().plowId(), tick());
            awardTick.put(a.assignmentId(), tick());
            if (status == EventStatus.ALLOCATING) {
                status = EventStatus.EXECUTING;
            }
            decision(String.format("awarded %s to plow-%d as %s: lowest bid %.0f m of %d%s%s",
                    shortId(pkg.packageId()), a.plowId(), a.assignmentId(), sel.winner().costM(), offers.size(),
                    sel.tieBroken() ? ", tie broken by plow ID" : "", others));
            showState();
            return a;
        } catch (RouteBoard.BoardException e) {
            decision("award of " + shortId(pkg.packageId()) + " rejected by the route board: " + e.getMessage());
            return null;
        }
    }

    @Override
    public void auctionClosed(RoutePackage pkg, Assignment award) {
        if (pkg.packageId().equals(auctionInProgress)) {
            auctionInProgress = null;
        }
        if (award == null) {
            waiting.add(pkg.packageId());
            lastNoBidTick = tick();
        }
        allocate("next in priority order");
    }

    @Override
    public void packageResult(Assignment award, boolean success, String reason) {
        RouteBoard board = ctx.world().routeBoard();
        Assignment ended = board.finish(award.assignmentId(), success, tick());
        if (success) {
            decision(String.format("plow-%d completed %s (%s) in %d ticks; %d/%d passes done overall",
                    award.plowId(), shortId(award.packageId()), award.assignmentId(),
                    tick() - awardTick.getOrDefault(award.assignmentId(), tick()),
                    ctx.world().ledger().completedCount(), ctx.world().ledger().size()));
        } else {
            decision(String.format("plow-%d failed %s (%s): %s → package FAILED; re-planning its unfinished "
                            + "passes is the repair step (TODO UC-O3)", ended.plowId(), shortId(award.packageId()),
                    award.assignmentId(), reason));
        }
        checkClasses();
        checkClosure();
        showState();
        // Availability changed: queued packages get another chance.
        waiting.clear();
        allocate("plow-" + award.plowId() + " is available again");
    }

    // ---- reconciliation (UC-O1 main flow) ---------------------------------------------------

    private void onProgress(ACLMessage m) {
        ServiceProgress sp;
        try {
            ContentElement ce = extract(m);
            if (!(ce instanceof ProgressRecorded pr) || pr.getProgress() == null) {
                error("progress from " + m.getSender().getLocalName() + " has no ServiceProgress");
                return;
            }
            sp = pr.getProgress();
        } catch (Exception e) {
            error("cannot decode progress from " + m.getSender().getLocalName() + ": " + e.getMessage());
            return;
        }
        if (!reconciledReceipts.add(sp.getReceiptId())) {
            return; // duplicate report: idempotent
        }
        ServiceReceipt r = ctx.world().ledger().receipt(sp.getDemandId());
        if (r == null || !r.receiptId().equals(sp.getReceiptId())
                || !r.assignmentId().equals(sp.getAssignmentId())) {
            error("progress " + sp.getReceiptId() + " from " + m.getSender().getLocalName()
                    + " does not match the World receipt for " + sp.getDemandId());
            return;
        }
        checkClasses();
        showState();
    }

    /** Records T_k, the tick at which every class-k pass is complete (A2 &sect;12.3). */
    private void checkClasses() {
        for (int k = 1; k <= 3; k++) {
            if (classCompletedTick.containsKey(k)) {
                continue;
            }
            int[] p = ctx.world().ledger().classProgress(k);
            if (p[1] > 0 && p[0] == p[1]) {
                classCompletedTick.put(k, tick());
                decision(String.format("all %d class-%d passes complete at tick %d (T%d = %s)",
                        p[1], k, tick(), k, ctx.clock() == null ? "" : ctx.clock().clockText(tick())));
            }
        }
    }

    private Integer closedTick;

    /** Guarded closure, equation (1): all demand complete and no active assignment. */
    private void checkClosure() {
        if (status != EventStatus.EXECUTING && status != EventStatus.ALLOCATING) {
            return;
        }
        RouteBoard board = ctx.world().routeBoard();
        if (ctx.world().ledger().outstanding().isEmpty() && board.activeCount() == 0) {
            status = EventStatus.CLOSED;
            closedTick = tick();
            decision(String.format("all %d passes complete and every plow back at the depot → %s CLOSED at tick %d",
                    ctx.world().ledger().size(), eventId, closedTick));
        }
    }

    // ---- presentation -------------------------------------------------------------------------

    private void showState() {
        if (eventId == null) {
            state(String.format("Monitoring · forecast %.1f cm", lastForecast));
        } else {
            int total = ctx.world().ledger().size();
            int done = ctx.world().ledger().completedCount();
            RouteBoard board = ctx.world().routeBoard();
            String awards = board.planId() == null ? "" : String.format(" · %d active, %d queued",
                    board.activeCount(), board.count(RouteBoard.PackageStatus.OPEN));
            state(String.format("%s · %s · %d/%d passes%s", label(status), eventId, done, total,
                    status == EventStatus.CLOSED ? "" : awards));
        }
    }

    private static String label(EventStatus s) {
        return s.name().charAt(0) + s.name().substring(1).toLowerCase();
    }

    private static String shortId(String packageId) {
        return PlowAgent.shortId(packageId);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new java.util.ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    public String eventId() {
        return eventId;
    }

    /** Tick at which every class-k pass was complete, by class. */
    public Map<Integer, Integer> classCompletedTicks() {
        return Map.copyOf(classCompletedTick);
    }
}
