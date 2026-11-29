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
import ca.ucalgary.seng696.snowplow.domain.EdgeOverride;
import ca.ucalgary.seng696.snowplow.domain.EventStatus;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.OverrideKind;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;
import ca.ucalgary.seng696.snowplow.hazard.HazardAuthority;
import ca.ucalgary.seng696.snowplow.monitoring.RunStats;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.ContentChecks;
import ca.ucalgary.seng696.snowplow.ontology.ExecutePackage;
import ca.ucalgary.seng696.snowplow.ontology.FailureDetail;
import ca.ucalgary.seng696.snowplow.ontology.HazardDecision;
import ca.ucalgary.seng696.snowplow.ontology.HazardDecisionRecorded;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import ca.ucalgary.seng696.snowplow.ontology.ProgressRecorded;
import ca.ucalgary.seng696.snowplow.ontology.PublishAssessment;
import ca.ucalgary.seng696.snowplow.ontology.ServiceProgress;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import ca.ucalgary.seng696.snowplow.simulation.Phase;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.Property;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.proto.SubscriptionInitiator;

import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * EventCoordinator + HazardReviewer (A2 &sect;4, UC-O1..O3). Sole writer of the route board,
 * review status and effective overrides.
 *
 * <p>Work per tick phase (A2 &sect;3.4):</p>
 * <ul>
 *   <li>REVIEW: answers the Monitor's PublishAssessment proposals with the review policy
 *       ({@link HazardAuthority}) and applies each verified effect once: ice adds one class-1
 *       pass and promotes the edge's unfinished work to class 1; other categories block the edge;
 *       a cleared block is resolved and lifted.</li>
 *   <li>REPAIR: the repair transaction of &sect;4.2 for verified hazards, failed packages and
 *       lifted blocks: receipts are already applied; affected unfinished assignments are revoked
 *       (adaptive policy) so their Plows stop at the next edge boundary; only unfinished demand
 *       is released; a new plan revision is requested over the residual set D_plan (eq. 6).</li>
 *   <li>ALLOCATE: opens the event at the forecast trigger; requests (re-)plans for new snow
 *       generations, ice passes and released work; runs serialized Contract Net auctions in
 *       priority order behind the award gate.</li>
 *   <li>RECONCILE: resolves treated ice, records class completion (T_k) and recovery (R_j),
 *       closes the event under equation (1) once the storm is over, or reports INCOMPLETE at the
 *       horizon with the outstanding work and its causes.</li>
 * </ul>
 * <p>Progress receipts are reconciled idempotently as they arrive. Plows are tracked with a DF
 * subscription, so Plows joining or leaving at a tick boundary are noticed (FR14).</p>
 *
 * <p>Policy {@code allocation.policy=fixed} is the A2 &sect;12.2 baseline: awards are never
 * revoked or reassigned and work released by a disruption is not re-planned; routine snow
 * generations are still planned.</p>
 */
public class OrchestratorAgent extends SnowAgent implements PlanRequestBehaviour.Listener,
        PackageAuctionBehaviour.Listener, HazardReviewBehaviour.Reviewer {

    /** Work the repair transaction must handle at the next REPAIR phase. */
    private record Repair(String kind, long edgeId, String hazardId, RunStats.Disruption disruption,
                          Set<String> released) {
    }

    private AID planner;
    private final Map<Long, AID> plows = new TreeMap<>();
    private final Set<Long> failedPlows = new TreeSet<>();
    private boolean fixedPolicy;
    private String eventId;
    private EventStatus status = EventStatus.MONITORING;
    private int planRevision;
    private String pendingRequestId;
    private String pendingCause = "";
    private long requestNanos;
    private double lastForecast;
    private boolean scenarioEnded;

    // Allocation (UC-O2)
    private String auctionInProgress;
    private final Set<String> waiting = new HashSet<>();
    private int lastNoBidTick = -1;
    private String lastGateNote;
    private boolean availabilityChanged;
    private int lastIdlePlows;

    // Repair and planning (UC-O3)
    private final List<Repair> pendingRepairs = new ArrayList<>();
    private boolean needPlan;
    private String planCause = "";
    private int lastPlanTick = -1000;
    private final Set<String> deferredKnown = new TreeSet<>();
    private final Set<String> abandoned = new TreeSet<>();
    private final Map<String, List<String>> overridesOfHazard = new HashMap<>();
    private HazardAuthority authority;
    private int replanInterval;
    /** Operator closures and priority overrides: edge → key in {@link #overridesOfHazard}. */
    private final Map<Long, String> operatorClosures = new TreeMap<>();
    private final Map<Long, String> operatorPriority = new TreeMap<>();

    // Reconciliation and outcomes
    private final Set<String> reconciledReceipts = new HashSet<>();
    private final Set<Integer> classComplete = new HashSet<>();
    private final Map<String, Integer> awardTick = new LinkedHashMap<>();
    private Integer closedTick;
    private boolean runOver;

    public OrchestratorAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_COORDINATION;
    }

    @Override
    protected void onSetup() {
        fixedPolicy = "fixed".equalsIgnoreCase(ctx.config().get("allocation.policy"));
        ctx.stats().policy(fixedPolicy ? "fixed" : "adaptive");
        authority = new HazardAuthority(ctx.config().getDouble("hazard.verifyConfidence"));
        replanInterval = ctx.config().getInt("planning.replanIntervalTicks");
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_ROUTE_PLANNING, found -> {
            planner = found.get(0);
            decision("discovered route planner: " + planner.getLocalName());
        }));
        addBehaviour(new PlowDirectory());
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_WEATHER_FEED,
                found -> addBehaviour(new WeatherSubscriber(this, found.get(0), this::onWeather))));
        addBehaviour(new StreamReceiver(this, SnowVocabulary.PROTOCOL_PROGRESS, this::onProgress));
        addBehaviour(new HazardReviewBehaviour(this, this));
        if (fixedPolicy) {
            decision("allocation policy: fixed assignments (baseline) — awards are never revoked or reassigned");
        }
        showState();
    }

    private void onWeather(WeatherReport w) {
        lastForecast = w.getForecastAccumulationCm();
        scenarioEnded |= w.isScenarioEnded();
    }

    @Override
    protected void onTick(TickNotice t) {
        switch (t.phase()) {
            case REPAIR -> repair(t.tick());
            case ALLOCATE -> allocatePhase(t.tick());
            case RECONCILE -> reconcilePhase(t);
            default -> {
            }
        }
    }

    // ---- UC-O1: open the event ------------------------------------------------------------------

    private void openEvent(int tick, double trigger) {
        eventId = "event-01";
        List<ServiceDemand> demands = ctx.world().openEvent(eventId, tick);
        for (ServiceDemand d : demands) {
            record("DEMAND", "demandId=" + d.demandId() + ";edgeId=" + d.edgeId() + ";generation=1;priority="
                    + d.effectivePriority() + ";cause=initial");
        }
        record("EVENT", "eventId=" + eventId + ";status=OPENED;tick=" + tick);
        ctx.stats().opened(tick);
        decision(String.format("forecast %.1f cm ≥ %.1f cm trigger → opened %s with %d service demands on %d required edges",
                lastForecast, trigger, eventId, demands.size(), ctx.world().network().requiredEdgeCount()));
        setStatus(EventStatus.PLANNING);
        needPlan = true;
        planCause = "initial plan";
    }

    private void setStatus(EventStatus s) {
        status = s;
        ctx.stats().event(eventId, s.name());
    }

    // ---- ALLOCATE phase: planning and auctions ----------------------------------------------------

    private void allocatePhase(int tick) {
        double trigger = ctx.config().getDouble("event.forecastTriggerCm");
        if (eventId == null && lastForecast >= trigger) {
            openEvent(tick, trigger);
        }
        returnRepairedPlows();
        if (eventId == null || status == EventStatus.CLOSED || status == EventStatus.INCOMPLETE) {
            return;
        }
        if (!needPlan && pendingRequestId == null) {
            Set<String> residual = residual();
            if (!residual.isEmpty() && tick - lastPlanTick >= replanInterval) {
                needPlan = true;
                planCause = residual.size() + " unplanned pass(es) (new snow generation or released work)";
            }
        }
        if (needPlan && pendingRequestId == null) {
            needPlan = false;
            requestPlan(tick, planCause);
            return; // the auctions follow the plan within this phase
        }
        int idle = idlePlowsAtDepot();
        if (idle > lastIdlePlows) {
            availabilityChanged = true;
        }
        lastIdlePlows = idle;
        int retry = ctx.config().getInt("allocation.retryTicks");
        if (availabilityChanged) {
            availabilityChanged = false;
            waiting.clear();
            allocate("a plow became available");
        } else if (!waiting.isEmpty() && lastNoBidTick >= 0 && tick - lastNoBidTick >= retry && idle > 0) {
            waiting.clear();
            allocate("retry after " + retry + " ticks");
        } else {
            allocate("open packages");
        }
    }

    /** A failed Plow that was repaired (operator directive) is healthy again (read from World). */
    private void returnRepairedPlows() {
        for (Long id : List.copyOf(failedPlows)) {
            PlowState s = ctx.world().plowStates().get(id);
            if (s != null && s.status() != PlowStatus.FAILED && s.status() != PlowStatus.LEFT) {
                failedPlows.remove(id);
                availabilityChanged = true;
                decision("plow-" + id + " is back in service after repair → it can bid again");
            }
        }
    }

    /** Healthy Plows standing idle at the depot without an assignment (read from World). */
    private int idlePlowsAtDepot() {
        long depot = ctx.world().network().depot().nodeId();
        int n = 0;
        for (PlowState s : ctx.world().plowStates().values()) {
            if (plows.containsKey(s.plowId()) && !failedPlows.contains(s.plowId()) && s.status() == PlowStatus.IDLE
                    && s.currentNodeId() != null && s.currentNodeId() == depot && s.assignmentId() == null) {
                n++;
            }
        }
        return n;
    }

    /**
     * Equation (6): outstanding demand that no live package covers and that is neither reserved,
     * known to be blocked, nor (baseline only) abandoned.
     */
    private Set<String> residual() {
        RouteBoard board = ctx.world().routeBoard();
        Set<String> reserved = reserved();
        Set<String> covered = board.demandIdsOf(RouteBoard.PackageStatus.OPEN);
        Set<Long> blocked = ctx.world().blockedEdges();
        Set<String> out = new TreeSet<>();
        for (ServiceDemand d : ctx.world().ledger().outstanding()) {
            String id = d.demandId();
            if (reserved.contains(id) || covered.contains(id)) {
                continue;
            }
            if (blocked.contains(d.edgeId()) && deferredKnown.contains(id)) {
                continue;
            }
            if (fixedPolicy && (abandoned.contains(id) || d.causeHazardId() != null)) {
                continue;
            }
            out.add(id);
        }
        return out;
    }

    /** D_reserved: unfinished work of active assignments plus edges entered by revoked Plows. */
    private Set<String> reserved() {
        Set<String> r = new TreeSet<>();
        for (String id : ctx.world().routeBoard().demandIdsOf(RouteBoard.PackageStatus.AWARDED)) {
            if (!ctx.world().ledger().isDone(id)) {
                r.add(id);
            }
        }
        for (PlowState s : ctx.world().plowStates().values()) {
            if (s.currentDemandId() != null && s.status() != PlowStatus.FAILED && s.status() != PlowStatus.LEFT
                    && !failedPlows.contains(s.plowId()) && !ctx.world().ledger().isDone(s.currentDemandId())) {
                r.add(s.currentDemandId()); // an entered edge may still be completed (A2 §4.2)
            }
        }
        return r;
    }

    private void requestPlan(int tick, String cause) {
        if (planner == null) {
            error("cannot request a plan: no route planner discovered");
            return;
        }
        planRevision++;
        Set<String> exclude = reserved();
        if (fixedPolicy) {
            exclude.addAll(ctx.world().routeBoard().demandIdsOf(RouteBoard.PackageStatus.OPEN));
            exclude.addAll(abandoned);
            ctx.world().ledger().outstanding().stream().filter(d -> d.causeHazardId() != null)
                    .forEach(d -> exclude.add(d.demandId()));
        }
        int healthy = (int) plows.keySet().stream().filter(id -> !failedPlows.contains(id)).count();
        WorldSnapshot snapshot = ctx.world().freezeSnapshot(planRevision, tick, exclude, healthy);
        String requestId = String.format("plan-%02d", planRevision);
        pendingRequestId = requestId;
        pendingCause = cause;
        lastPlanTick = tick;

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
        busy("plan", true);
        requestNanos = System.nanoTime();
        addBehaviour(new PlanRequestBehaviour(this, req, requestId, this));
        long planned = snapshot.outstandingDemands().stream()
                .filter(d -> !snapshot.reservedDemandIds().contains(d.demandId())).count();
        record("REPLAN", "requestId=" + requestId + ";revision=" + planRevision + ";tick=" + tick + ";cause=" + cause);
        decision("requested " + requestId + " over " + planned + " residual pass(es), " + exclude.size()
                + " reserved (" + cause + ")");
    }

    @Override
    public void planAgreed(String requestId) {
        if (status == EventStatus.MONITORING) {
            setStatus(EventStatus.PLANNING);
        }
        showState();
    }

    @Override
    public void planReady(String requestId, PlanSummary plan) {
        try {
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
            long responseMillis = (System.nanoTime() - requestNanos) / 1_000_000;
            ctx.stats().plannerTiming(new RunStats.PlannerTiming(requestId, plan.getComputeMillis(), responseMillis,
                    pendingCause));
            List<RoutePackage> packages = plan.getPackages() == null ? List.of()
                    : plan.getPackages().stream().map(p -> PlanConversions.toDomain(p, plan.getPlanId())).toList();
            RouteBoard board = ctx.world().routeBoard();
            int superseded = (int) board.openPackages().size();
            board.publishPlan(plan.getPlanId(), plan.getSnapshotRevision(), packages, tick(), !fixedPolicy, pendingCause);
            deferredKnown.clear();
            if (plan.getDeferredDemandIds() != null) {
                deferredKnown.addAll(plan.getDeferredDemandIds());
            }
            double total = packages.stream().mapToDouble(RoutePackage::distanceM).sum();
            double service = packages.stream().flatMap(p -> p.steps().stream())
                    .filter(s -> s.mode() == StepMode.SERVICE)
                    .mapToDouble(s -> ctx.world().network().edge(s.edgeId()).lengthM()).sum();
            long passes = packages.stream().flatMap(p -> p.steps().stream()).map(RouteStep::demandId)
                    .filter(java.util.Objects::nonNull).count();
            int deferred = deferredKnown.size();
            record("PLAN_PUBLISHED", "planId=" + plan.getPlanId() + ";revision=" + plan.getSnapshotRevision()
                    + ";packages=" + packages.size() + ";passes=" + passes + ";deferred=" + deferred
                    + ";superseded=" + (fixedPolicy ? 0 : superseded));
            decision(String.format("%s accepted: %d package(s) covering %d pass(es), %d deferred (blocked), %.1f km "
                            + "(%.0f%% deadhead) → route board revision %d%s", plan.getPlanId(), packages.size(), passes,
                    deferred, total / 1000.0, total > 0 ? 100.0 * (total - service) / total : 0.0,
                    plan.getSnapshotRevision(), !fixedPolicy && superseded > 0
                            ? ", superseding " + superseded + " unawarded package(s)" : ""));
            setStatus(board.activeCount() > 0 ? EventStatus.EXECUTING : EventStatus.ALLOCATING);
            showState();
            waiting.clear();
            allocate("new plan " + plan.getPlanId());
        } finally {
            if (pendingRequestId == null) {
                busy("plan", false);
            }
        }
    }

    @Override
    public void planFailed(String requestId, String reason) {
        if (requestId.equals(pendingRequestId)) {
            pendingRequestId = null;
            busy("plan", false);
        }
        decision(requestId + " failed: " + reason + " → no new awards from this request; residual work stays "
                + "outstanding and is planned again later (UC-O1 alternative flow)");
        showState();
    }

    // ---- UC-O2: allocate validated packages ------------------------------------------------------

    /** Starts the next auction if none is running and the award gate allows one. */
    private void allocate(String why) {
        if (auctionInProgress != null || eventId == null) {
            return;
        }
        RouteBoard board = ctx.world().routeBoard();
        AwardPolicy.Candidate next = AwardPolicy.next(board.openPackages(), board::status, waiting);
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
        List<AID> bidders = plows.entrySet().stream().filter(e -> !failedPlows.contains(e.getKey()))
                .map(Map.Entry::getValue).toList();
        if (bidders.isEmpty()) {
            if (!"no plows".equals(lastGateNote)) {
                decision("cannot auction " + shortId(next.pkg().packageId()) + ": no healthy plow in the fleet");
            }
            lastGateNote = "no plows";
            return;
        }
        RoutePackage pkg = next.pkg();
        auctionInProgress = pkg.packageId();
        busy("auction", true);
        int revision = board.revisionOf(pkg.packageId());

        ExecutePackage ep = stamp(new ExecutePackage(), eventId, revision);
        ep.setPackageId(pkg.packageId());
        ep.setPlanRevision(revision);
        ep.setPriority(pkg.priority());
        ep.setSaltRequiredKg(pkg.saltRequiredKg());
        pkg.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).findFirst()
                .ifPresent(s -> ep.setFirstServiceEdgeId(s.edgeId()));
        ep.setRoutePackage(PlanConversions.toInfo(pkg));

        ACLMessage cfp = newMessage(ACLMessage.CFP, FIPANames.InteractionProtocol.FIPA_CONTRACT_NET,
                conversationId(eventId, SnowVocabulary.CONV_ALLOCATE_ROUTES + "/" + pkg.packageId()),
                bidders.toArray(new AID[0]));
        cfp.setReplyByDate(replyBy(ctx.config().getLong("protocol.cfpDeadlineMillis")));
        fill(cfp, new Action(getAID(), ep));
        addBehaviour(new PackageAuctionBehaviour(this, cfp, pkg, revision, ep, this));
        decision(String.format("cfp %s (class %d, %d passes, %.0f kg salt) to %d plow(s) — %s",
                shortId(pkg.packageId()), pkg.priority(),
                pkg.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count(), pkg.saltRequiredKg(),
                bidders.size(), why));
    }

    @Override
    public Assignment award(RoutePackage pkg, int revision, List<AwardPolicy.Offer> offers, List<String> refusals) {
        RouteBoard board = ctx.world().routeBoard();
        Set<Long> unavailable = new TreeSet<>(board.busyPlows());
        unavailable.addAll(failedPlows);
        AwardPolicy.Selection sel = AwardPolicy.choose(pkg.packageId(), revision, offers, unavailable);
        String others = refusals.isEmpty() && sel.discarded().isEmpty() ? ""
                : " (" + String.join("; ", concat(refusals, sel.discarded())) + ")";
        if (sel.winner() == null) {
            decision("no feasible bid for " + shortId(pkg.packageId()) + others
                    + " → queued until a plow becomes available");
            return null;
        }
        boolean higherOpen = board.openPackages().stream().anyMatch(p -> p.priority() < pkg.priority());
        try {
            Assignment a = board.award(pkg.packageId(), revision, sel.winner().plowId(), tick());
            if (higherOpen) {
                ctx.stats().awardOrderViolation();
            }
            awardTick.put(a.assignmentId(), tick());
            ctx.stats().awarded();
            record("AWARD", "assignmentId=" + a.assignmentId() + ";packageId=" + a.packageId() + ";plowId="
                    + a.plowId() + ";tick=" + tick() + ";revision=" + revision + ";costM=" + sel.winner().costM());
            if (status == EventStatus.ALLOCATING || status == EventStatus.RECONCILING) {
                setStatus(EventStatus.EXECUTING);
            }
            decision(String.format("awarded %s to plow-%d as %s: lowest bid %.0f m of %d%s%s",
                    shortId(pkg.packageId()), a.plowId(), a.assignmentId(), sel.winner().costM(), offers.size(),
                    sel.tieBroken() ? ", tie broken by plow ID" : "", others));
            updateRecovery(tick(), pkg);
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
        if (auctionInProgress == null) {
            busy("auction", false);
        }
    }

    @Override
    public void packageResult(Assignment award, boolean success, String reason, FailureDetail detail) {
        RouteBoard board = ctx.world().routeBoard();
        Assignment before = board.assignment(award.assignmentId());
        if (before != null && before.status() == Assignment.Status.REVOKED) {
            decision(String.format("plow-%d confirmed the stop of revoked %s; it returns to the depot",
                    award.plowId(), award.assignmentId()));
            return;
        }
        Assignment ended = board.finish(award.assignmentId(), success, tick());
        record("PACKAGE_END", "assignmentId=" + award.assignmentId() + ";packageId=" + award.packageId()
                + ";plowId=" + award.plowId() + ";outcome=" + ended.status() + ";tick=" + tick());
        RoutePackage finished = board.pkg(award.packageId());
        if (success && finished != null && board.active().stream().map(x -> board.pkg(x.packageId()))
                .anyMatch(p -> p != null && p.priority() < finished.priority())) {
            ctx.stats().completedBeforeHigherClass();
        }
        if (success) {
            decision(String.format("plow-%d completed %s (%s) in %d ticks; %d/%d passes done overall",
                    award.plowId(), shortId(award.packageId()), award.assignmentId(),
                    tick() - awardTick.getOrDefault(award.assignmentId(), tick()),
                    ctx.world().ledger().completedCount(), ctx.world().ledger().size()));
            availabilityChanged = true;
            showState();
            return;
        }
        String code = detail == null ? "FAILURE" : detail.getCode();
        if ("BREAKDOWN".equals(code)) {
            failedPlows.add(award.plowId());
        }
        Set<String> released = unfinishedOf(award.packageId());
        RunStats.Disruption d = ctx.stats().disruption(code.toLowerCase() + "-" + award.assignmentId(), code, tick());
        d.affectedDemandIds.addAll(released);
        pendingRepairs.add(new Repair("FAILURE", -1, null, d, released));
        decision(String.format("plow-%d failed %s (%s): %s → %d unfinished pass(es) released for repair "
                        + "(World receipts stay authoritative)", ended.plowId(), shortId(award.packageId()),
                award.assignmentId(), reason, released.size()));
        availabilityChanged = true;
        showState();
    }

    /** Unfinished demand of a package according to World receipts (not the holder's list). */
    private Set<String> unfinishedOf(String packageId) {
        RoutePackage p = ctx.world().routeBoard().pkg(packageId);
        Set<String> out = new TreeSet<>();
        if (p != null) {
            for (RouteStep s : p.steps()) {
                if (s.demandId() != null && !ctx.world().ledger().isDone(s.demandId())) {
                    out.add(s.demandId());
                }
            }
        }
        return out;
    }

    // ---- UC-O3: review hazards ----------------------------------------------------------------

    @Override
    public ACLMessage review(ACLMessage propose) {
        ACLMessage reply = propose.createReply();
        PublishAssessment pa;
        try {
            ContentElement ce = extract(propose);
            if (!(ce instanceof Action a) || !(a.getAction() instanceof PublishAssessment p)) {
                throw new IllegalArgumentException("expected (action … (PublishAssessment …))");
            }
            pa = p;
        } catch (Exception e) {
            reply.setPerformative(ACLMessage.NOT_UNDERSTOOD);
            reply.setContent("cannot decode PublishAssessment: " + e.getMessage());
            return reply;
        }
        List<String> problems = ContentChecks.check(pa, ctx.world().network());
        if (!problems.isEmpty()) {
            reply.setPerformative(ACLMessage.NOT_UNDERSTOOD);
            reply.setContent(String.join("; ", problems));
            decision("assessment of " + pa.getHazardId() + " not understood: " + problems);
            return reply;
        }
        HazardCategory category = HazardCategory.valueOf(pa.getCategory());
        int tick = tick();
        HazardAuthority.Decision d;
        List<String> effects = new ArrayList<>();
        if ("RESOLVE".equals(pa.getSuggestedEffect())) {
            d = authority.resolve(pa.getHazardId(), "official clearance reported by the feed", tick);
            if (d != null && d.changed()) {
                effects.addAll(endOverrides(pa.getHazardId(), tick));
                Set<String> unblocked = new TreeSet<>();
                ctx.world().ledger().outstandingOn(pa.getEdgeId()).forEach(x -> unblocked.add(x.demandId()));
                RunStats.Disruption dis = ctx.stats().disruption("unblock-" + pa.getHazardId(), "UNBLOCK", tick);
                if (!ctx.world().blockedEdges().contains(pa.getEdgeId())) {
                    dis.affectedDemandIds.addAll(unblocked);
                    deferredKnown.removeAll(unblocked);
                }
                pendingRepairs.add(new Repair("UNBLOCK", pa.getEdgeId(), pa.getHazardId(), dis, unblocked));
            }
        } else {
            d = authority.review(new HazardAuthority.Assessment(pa.getHazardId(), pa.getEvidenceRevision(),
                    pa.getEdgeId(), category, Severity.valueOf(pa.getSeverity()), pa.getConfidence(),
                    pa.getSuggestedEffect(), pa.getEvidenceIds()), tick);
            if (d.changed() && d.outcome() == HazardStatus.VERIFIED) {
                effects.addAll(applyEffect(d, pa, category, tick));
            } else if (!d.changed()) {
                effects.addAll(overridesOfHazard.getOrDefault(pa.getHazardId(), List.of()));
            }
        }
        if (d == null) {
            reply.setPerformative(ACLMessage.REJECT_PROPOSAL);
            reply.setContent("unknown hazard " + pa.getHazardId());
            return reply;
        }
        ctx.world().hazards().writeStatus(d.hazardId(), d.outcome(), d.decisionId() + ": " + d.reason());
        if (d.changed()) {
            record("HAZARD_DECISION", "decisionId=" + d.decisionId() + ";hazardId=" + d.hazardId() + ";revision="
                    + d.evidenceRevision() + ";status=" + d.outcome() + ";edgeId=" + pa.getEdgeId() + ";category="
                    + category + ";tick=" + tick);
            decision(String.format("%s: %s %s on edge %d → %s (%s)%s", d.decisionId(), d.hazardId(), category,
                    pa.getEdgeId(), d.outcome(), d.reason(), effects.isEmpty() ? "" : "; effects " + effects));
        } else {
            decision(String.format("%s replayed for %s rev %d: %s stands, no new effect", d.decisionId(),
                    d.hazardId(), pa.getEvidenceRevision(), d.outcome()));
        }
        HazardDecision hd = stamp(new HazardDecision(), eventId, d.evidenceRevision());
        hd.setDecisionId(d.decisionId());
        hd.setHazardId(d.hazardId());
        hd.setEvidenceRevision(d.evidenceRevision());
        hd.setStatus(d.outcome().name());
        hd.setReason(d.reason());
        hd.setDecisionTick(d.tick());
        hd.setEffectIds(effects);
        boolean accepted = d.outcome() == HazardStatus.VERIFIED || d.outcome() == HazardStatus.RESOLVED;
        reply.setPerformative(accepted ? ACLMessage.ACCEPT_PROPOSAL : ACLMessage.REJECT_PROPOSAL);
        fill(reply, new HazardDecisionRecorded(hd));
        showState();
        return reply;
    }

    /** Applies a verified decision's effect once (keyed by decision id). */
    private List<String> applyEffect(HazardAuthority.Decision d, PublishAssessment pa, HazardCategory category,
                                     int tick) {
        World w = ctx.world();
        List<String> effects = new ArrayList<>();
        long edge = pa.getEdgeId();
        RunStats.Disruption dis = ctx.stats().disruption(d.hazardId(), category.name(), tick);
        if (category.blocksEdge()) {
            EdgeOverride o = new EdgeOverride("ovr-" + d.decisionId() + "-block", d.decisionId(), d.hazardId(), edge,
                    OverrideKind.BLOCK, tick, null);
            if (w.applyOverride(o)) {
                effects.add(o.overrideId());
                record("OVERRIDE", "overrideId=" + o.overrideId() + ";hazardId=" + d.hazardId() + ";edgeId=" + edge
                        + ";kind=BLOCK;action=APPLY;tick=" + tick);
            }
            pendingRepairs.add(new Repair("BLOCK", edge, d.hazardId(), dis, new TreeSet<>()));
        } else {
            EdgeOverride o = new EdgeOverride("ovr-" + d.decisionId() + "-p1", d.decisionId(), d.hazardId(), edge,
                    OverrideKind.PRIORITY_ONE, tick, null);
            Set<String> released = new TreeSet<>();
            if (w.applyOverride(o)) {
                effects.add(o.overrideId());
                record("OVERRIDE", "overrideId=" + o.overrideId() + ";hazardId=" + d.hazardId() + ";edgeId=" + edge
                        + ";kind=PRIORITY_ONE;action=APPLY;tick=" + tick);
            }
            ServiceDemand ice = w.ledger().createIceDemand(edge, d.hazardId(), w.generation(edge), tick);
            if (ice != null) {
                effects.add(ice.demandId());
                released.add(ice.demandId());
                record("DEMAND", "demandId=" + ice.demandId() + ";edgeId=" + edge + ";generation=" + ice.generation()
                        + ";priority=1;cause=ice;hazardId=" + d.hazardId());
            }
            List<String> promoted = w.ledger().promote(edge, tick, d.hazardId());
            for (String id : promoted) {
                record("PROMOTION", "demandId=" + id + ";edgeId=" + edge + ";toPriority=1;hazardId=" + d.hazardId()
                        + ";tick=" + tick);
            }
            released.addAll(promoted);
            dis.affectedDemandIds.addAll(released);
            pendingRepairs.add(new Repair("ICE", edge, d.hazardId(), dis, released));
        }
        overridesOfHazard.computeIfAbsent(d.hazardId(), k -> new ArrayList<>()).addAll(
                effects.stream().filter(e -> e.startsWith("ovr-")).toList());
        return effects;
    }

    private List<String> endOverrides(String hazardId, int tick) {
        List<String> ended = new ArrayList<>();
        for (String id : overridesOfHazard.getOrDefault(hazardId, List.of())) {
            if (ctx.world().endOverride(id, tick)) {
                ended.add(id);
                record("OVERRIDE", "overrideId=" + id + ";hazardId=" + hazardId + ";action=END;tick=" + tick);
            }
        }
        return ended;
    }

    // ---- operator directives -------------------------------------------------------------------

    @Override
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        DirectiveKind kind;
        try {
            kind = DirectiveKind.valueOf(d.getKind());
        } catch (IllegalArgumentException e) {
            return DirectiveOutcome.refused("unknown directive " + d.getKind());
        }
        int tick = tick();
        DirectiveOutcome out = switch (kind) {
            case CLOSE_STREET -> closeStreet(d, tick);
            case REOPEN_STREET -> reopenStreet(d, tick);
            case PRIORITIZE_STREET -> prioritizeStreet(d, tick);
            case SET_POLICY -> setPolicy(d.getValue(), tick);
            case REPLAN_NOW -> replanNow();
            case SET_REPLAN_INTERVAL -> {
                if (d.getTicks() < 1 || d.getTicks() > 500) {
                    yield DirectiveOutcome.refused("interval must be 1..500 ticks");
                }
                int before = replanInterval;
                replanInterval = d.getTicks();
                yield DirectiveOutcome.applied("routine re-plans at most every " + replanInterval + " tick(s) (was "
                        + before + ")");
            }
            case SET_VERIFY_THRESHOLD -> {
                if (d.getAmount() <= 0 || d.getAmount() > 1) {
                    yield DirectiveOutcome.refused("threshold must be in (0, 1]");
                }
                double before = authority.verifyThreshold();
                authority.setVerifyThreshold(d.getAmount());
                yield DirectiveOutcome.applied(String.format(java.util.Locale.ROOT,
                        "hazards are verified at confidence ≥ %.2f (was %.2f)", d.getAmount(), before));
            }
            default -> super.onDirective(d);
        };
        showState();
        return out;
    }

    /** The edge and, for a two-way street, its twin. */
    private List<Long> streetOf(long edgeId) {
        DirectedEdge e = ctx.world().network().edge(edgeId);
        if (e == null) {
            return List.of();
        }
        List<Long> l = new ArrayList<>(List.of(edgeId));
        if (e.twinEdgeId() != null && ctx.world().network().edge(e.twinEdgeId()) != null) {
            l.add(e.twinEdgeId());
        }
        return l;
    }

    private DirectiveOutcome closeStreet(OperatorDirective d, int tick) {
        List<Long> street = streetOf(d.getEdgeId());
        if (street.isEmpty()) {
            return DirectiveOutcome.refused("no edge " + d.getEdgeId());
        }
        String key = "operator-" + d.getDirectiveId();
        List<String> applied = new ArrayList<>();
        for (long e : street) {
            if (operatorClosures.containsKey(e)) {
                continue;
            }
            EdgeOverride o = new EdgeOverride("ovr-" + d.getDirectiveId() + "-block-" + e, d.getDirectiveId(), key, e,
                    OverrideKind.BLOCK, tick, null);
            if (ctx.world().applyOverride(o)) {
                applied.add(o.overrideId());
                operatorClosures.put(e, key);
                overridesOfHazard.computeIfAbsent(key, k -> new ArrayList<>()).add(o.overrideId());
                record("OVERRIDE", "overrideId=" + o.overrideId() + ";hazardId=" + key + ";edgeId=" + e
                        + ";kind=BLOCK;action=APPLY;tick=" + tick);
                RunStats.Disruption dis = ctx.stats().disruption("closure-" + d.getDirectiveId() + "-e" + e, "CLOSURE", tick);
                pendingRepairs.add(new Repair("BLOCK", e, key, dis, new TreeSet<>()));
            }
        }
        if (applied.isEmpty()) {
            return DirectiveOutcome.refused("edge " + d.getEdgeId() + " is already closed by the operator");
        }
        return DirectiveOutcome.applied("closed edge(s) " + street + " (" + String.join(", ", applied) + ")"
                + (status == EventStatus.CLOSED || status == EventStatus.INCOMPLETE || eventId == null
                ? "" : " → affected routes are repaired in this tick's REPAIR phase"));
    }

    private DirectiveOutcome reopenStreet(OperatorDirective d, int tick) {
        List<Long> street = streetOf(d.getEdgeId()).stream().filter(operatorClosures::containsKey).toList();
        if (street.isEmpty()) {
            return DirectiveOutcome.refused("edge " + d.getEdgeId() + " is not closed by the operator"
                    + (ctx.world().blockedEdges().contains(d.getEdgeId())
                    ? " (a verified hazard blocks it: clear its incident instead)" : ""));
        }
        List<String> ended = new ArrayList<>();
        for (long e : street) {
            String key = operatorClosures.remove(e);
            ended.addAll(endOverrides(key, tick));
            Set<String> unblocked = new TreeSet<>();
            ctx.world().ledger().outstandingOn(e).forEach(x -> unblocked.add(x.demandId()));
            RunStats.Disruption dis = ctx.stats().disruption("reopen-" + d.getDirectiveId() + "-e" + e, "UNBLOCK", tick);
            if (!ctx.world().blockedEdges().contains(e)) {
                dis.affectedDemandIds.addAll(unblocked);
                deferredKnown.removeAll(unblocked);
            }
            pendingRepairs.add(new Repair("UNBLOCK", e, key, dis, unblocked));
        }
        return DirectiveOutcome.applied("reopened edge(s) " + street + " (ended " + ended + ")"
                + (street.stream().anyMatch(ctx.world().blockedEdges()::contains)
                ? "; a verified hazard still blocks part of it" : "; deferred passes can be planned again"));
    }

    private DirectiveOutcome prioritizeStreet(OperatorDirective d, int tick) {
        List<Long> street = streetOf(d.getEdgeId());
        if (street.isEmpty()) {
            return DirectiveOutcome.refused("no edge " + d.getEdgeId());
        }
        String key = "operator-" + d.getDirectiveId();
        List<String> promotedAll = new ArrayList<>();
        int overrides = 0;
        for (long e : street) {
            if (operatorPriority.containsKey(e)) {
                continue;
            }
            EdgeOverride o = new EdgeOverride("ovr-" + d.getDirectiveId() + "-p1-" + e, d.getDirectiveId(), key, e,
                    OverrideKind.PRIORITY_ONE, tick, null);
            if (!ctx.world().applyOverride(o)) {
                continue;
            }
            overrides++;
            operatorPriority.put(e, key);
            overridesOfHazard.computeIfAbsent(key, k -> new ArrayList<>()).add(o.overrideId());
            record("OVERRIDE", "overrideId=" + o.overrideId() + ";hazardId=" + key + ";edgeId=" + e
                    + ";kind=PRIORITY_ONE;action=APPLY;tick=" + tick);
            List<String> promoted = ctx.world().ledger().promote(e, tick, key);
            for (String id : promoted) {
                record("PROMOTION", "demandId=" + id + ";edgeId=" + e + ";toPriority=1;hazardId=" + key + ";tick=" + tick);
            }
            promotedAll.addAll(promoted);
            if (!promoted.isEmpty()) {
                RunStats.Disruption dis = ctx.stats().disruption("priority-" + d.getDirectiveId() + "-e" + e, "PRIORITY", tick);
                dis.affectedDemandIds.addAll(promoted);
                pendingRepairs.add(new Repair("PRIORITY", e, key, dis, new TreeSet<>(promoted)));
            }
        }
        if (overrides == 0) {
            return DirectiveOutcome.refused("edge " + d.getEdgeId() + " is already priority 1 by operator request");
        }
        return DirectiveOutcome.applied("edge(s) " + street + " are class 1 for the rest of the event; "
                + promotedAll.size() + " unfinished pass(es) promoted" + (promotedAll.isEmpty() ? ""
                : " → packages holding them are repaired"));
    }

    private DirectiveOutcome setPolicy(String value, int tick) {
        boolean fixed;
        if ("fixed".equalsIgnoreCase(value)) {
            fixed = true;
        } else if ("adaptive".equalsIgnoreCase(value)) {
            fixed = false;
        } else {
            return DirectiveOutcome.refused("policy must be adaptive or fixed, not " + value);
        }
        if (fixed == fixedPolicy) {
            return DirectiveOutcome.refused("the policy is already " + value.toLowerCase());
        }
        fixedPolicy = fixed;
        ctx.stats().policy((fixed ? "fixed" : "adaptive") + " (switched by the operator at tick " + tick + ")");
        if (fixed) {
            return DirectiveOutcome.applied("fixed-assignment baseline from now on: awards are no longer revoked "
                    + "or reassigned");
        }
        int left = abandoned.size();
        abandoned.clear();
        if (eventId != null && status != EventStatus.CLOSED && status != EventStatus.INCOMPLETE) {
            needPlan = true;
            planCause = "policy switched to adaptive";
        }
        return DirectiveOutcome.applied("adaptive repair from now on" + (left == 0 ? ""
                : "; " + left + " pass(es) the baseline had left are planned again"));
    }

    private DirectiveOutcome replanNow() {
        if (eventId == null) {
            return DirectiveOutcome.refused("no snow event is open yet");
        }
        if (status == EventStatus.CLOSED || status == EventStatus.INCOMPLETE) {
            return DirectiveOutcome.refused("the event is already " + label(status));
        }
        needPlan = true;
        planCause = "operator request";
        return DirectiveOutcome.applied("a new plan revision over all unawarded work is requested in this tick's "
                + "ALLOCATE phase" + (pendingRequestId != null ? " (after " + pendingRequestId + " returns)" : ""));
    }

    // ---- REPAIR phase: the repair transaction (A2 §4.2) ------------------------------------------

    private void repair(int tick) {
        if (pendingRepairs.isEmpty() || eventId == null) {
            return;
        }
        if (status == EventStatus.CLOSED || status == EventStatus.INCOMPLETE) {
            decision("event " + eventId + " is " + label(status) + ": hazard effects are recorded but no repair runs");
            pendingRepairs.clear();
            return;
        }
        List<Repair> batch = new ArrayList<>(pendingRepairs);
        pendingRepairs.clear();
        RouteBoard board = ctx.world().routeBoard();
        List<String> summary = new ArrayList<>();
        for (Repair r : batch) {
            Set<String> released = new TreeSet<>(r.released());
            if (!fixedPolicy && (r.kind().equals("BLOCK") || r.kind().equals("ICE") || r.kind().equals("PRIORITY"))) {
                for (Assignment a : board.active()) {
                    if (affected(a, r)) {
                        board.revoke(a.assignmentId(), tick);
                        ctx.stats().revoked();
                        Set<String> unfinished = unfinishedOf(a.packageId());
                        released.addAll(unfinished);
                        record("REVOKE", "assignmentId=" + a.assignmentId() + ";packageId=" + a.packageId()
                                + ";plowId=" + a.plowId() + ";tick=" + tick + ";cause=" + r.disruption().id);
                        decision(String.format("revoked %s (%s, plow-%d) because of %s on edge %d: it stops at its "
                                        + "next edge boundary; %d unfinished pass(es) released",
                                a.assignmentId(), shortId(a.packageId()), a.plowId(), r.disruption().id, r.edgeId(),
                                unfinished.size()));
                    }
                }
            }
            Set<Long> blocked = ctx.world().blockedEdges();
            for (String id : released) {
                ServiceDemand d = ctx.world().ledger().demand(id);
                if (d != null && !blocked.contains(d.edgeId())) {
                    r.disruption().affectedDemandIds.add(id);
                }
            }
            if (fixedPolicy) {
                if (r.kind().equals("FAILURE") || r.kind().equals("ICE")) {
                    abandoned.addAll(released);
                }
                summary.add(r.disruption().id + ": " + released.size() + " pass(es) left with the original plan");
            } else {
                summary.add(r.disruption().id + ": " + released.size() + " pass(es) released");
            }
            record("DISRUPTION", "id=" + r.disruption().id + ";kind=" + r.disruption().kind + ";tick="
                    + r.disruption().tick + ";released=" + released.size());
        }
        if (fixedPolicy) {
            decision("baseline policy: no revocation or reassignment — " + String.join("; ", summary));
            if (batch.stream().anyMatch(r -> r.kind().equals("UNBLOCK"))) {
                needPlan = true;
                planCause = "block lifted: deferred work can be planned";
            }
            return;
        }
        setStatus(EventStatus.RECONCILING);
        needPlan = true;
        planCause = "repair after " + batch.stream().map(r -> r.disruption().id).collect(Collectors.joining(", "));
        decision("repair transaction at tick " + tick + ": " + String.join("; ", summary)
                + " → new plan revision over the residual demand");
    }

    /** Whether an active assignment must be revoked for this repair. */
    private boolean affected(Assignment a, Repair r) {
        RoutePackage p = ctx.world().routeBoard().pkg(a.packageId());
        if (p == null) {
            return false;
        }
        if (r.kind().equals("ICE") || r.kind().equals("PRIORITY")) {
            // A priority change invalidates packages holding promoted (or ice) work.
            return p.steps().stream().anyMatch(s -> s.demandId() != null && r.released().contains(s.demandId())
                    && !ctx.world().ledger().isDone(s.demandId()));
        }
        // BLOCK: only routes that still have to enter the blocked edge.
        PlowState ps = ctx.world().plowStates().get(a.plowId());
        int from = 0;
        if (ps != null && a.assignmentId().equals(ps.assignmentId())) {
            from = ps.stepIndex() + (ps.currentEdgeId() != null ? 1 : 0);
        }
        for (int i = from; i < p.steps().size(); i++) {
            if (p.steps().get(i).edgeId() == r.edgeId()) {
                return true;
            }
        }
        return false;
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
        if (!ContentChecks.check(sp).isEmpty()) {
            error("progress from " + m.getSender().getLocalName() + " rejected: " + ContentChecks.check(sp));
            return;
        }
        if (!reconciledReceipts.add(sp.getReceiptId())) {
            return; // duplicate report: idempotent
        }
        ServiceReceipt r = ctx.world().ledger().receipt(sp.getDemandId());
        Assignment holder = ctx.world().routeBoard().assignment(sp.getAssignmentId());
        if (r == null || !r.receiptId().equals(sp.getReceiptId()) || !r.assignmentId().equals(sp.getAssignmentId())
                || holder == null || !SnowVocabulary.plowName(holder.plowId()).equals(m.getSender().getLocalName())) {
            error("progress " + sp.getReceiptId() + " from " + m.getSender().getLocalName()
                    + " does not match the World receipt or its holder for " + sp.getDemandId());
            return;
        }
        showState();
    }

    private void reconcilePhase(TickNotice t) {
        int tick = t.tick();
        if (eventId == null) {
            if (t.last()) {
                decision("scenario ended; no event was opened");
                ctx.stats().event(null, "NO_EVENT");
            }
            return;
        }
        resolveTreatedIce(tick);
        for (int k = 1; k <= 3; k++) {
            int[] p = ctx.world().ledger().classProgress(k);
            if (p[1] > 0 && p[0] == p[1]) {
                if (classComplete.add(k)) {
                    ctx.stats().classComplete(k, tick);
                    decision(String.format("all %d class-%d passes complete at tick %d (%s)", p[1], k, tick,
                            ctx.clock() == null ? "" : ctx.clock().clockText(tick)));
                }
            } else {
                classComplete.remove(k); // new snow or ice reopened the class
            }
        }
        updateRecovery(tick, null);
        checkClosure(tick);
        if (t.last()) {
            horizonReached(tick);
            runOver = true; // DF changes during shutdown are not fleet changes
        }
        showState();
    }

    /** Ice is resolved once its added pass is complete; the priority override then ends. */
    private void resolveTreatedIce(int tick) {
        for (String h : authority.verified()) {
            if (authority.category(h) != HazardCategory.ICE) {
                continue;
            }
            String ice = ctx.world().ledger().iceDemandOf(h);
            if (ice != null && ctx.world().ledger().isDone(ice)) {
                HazardAuthority.Decision d = authority.resolve(h, "its ice pass " + ice + " is complete", tick);
                List<String> ended = endOverrides(h, tick);
                ctx.world().hazards().writeStatus(h, HazardStatus.RESOLVED, d.decisionId() + ": " + d.reason());
                record("HAZARD_DECISION", "decisionId=" + d.decisionId() + ";hazardId=" + h + ";status=RESOLVED;tick="
                        + tick);
                decision(String.format("%s: %s RESOLVED (%s); ended %s", d.decisionId(), h, d.reason(), ended));
            }
        }
    }

    /** R_j: first and last replacement award covering the work a disruption released (eq. 10). */
    private void updateRecovery(int tick, RoutePackage awarded) {
        RouteBoard board = ctx.world().routeBoard();
        Set<String> active = board.demandIdsOf(RouteBoard.PackageStatus.AWARDED);
        Set<Long> blocked = ctx.world().blockedEdges();
        for (RunStats.Disruption d : ctx.stats().disruptions()) {
            if (d.lastReplacementAwardTick != null || d.affectedDemandIds.isEmpty() || tick < d.tick) {
                continue;
            }
            if (awarded != null && d.firstReplacementAwardTick == null && awarded.steps().stream()
                    .anyMatch(s -> s.demandId() != null && d.affectedDemandIds.contains(s.demandId()))) {
                d.firstReplacementAwardTick = tick;
            }
            boolean covered = true;
            for (String id : d.affectedDemandIds) {
                ServiceDemand dem = ctx.world().ledger().demand(id);
                boolean ok = ctx.world().ledger().isDone(id) || active.contains(id)
                        || (dem != null && blocked.contains(dem.edgeId()));
                if (!ok) {
                    covered = false;
                    break;
                }
            }
            if (covered && d.firstReplacementAwardTick != null) {
                d.lastReplacementAwardTick = tick;
                record("RECOVERY", "id=" + d.id + ";firstAwardTick=" + d.firstReplacementAwardTick
                        + ";lastAwardTick=" + tick + ";R=" + (tick - d.tick));
                decision(String.format("recovery of %s complete: all %d released pass(es) re-awarded (R = %d ticks, "
                        + "first replacement after %d)", d.id, d.affectedDemandIds.size(), tick - d.tick,
                        d.firstReplacementAwardTick - d.tick));
            }
        }
    }

    /** Guarded closure, equation (1), once the storm is over. */
    private void checkClosure(int tick) {
        if (status != EventStatus.EXECUTING && status != EventStatus.ALLOCATING && status != EventStatus.RECONCILING) {
            return;
        }
        int quiet = ctx.config().getInt("event.closeAfterQuietTicks");
        boolean stormOver = scenarioEnded || tick - ctx.world().lastSnowTick() >= quiet;
        RouteBoard board = ctx.world().routeBoard();
        if (ctx.world().ledger().outstanding().isEmpty() && board.activeCount() == 0 && pendingRequestId == null
                && pendingRepairs.isEmpty() && auctionInProgress == null && stormOver) {
            setStatus(EventStatus.CLOSED);
            ctx.world().ledger().close();
            closedTick = tick;
            ctx.stats().closed(tick);
            record("EVENT", "eventId=" + eventId + ";status=CLOSED;tick=" + tick);
            decision(String.format("all %d passes complete, every package ended at the depot and no snow for %d "
                    + "ticks → %s CLOSED at tick %d", ctx.world().ledger().size(), quiet, eventId, tick));
        }
    }

    private void horizonReached(int tick) {
        if (status == EventStatus.CLOSED) {
            decision("scenario ended; " + eventId + " was closed at tick " + closedTick);
            return;
        }
        List<ServiceDemand> outstanding = ctx.world().ledger().outstanding();
        Set<Long> blocked = ctx.world().blockedEdges();
        Set<String> active = ctx.world().routeBoard().demandIdsOf(RouteBoard.PackageStatus.AWARDED);
        Map<String, Integer> causes = new TreeMap<>();
        for (ServiceDemand d : outstanding) {
            String c = blocked.contains(d.edgeId()) ? "blocked edge"
                    : abandoned.contains(d.demandId()) || (fixedPolicy && d.causeHazardId() != null) ? "not reassigned (baseline)"
                    : active.contains(d.demandId()) ? "in an active package"
                    : "unassigned";
            causes.merge(c, 1, Integer::sum);
        }
        String causeText = causes.entrySet().stream().map(e -> e.getValue() + " " + e.getKey())
                .collect(Collectors.joining(", "));
        long driving = ctx.world().routeBoard().activeCount();
        if (outstanding.isEmpty() && driving > 0) {
            causeText = "every pass done; " + driving + " package(s) still returning to the depot";
        } else if (outstanding.isEmpty() && ctx.world().lastSnowTick() > tick - ctx.config().getInt("event.closeAfterQuietTicks")) {
            causeText = "every pass done; storm not over";
        }
        ctx.stats().outstandingCauses(causeText);
        setStatus(EventStatus.INCOMPLETE);
        ctx.world().ledger().close();
        record("EVENT", "eventId=" + eventId + ";status=INCOMPLETE;tick=" + tick + ";outstanding=" + outstanding.size());
        decision(String.format("scenario horizon reached → %s INCOMPLETE: %d of %d passes outstanding (%s)",
                eventId, outstanding.size(), ctx.world().ledger().size(), causeText.isEmpty() ? "none" : causeText));
    }

    // ---- FR14: Plow membership through a DF subscription -----------------------------------------

    /** Subscribes to DF registrations of the plowing service; adds and removes bidders. */
    private final class PlowDirectory extends SubscriptionInitiator {
        private boolean initial = true;

        PlowDirectory() {
            super(OrchestratorAgent.this, DFService.createSubscriptionMessage(OrchestratorAgent.this,
                    OrchestratorAgent.this.getDefaultDF(), template(), null));
        }

        private static DFAgentDescription template() {
            DFAgentDescription t = new DFAgentDescription();
            ServiceDescription sd = new ServiceDescription();
            sd.setType(SnowVocabulary.SERVICE_PLOWING);
            t.addServices(sd);
            return t;
        }

        @Override
        protected void handleInform(ACLMessage inform) {
            if (runOver) {
                return;
            }
            try {
                DFAgentDescription[] found = DFService.decodeNotification(inform.getContent());
                for (DFAgentDescription d : found) {
                    long id = plowIdOf(d);
                    if (id < 0) {
                        continue;
                    }
                    boolean registered = d.getAllServices().hasNext();
                    if (registered && !plows.containsKey(id)) {
                        plows.put(id, d.getName());
                        if (!initial) {
                            decision("plow-" + id + " joined the fleet (DF registration)");
                            record("MEMBERSHIP", "plowId=" + id + ";action=JOIN;tick=" + tick());
                        }
                        availabilityChanged = true;
                    } else if (!registered && plows.remove(id) != null) {
                        decision("plow-" + id + " left the fleet (DF deregistration); its unfinished work, if any, "
                                + "is preserved for re-planning");
                        record("MEMBERSHIP", "plowId=" + id + ";action=LEAVE;tick=" + tick());
                    }
                }
                if (initial) {
                    initial = false;
                    decision("discovered " + plows.size() + " plow(s): " + plows.values().stream()
                            .map(AID::getLocalName).collect(Collectors.joining(", ")));
                    ctx.markReady("plow-directory");
                }
            } catch (Exception e) {
                error("cannot decode DF notification: " + e.getMessage());
            }
        }

        private long plowIdOf(DFAgentDescription d) {
            for (Iterator<?> it = d.getAllServices(); it.hasNext(); ) {
                ServiceDescription sd = (ServiceDescription) it.next();
                for (Iterator<?> p = sd.getAllProperties(); p.hasNext(); ) {
                    Property prop = (Property) p.next();
                    if ("plowId".equals(prop.getName())) {
                        return Long.parseLong(String.valueOf(prop.getValue()));
                    }
                }
            }
            String n = d.getName().getLocalName();
            return n.startsWith(SnowVocabulary.PLOW_PREFIX) ? Long.parseLong(n.substring(SnowVocabulary.PLOW_PREFIX.length())) : -1;
        }
    }

    // ---- presentation -------------------------------------------------------------------------

    private void showState() {
        if (eventId == null) {
            state(String.format("Monitoring · forecast %.1f cm", lastForecast));
            publishProperties();
            return;
        }
        int total = ctx.world().ledger().size();
        int done = ctx.world().ledger().completedCount();
        RouteBoard board = ctx.world().routeBoard();
        String awards = board.planId() == null ? "" : String.format(" · %d active, %d queued",
                board.activeCount(), board.openPackages().size());
        long hazards = authority.verified().size();
        state(String.format("%s · %s · %d/%d passes%s%s", label(status), eventId, done, total,
                status == EventStatus.CLOSED ? "" : awards, hazards > 0 ? " · " + hazards + " hazard(s)" : ""));
        publishProperties();
    }

    /** Parameters and figures shown in the GUI's agent inspector. */
    private void publishProperties() {
        property("Allocation policy", fixedPolicy ? "fixed assignments (baseline)" : "adaptive repair");
        property("Re-plan interval", replanInterval + " tick(s)");
        property("Verification threshold", String.format(java.util.Locale.ROOT, "confidence ≥ %.2f",
                authority.verifyThreshold()));
        property("Snow event", eventId == null ? String.format(java.util.Locale.ROOT, "not open (forecast %.1f cm)",
                lastForecast) : eventId + " · " + label(status));
        property("Passes done", ctx.world().ledger().completedCount() + " / " + ctx.world().ledger().size());
        property("Plan revision", planRevision == 0 ? "none yet" : "r" + planRevision);
        property("Plows in directory", plows.size() + (failedPlows.isEmpty() ? "" : " (" + failedPlows.size()
                + " failed)"));
        property("Verified hazards", authority.verified().size());
        property("Closed by operator", operatorClosures.isEmpty() ? "none" : "edges " + operatorClosures.keySet());
        property("Priority 1 by operator", operatorPriority.isEmpty() ? "none" : "edges " + operatorPriority.keySet());
    }

    private static String label(EventStatus s) {
        return s.name().charAt(0) + s.name().substring(1).toLowerCase();
    }

    private static String shortId(String packageId) {
        return PlowAgent.shortId(packageId);
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    public String eventId() {
        return eventId;
    }
}
