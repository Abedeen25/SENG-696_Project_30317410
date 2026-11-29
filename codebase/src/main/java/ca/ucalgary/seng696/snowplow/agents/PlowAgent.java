package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.behaviours.PackageBidResponder;
import ca.ucalgary.seng696.snowplow.behaviours.PlowExecutionFSM;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.execution.PlowMachine;
import ca.ucalgary.seng696.snowplow.execution.RouteExecution;
import ca.ucalgary.seng696.snowplow.ontology.AtNode;
import ca.ucalgary.seng696.snowplow.ontology.Bid;
import ca.ucalgary.seng696.snowplow.ontology.BidOffered;
import ca.ucalgary.seng696.snowplow.ontology.ExecutePackage;
import ca.ucalgary.seng696.snowplow.ontology.FailureDetail;
import ca.ucalgary.seng696.snowplow.ontology.FailureReported;
import ca.ucalgary.seng696.snowplow.ontology.HazardObservation;
import ca.ucalgary.seng696.snowplow.ontology.ObservationRecorded;
import ca.ucalgary.seng696.snowplow.ontology.OnEdge;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.Position;
import ca.ucalgary.seng696.snowplow.ontology.ProgressRecorded;
import ca.ucalgary.seng696.snowplow.ontology.ServiceProgress;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.planning.ShortestPaths;
import ca.ucalgary.seng696.snowplow.simulation.Phase;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.ContentElementList;
import jade.content.onto.basic.Action;
import jade.content.onto.basic.Done;
import jade.core.AID;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.Property;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * PlowOperator (A2 &sect;6, UC-P1..P3): one truck and its driver. Private knowledge: position,
 * remaining salt, current step, residual travel time, assignment and status.
 *
 * <ul>
 *   <li>UC-P1: honest bids (deadhead distance to the first pass, plus a refill penalty when salt
 *       is short); refusals when failed, busy, returning, stale or infeasible.</li>
 *   <li>UC-P2: tick-driven execution ({@link PlowMachine} in a {@link PlowExecutionFSM}) in the
 *       MOVE phase: entry guard before every edge (assignment still active, edge not blocked),
 *       atomic receipt per completed pass, salt accounting, refill at the depot, a progress
 *       message per pass, the Contract Net's final Done after the depot return.</li>
 *   <li>Repair: a revoked or blocked package stops at the next edge boundary, reports FAILURE
 *       with the unfinished demand, and the Plow drives a validated path back to the depot.</li>
 *   <li>UC-P3: senses scripted conditions on each edge it enters and reports each occurrence
 *       once to the Hazard Monitor; a breakdown freezes it and fails its package.</li>
 *   <li>FR14: a Plow leaving the fleet deregisters from the DF and fails its package.</li>
 * </ul>
 */
public class PlowAgent extends SnowAgent implements PackageBidResponder.Bidder, PlowMachine.Listener {

    private final long plowId;
    private PlowMachine machine;
    private PlowExecutionFSM fsm;
    private PackageBidResponder.Result session;
    private AID orchestrator;
    private AID monitor;
    private String eventId;
    private final Set<String> reported = new HashSet<>();
    private boolean standby;
    private int observations;

    public PlowAgent(RunContext ctx, long plowId) {
        super(ctx);
        this.plowId = plowId;
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_PLOWING;
    }

    @Override
    protected void describeService(ServiceDescription sd) {
        sd.addProperties(new Property("plowId", Long.toString(plowId)));
    }

    @Override
    protected void onSetup() {
        FleetConfig fleet = ctx.inputs().fleet();
        machine = new PlowMachine(plowId, ctx.world().network(), fleet.capacityKg(), fleet.refillSeconds(),
                fleet.travelSpeedMps(), fleet.serviceSpeedMps(), this);
        fsm = new PlowExecutionFSM(this, machine, this::changed, () -> busy("move", false));
        addBehaviour(fsm);
        addBehaviour(new PackageBidResponder(this, this));
        changed();
    }

    @Override
    protected void onTick(TickNotice t) {
        if (t.is(Phase.WEATHER)) {
            if (t.leavePlowIds().contains(plowId)) {
                leaveFleet(t.tick());
            } else if (t.breakdownPlowIds().contains(plowId) && machine.status() != PlowStatus.FAILED) {
                machine.breakdown(t.tick());
                fsm.wake();
                changed();
            }
        } else if (t.is(Phase.MOVE)) {
            if (machine.tick(t.tick(), t.tickSeconds())) {
                busy("move", true);
                fsm.wake();
            }
        }
    }

    private void leaveFleet(int tick) {
        if (machine.status() == PlowStatus.LEFT) {
            return;
        }
        machine.leave(tick);
        fsm.wake();
        try {
            DFService.deregister(this);
        } catch (FIPAException e) {
            error("DF deregistration failed: " + e.getMessage());
        }
        decision("left the fleet at tick " + tick + " (deregistered from the DF)");
        changed();
    }

    // ---- operator directives -----------------------------------------------------------------

    @Override
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        DirectiveKind kind;
        try {
            kind = DirectiveKind.valueOf(d.getKind());
        } catch (IllegalArgumentException e) {
            return DirectiveOutcome.refused("unknown directive " + d.getKind());
        }
        int tick = tick();
        PlowStatus st = machine.status();
        DirectiveOutcome out = switch (kind) {
            case BREAKDOWN -> {
                if (st == PlowStatus.FAILED || st == PlowStatus.LEFT) {
                    yield DirectiveOutcome.refused("plow-" + plowId + " has already " + (st == PlowStatus.FAILED
                            ? "failed" : "left the fleet"));
                }
                String held = machine.award() == null ? null : shortId(machine.award().pkg().packageId());
                machine.breakdown(tick);
                fsm.wake();
                yield DirectiveOutcome.applied("broke down" + (held == null ? " (no package held)"
                        : "; " + held + " fails and its unfinished passes are released"));
            }
            case REPAIR -> {
                if (st != PlowStatus.FAILED) {
                    yield DirectiveOutcome.refused("plow-" + plowId + " has not failed (" + st.name().toLowerCase() + ")");
                }
                machine.repair(tick);
                fsm.wake();
                yield DirectiveOutcome.applied("repaired: towed to the depot, salt refilled, available for packages");
            }
            case LEAVE_FLEET -> {
                if (st == PlowStatus.LEFT) {
                    yield DirectiveOutcome.refused("plow-" + plowId + " has already left the fleet");
                }
                leaveFleet(tick);
                yield DirectiveOutcome.applied("left the fleet (deregistered from the DF)");
            }
            case STANDBY -> {
                boolean on = "on".equalsIgnoreCase(d.getValue()) || "true".equalsIgnoreCase(d.getValue());
                if (on == standby) {
                    yield DirectiveOutcome.refused("standby is already " + (on ? "on" : "off"));
                }
                standby = on;
                yield DirectiveOutcome.applied(on ? "on standby: refuses new packages"
                        + (machine.award() != null ? " after finishing " + shortId(machine.award().pkg().packageId()) : "")
                        : "back from standby: bids on packages again");
            }
            case SET_SPEED -> {
                if (d.getAmount() < 0.2 || d.getAmount() > 2.0) {
                    yield DirectiveOutcome.refused("speed factor must be between 0.2 and 2.0");
                }
                double before = machine.speedFactor();
                machine.setSpeedFactor(d.getAmount());
                FleetConfig f = ctx.inputs().fleet();
                yield DirectiveOutcome.applied(String.format(java.util.Locale.ROOT,
                        "speed ×%.2f (was ×%.2f): %.0f km/h driving, %.0f km/h plowing", d.getAmount(), before,
                        f.travelSpeedMps() * d.getAmount() * 3.6, f.serviceSpeedMps() * d.getAmount() * 3.6));
            }
            default -> super.onDirective(d);
        };
        changed();
        return out;
    }

    // ---- UC-P1: bid ------------------------------------------------------------------------

    @Override
    public ACLMessage onCfp(ACLMessage cfp) {
        ExecutePackage ep;
        try {
            ep = decodeAction(cfp);
        } catch (Exception e) {
            ACLMessage nu = cfp.createReply();
            nu.setPerformative(ACLMessage.NOT_UNDERSTOOD);
            nu.setContent("cannot decode ExecutePackage: " + e.getMessage());
            return nu;
        }
        orchestrator = cfp.getSender();
        eventId = ep.getEventId();
        String pkg = shortId(ep.getPackageId());
        RouteBoard board = ctx.world().routeBoard();
        String refuse = null;
        PlowStatus st = machine.status();
        if (st == PlowStatus.FAILED || st == PlowStatus.LEFT) {
            refuse = st == PlowStatus.FAILED ? "failed" : "left the fleet";
        } else if (standby) {
            refuse = "on standby (operator)";
        } else if (machine.award() != null || board.activeForPlow(plowId).isPresent()) {
            String held = machine.award() != null ? machine.award().pkg().packageId()
                    : board.activeForPlow(plowId).get().packageId();
            refuse = "busy with " + shortId(held);
        } else if (st == PlowStatus.RETURNING || !machine.atDepot()) {
            refuse = "busy: returning to the depot";
        } else if (board.status(ep.getPackageId()) != RouteBoard.PackageStatus.OPEN
                || board.revisionOf(ep.getPackageId()) != ep.getPlanRevision()) {
            refuse = "stale plan revision " + ep.getPlanRevision();
        } else if (ep.getSaltRequiredKg() > machine.capacityKg() + 1e-9) {
            refuse = "needs more salt than one load";
        }
        Double distance = null;
        if (refuse == null) {
            distance = deadheadTo(ep);
            if (distance == null) {
                refuse = "first service edge unreachable";
            }
        }
        ACLMessage reply = cfp.createReply();
        if (refuse != null) {
            reply.setPerformative(ACLMessage.REFUSE);
            reply.setContent(refuse);
            if (!refuse.startsWith("busy")) { // busy refusals are summarized by the Orchestrator
                decision("refused " + pkg + ": " + refuse);
            }
            return reply;
        }
        boolean refill = machine.saltKg() + 1e-9 < ep.getSaltRequiredKg();
        double cost = distance + (refill ? ctx.config().getDouble("plow.refillPenaltyM") : 0.0);
        Bid bid = new Bid();
        bid.setPlowId(plowId);
        bid.setPackageId(ep.getPackageId());
        bid.setPlanRevision(ep.getPlanRevision());
        bid.setCostM(Math.round(cost * 10) / 10.0);
        bid.setRequiresRefill(refill);
        bid.setFeasible(true);
        reply.setPerformative(ACLMessage.PROPOSE);
        fill(reply, new BidOffered(bid));
        decision(String.format("bid %.0f m on %s (%.0f m deadhead to the first pass%s)", bid.getCostM(), pkg,
                distance, refill ? " + refill penalty" : ""));
        return reply;
    }

    /** Shortest unblocked distance from the current node to the start of the first service edge. */
    private Double deadheadTo(ExecutePackage ep) {
        RoutePackage p = PlanConversions.toDomain(ep.getRoutePackage(), "cfp");
        RouteStep first = p.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).findFirst().orElse(null);
        long target = first == null ? ctx.world().network().depot().nodeId()
                : ctx.world().network().edge(first.edgeId()).fromNodeId();
        long from = machine.nodeId();
        if (from == target) {
            return 0.0;
        }
        ShortestPaths.Route r = new ShortestPaths(ctx.world().network(), ctx.world().blockedEdges()).route(from, target);
        return r == null || r.edgeIds().isEmpty() ? null : r.lengthM();
    }

    // ---- UC-P1/P2: accepted award -----------------------------------------------------------

    @Override
    public String onAccept(ACLMessage accept, PackageBidResponder.Result result) {
        ExecutePackage ep;
        try {
            ep = decodeAction(accept);
        } catch (Exception e) {
            return "cannot decode the award: " + e.getMessage();
        }
        Assignment a = ctx.world().routeBoard().assignment(ep.getAssignmentId());
        if (a == null || a.plowId() != plowId || a.status() != Assignment.Status.ACTIVE) {
            return "award " + ep.getAssignmentId() + " is not an active assignment of plow-" + plowId;
        }
        if (ep.getPlanRevision() != ctx.world().routeBoard().revisionOf(ep.getPackageId())) {
            return "award names stale revision " + ep.getPlanRevision();
        }
        RoutePackage pkg = PlanConversions.toDomain(ep.getRoutePackage(), "plan-" + ep.getPlanRevision());
        String refused = machine.start(new PlowMachine.Award(ep.getAssignmentId(), ep.getPlanRevision(), pkg));
        if (refused != null) {
            decision("cannot start " + shortId(pkg.packageId()) + ": " + refused);
            return refused;
        }
        session = result;
        eventId = ep.getEventId();
        orchestrator = accept.getSender();
        boolean refill = machine.saltKg() + 1e-9 < pkg.saltRequiredKg();
        decision(String.format("won %s (%s): %d steps, %.1f km%s", shortId(pkg.packageId()), ep.getAssignmentId(),
                pkg.steps().size(), pkg.distanceM() / 1000.0, refill ? " — refilling salt at the depot first" : ""));
        changed();
        return null;
    }

    // ---- PlowMachine.Listener ----------------------------------------------------------------

    @Override
    public String entryGuard(PlowMachine.Award award, RouteStep step) {
        Assignment a = ctx.world().routeBoard().assignment(award.assignmentId());
        if (a == null || a.status() != Assignment.Status.ACTIVE) {
            return "assignment " + award.assignmentId() + " was " + (a == null ? "withdrawn" : a.status());
        }
        if (ctx.world().blockedEdges().contains(step.edgeId())) {
            return "edge " + step.edgeId() + " is blocked";
        }
        return null;
    }

    /** UC-P3: senses scripted conditions on the edge just entered and reports each occurrence once. */
    @Override
    public void entered(long edgeId, int tick) {
        for (ScriptedIncident c : ctx.world().conditionsOn(edgeId)) {
            if (!reported.add(c.occurrenceId())) {
                continue; // a repeated sensor tick creates no second observation
            }
            AID m = monitor();
            if (m == null) {
                error("no hazard monitor registered; observation of " + c.occurrenceId() + " lost");
                continue;
            }
            HazardObservation o = stamp(new HazardObservation(), eventId, 0);
            o.setObservationId("obs-" + getLocalName() + "-" + (++observations));
            o.setReporterId(getLocalName());
            o.setEdgeId(edgeId);
            o.setObservedTick(tick);
            o.setCategory(c.category().name());
            o.setSeverityHint(c.severity().name());
            o.setNote(c.note() == null ? "" : c.note());
            ACLMessage msg = newMessage(ACLMessage.INFORM, SnowVocabulary.PROTOCOL_OBSERVATION,
                    conversationId(eventId, SnowVocabulary.CONV_REPORT_HAZARD + "/" + o.getObservationId()), m);
            fill(msg, new ObservationRecorded(o));
            send(msg);
            decision(String.format("sensed %s (%s) on edge %d → reported %s to the hazard monitor",
                    c.category(), c.severity(), edgeId, o.getObservationId()));
        }
    }

    private AID monitor() {
        if (monitor == null) {
            List<AID> found = search(SnowVocabulary.SERVICE_HAZARD_MONITORING);
            monitor = found.isEmpty() ? null : found.get(0);
        }
        return monitor;
    }

    @Override
    public void serviced(PlowMachine.Award award, RouteStep step, int tick) {
        ServiceReceipt r = ctx.world().commitService(plowId, award.assignmentId(), award.pkg().packageId(),
                step.sequence(), step.demandId(), tick);
        if (r == null) {
            decision("pass of " + step.demandId() + " on edge " + step.edgeId()
                    + " was already credited; no second receipt");
            return;
        }
        record("RECEIPT", "receiptId=" + r.receiptId() + ";demandId=" + r.demandId() + ";assignmentId="
                + r.assignmentId() + ";packageId=" + r.packageId() + ";plowId=" + plowId + ";tick=" + tick);
        ServiceProgress sp = stamp(new ServiceProgress(), eventId, award.planRevision());
        sp.setAssignmentId(award.assignmentId());
        sp.setPackageId(award.pkg().packageId());
        sp.setStepSequence(step.sequence());
        sp.setDemandId(step.demandId());
        sp.setReceiptId(r.receiptId());
        sp.setCompletedTick(tick);
        sp.setCompletionOrdinal(r.completionOrdinal());
        sp.setPosition(new AtNode(ctx.world().network().edge(step.edgeId()).toNodeId()));
        sp.setRemainingSaltKg(Math.round(machine.saltKg() * 10) / 10.0);
        if (orchestrator != null) {
            ACLMessage m = newMessage(ACLMessage.INFORM, SnowVocabulary.PROTOCOL_PROGRESS,
                    conversationId(eventId, award.assignmentId() + "/progress"), orchestrator);
            fill(m, new ProgressRecorded(sp));
            send(m);
        }
    }

    @Override
    public void finished(PlowMachine.Award award, RouteExecution run, int tick) {
        decision(String.format("finished %s: %d passes, %.1f km driven, back at the depot with %.0f kg salt",
                shortId(award.pkg().packageId()), run.servicedCount(), run.distanceDoneM() / 1000.0, machine.saltKg()));
        if (session != null) {
            ACLMessage done = session.accept().createReply();
            done.setPerformative(ACLMessage.INFORM);
            try {
                fill(done, new Done((Action) extract(session.accept())));
            } catch (Exception e) {
                done.setContent("done " + award.assignmentId());
            }
            completeSession(done);
        }
    }

    @Override
    public void stopped(PlowMachine.Award award, RouteExecution run, String reason, int tick) {
        List<String> unfinished = run.unfinishedDemandIds();
        boolean revoked = reason.startsWith("assignment");
        decision(String.format("stopped %s at node %d before the next edge: %s → %d pass(es) unfinished; "
                        + "returning to the depot", shortId(award.pkg().packageId()), run.nodeId(), reason,
                unfinished.size()));
        failSession(revoked ? "REVOKED" : "BLOCKED", reason, award, run);
    }

    @Override
    public void failed(PlowMachine.Award award, RouteExecution run, int tick, String code) {
        boolean leaving = code.equals("LEFT_FLEET");
        if (award == null) {
            if (!leaving) {
                decision("scripted breakdown at tick " + tick + " → Failed (held no package)");
            }
            return;
        }
        List<String> unfinished = run == null ? List.of() : run.unfinishedDemandIds();
        int done = run == null ? 0 : run.servicedCount();
        String what = leaving ? "left the fleet" : "scripted breakdown";
        decision(String.format("%s at tick %d on %s → %s; %d pass(es) done, %d unfinished%s", what, tick,
                shortId(award.pkg().packageId()), leaving ? "package handed back" : "Failed", done, unfinished.size(),
                run != null && run.edgeId() != null ? " (partly driven edge " + run.edgeId() + " not credited)" : ""));
        failSession(code, what + " at tick " + tick, award, run);
    }

    @Override
    public void returned(int tick) {
        decision("back at the depot on a validated recovery path; available again");
        changed();
    }

    @Override
    public List<Long> returnPath(long node) {
        ShortestPaths.Route r = new ShortestPaths(ctx.world().network(), ctx.world().blockedEdges())
                .route(node, ctx.world().network().depot().nodeId());
        return r == null ? null : r.edgeIds();
    }

    @Override
    public boolean blocked(long edgeId) {
        return ctx.world().blockedEdges().contains(edgeId);
    }

    // ---- Contract Net result ------------------------------------------------------------------

    private void failSession(String code, String reason, PlowMachine.Award award, RouteExecution run) {
        if (session == null) {
            return;
        }
        ACLMessage f = session.accept().createReply();
        f.setPerformative(ACLMessage.FAILURE);
        FailureDetail d = new FailureDetail();
        d.setCode(code);
        d.setReason(reason);
        d.setAssignmentId(award.assignmentId());
        d.setLastCompletedStep(run == null ? -1 : run.lastCompletedStep());
        d.setUnfinishedDemandIds(run == null ? List.of() : run.unfinishedDemandIds());
        d.setPosition(position());
        d.setRemainingSaltKg(Math.round(machine.saltKg() * 10) / 10.0);
        try {
            ContentElementList pair = new ContentElementList();
            pair.add((Action) extract(session.accept()));
            pair.add(new FailureReported(d));
            fill(f, pair);
        } catch (Exception e) {
            f.setContent(code + ": " + reason);
        }
        completeSession(f);
    }

    private void completeSession(ACLMessage reply) {
        PackageBidResponder.Result s = session;
        session = null;
        s.complete(reply);
    }

    private Position position() {
        Long e = machine.edgeId();
        if (e != null) {
            return new OnEdge(e, Math.round(machine.offsetM() * 10) / 10.0);
        }
        Long n = machine.nodeId();
        return new AtNode(n == null ? ctx.world().network().depot().nodeId() : n);
    }

    // ---- visible state ------------------------------------------------------------------------

    private void changed() {
        FleetConfig fc = ctx.inputs().fleet();
        property("Speed", String.format(java.util.Locale.ROOT, "×%.2f (%.0f km/h driving, %.0f km/h plowing)",
                machine.speedFactor(), fc.travelSpeedMps() * machine.speedFactor() * 3.6,
                fc.serviceSpeedMps() * machine.speedFactor() * 3.6));
        property("Standby", standby ? "on: refuses new packages" : "off: bids on packages");
        double q = ctx.inputs().fleet().capacityKg();
        Long edge = machine.edgeId();
        Long node = machine.nodeId();
        RouteExecution run = machine.run();
        PlowMachine.Award award = machine.award();
        ctx.world().reportPlow(new PlowState(plowId, machine.status(), node, edge, machine.offsetM(), machine.saltKg(),
                award == null ? null : award.assignmentId(), run == null ? 0 : run.stepIndex(),
                run == null ? null : run.currentDemandId(), machine.serviceM(), machine.deadheadM()));
        String salt = String.format("salt %.0f/%.0f kg", machine.saltKg(), q);
        String where = edge != null ? "on edge " + edge
                : node != null && node == ctx.world().network().depot().nodeId() ? "at depot" : "at node " + node;
        String text = switch (machine.status()) {
            case DRIVING -> String.format("Driving · %s · %d/%d passes · %s", shortId(award.pkg().packageId()),
                    run == null ? 0 : run.servicedCount(), run == null ? 0 : run.serviceTotal(), salt);
            case RETURNING -> "Returning · to the depot · " + where + " · " + salt;
            case REFILLING -> String.format("Refilling · %.0f min left · %s", machine.refillLeftS() / 60.0, salt);
            case FAILED -> "Failed · stopped " + where + " · " + salt;
            case LEFT -> "Left · out of the fleet · " + where;
            default -> (award != null ? "Idle · starting " + shortId(award.pkg().packageId())
                    : (standby ? "Idle · standby · " : "Idle · ") + where) + " · " + salt;
        };
        state(text);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private ExecutePackage decodeAction(ACLMessage m) throws Exception {
        ContentElement ce = extract(m);
        if (ce instanceof Action a && a.getAction() instanceof ExecutePackage ep) {
            return ep;
        }
        throw new IllegalArgumentException("expected (action … (ExecutePackage …)), got " + ce);
    }

    /** "plan-01-pkg-03" → "p01-03" style compact id: "pkg-03" within the first plan, else "r2/pkg-03". */
    static String shortId(String packageId) {
        if (packageId == null) {
            return "null";
        }
        int i = packageId.indexOf("-pkg-");
        if (i < 0) {
            return packageId;
        }
        String plan = packageId.substring(0, i);
        String pkg = packageId.substring(i + 1);
        return plan.equals("plan-01") ? pkg : "r" + Integer.parseInt(plan.substring(5)) + "/" + pkg;
    }

    public long plowId() {
        return plowId;
    }
}
