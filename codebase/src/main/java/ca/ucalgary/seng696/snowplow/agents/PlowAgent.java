package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.PackageBidResponder;
import ca.ucalgary.seng696.snowplow.behaviours.PlowExecutionFSM;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.execution.RouteExecution;
import ca.ucalgary.seng696.snowplow.ontology.Bid;
import ca.ucalgary.seng696.snowplow.ontology.BidOffered;
import ca.ucalgary.seng696.snowplow.ontology.ExecutePackage;
import ca.ucalgary.seng696.snowplow.ontology.PlanConversions;
import ca.ucalgary.seng696.snowplow.ontology.ProgressRecorded;
import ca.ucalgary.seng696.snowplow.ontology.ServiceProgress;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.planning.ShortestPaths;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.content.onto.basic.Done;
import jade.core.AID;
import jade.domain.FIPAAgentManagement.Property;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.lang.acl.ACLMessage;

import java.util.List;

/**
 * PlowOperator (A2 &sect;6, UC-P1..P3): one truck and its driver. Private knowledge: position,
 * remaining salt, current step, residual travel time, assignment and status.
 *
 * <p>Implemented: DF registration with plowId; honest bids (deadhead distance to the first
 * service edge + refill penalty) and refusals when failed, busy, stale or infeasible; the accepted
 * Contract Net session kept open until the depot return; tick-driven execution
 * ({@link PlowExecutionFSM}) with an entry guard before every edge, atomic receipts in World, salt
 * accounting, depot refills and a progress stream to the Orchestrator; scripted breakdown that
 * freezes the Plow and fails its package with the unfinished demand ids.
 * TODO: hazard sensing (UC-P3), revocation and recovery path to the depot (UC-O3).</p>
 */
public class PlowAgent extends SnowAgent implements PackageBidResponder.Bidder, PlowExecutionFSM.Listener {

    private final long plowId;
    private PlowExecutionFSM fsm;
    private PackageBidResponder.Result session;
    private AID orchestrator;
    private String eventId;
    private int progressSequence;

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
        fsm = new PlowExecutionFSM(this, ctx.world().network(), fleet.capacityKg(), fleet.refillSeconds(),
                fleet.travelSpeedMps(), fleet.serviceSpeedMps(), this);
        addBehaviour(fsm);
        addBehaviour(new PackageBidResponder(this, this));
        changed();
    }

    @Override
    protected void onTick(TickNotice t) {
        if (fsm.status() != PlowStatus.FAILED && t.breakdownPlowIds().contains(plowId)) {
            fsm.breakdown(t.tick());
        }
        fsm.tick(t.tick(), ctx.inputs().scenario().tickSeconds());
        // TODO(A2 UC-P3): sense t.sensedIncidents() on the edge being traversed; report once to the Monitor.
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
        if (fsm.status() == PlowStatus.FAILED) {
            refuse = "failed";
        } else if (fsm.award() != null || board.activeForPlow(plowId).isPresent()) {
            String held = fsm.award() != null ? fsm.award().pkg().packageId()
                    : board.activeForPlow(plowId).get().packageId();
            refuse = "busy with " + shortId(held);
        } else if (ep.getPlanRevision() != board.revision()) {
            refuse = "stale plan revision " + ep.getPlanRevision();
        } else if (ep.getSaltRequiredKg() > ctx.inputs().fleet().capacityKg() + 1e-9) {
            refuse = "needs more salt than one load";
        } else if (fsm.nodeId() == null) {
            refuse = "not at a node";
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
        boolean refill = fsm.saltKg() + 1e-9 < ep.getSaltRequiredKg();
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
        ShortestPaths sp = new ShortestPaths(ctx.world().network(), ctx.world().blockedEdges());
        long from = fsm.nodeId();
        if (from == target) {
            return 0.0;
        }
        ShortestPaths.Route r = sp.route(from, target);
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
        if (ep.getPlanRevision() != ctx.world().routeBoard().revision()) {
            return "award names stale revision " + ep.getPlanRevision();
        }
        RoutePackage pkg = PlanConversions.toDomain(ep.getRoutePackage(), ctx.world().routeBoard().planId());
        String refused = fsm.start(new PlowExecutionFSM.Award(ep.getAssignmentId(), ep.getPlanRevision(), pkg));
        if (refused != null) {
            decision("cannot start " + shortId(pkg.packageId()) + ": " + refused);
            return refused;
        }
        session = result;
        eventId = ep.getEventId();
        orchestrator = accept.getSender();
        boolean refill = fsm.saltKg() + 1e-9 < pkg.saltRequiredKg();
        decision(String.format("won %s (%s): %d steps, %.1f km%s", shortId(pkg.packageId()), ep.getAssignmentId(),
                pkg.steps().size(), pkg.distanceM() / 1000.0, refill ? " — refilling salt at the depot first" : ""));
        return null;
    }

    // ---- PlowExecutionFSM.Listener -----------------------------------------------------------

    @Override
    public String entryGuard(PlowExecutionFSM.Award award, RouteStep step) {
        Assignment a = ctx.world().routeBoard().assignment(award.assignmentId());
        if (a == null || a.status() != Assignment.Status.ACTIVE) {
            return "assignment " + award.assignmentId() + " is no longer active";
        }
        if (ctx.world().blockedEdges().contains(step.edgeId())) {
            return "edge " + step.edgeId() + " is blocked";
        }
        return null;
    }

    @Override
    public void serviced(PlowExecutionFSM.Award award, RouteStep step, int tick) {
        ServiceReceipt r = ctx.world().commitService(award.assignmentId(), award.pkg().packageId(), step.sequence(),
                step.demandId(), tick);
        if (r == null) {
            error("duplicate completion of " + step.demandId() + " ignored (already credited)");
            return;
        }
        ServiceProgress sp = stamp(new ServiceProgress(), eventId, award.planRevision());
        sp.setAssignmentId(award.assignmentId());
        sp.setPackageId(award.pkg().packageId());
        sp.setStepSequence(step.sequence());
        sp.setDemandId(step.demandId());
        sp.setReceiptId(r.receiptId());
        sp.setCompletedTick(tick);
        sp.setCompletionOrdinal(r.completionOrdinal());
        sp.setRemainingSaltKg(Math.round(fsm.saltKg() * 10) / 10.0);
        if (orchestrator != null) {
            ACLMessage m = newMessage(ACLMessage.INFORM, SnowVocabulary.PROTOCOL_PROGRESS,
                    conversationId(eventId, SnowVocabulary.CONV_REPORT_PROGRESS + "/" + award.assignmentId()),
                    orchestrator);
            fill(m, new ProgressRecorded(sp));
            send(m);
            progressSequence++;
        }
    }

    @Override
    public void finished(PlowExecutionFSM.Award award, RouteExecution run, int tick) {
        decision(String.format("finished %s: %d passes, %.1f km driven, back at the depot with %.0f kg salt",
                shortId(award.pkg().packageId()), run.servicedCount(), run.distanceDoneM() / 1000.0, fsm.saltKg()));
        if (session != null) {
            ACLMessage done = session.accept().createReply();
            done.setPerformative(ACLMessage.INFORM);
            try {
                Action act = (Action) extract(session.accept());
                fill(done, new Done(act));
            } catch (Exception e) {
                done.setContent("done " + award.assignmentId());
            }
            PackageBidResponder.Result s = session;
            session = null;
            s.complete(done);
        }
    }

    @Override
    public void stopped(PlowExecutionFSM.Award award, RouteExecution run, String reason, int tick) {
        List<String> unfinished = run.unfinishedDemandIds();
        decision("stopped " + shortId(award.pkg().packageId()) + " at node " + run.nodeId() + ": " + reason
                + " → " + unfinished.size() + " pass(es) unfinished");
        failSession("entry refused: " + reason + "; unfinished " + String.join(" ", unfinished));
    }

    @Override
    public void failed(PlowExecutionFSM.Award award, RouteExecution run, int tick) {
        if (award == null) {
            decision("scripted breakdown at tick " + tick + " → Failed (held no package)");
            return;
        }
        List<String> unfinished = run == null ? List.of() : run.unfinishedDemandIds();
        int done = run == null ? 0 : run.servicedCount();
        decision(String.format("scripted breakdown at tick %d on %s → Failed; %d pass(es) done, %d unfinished",
                tick, shortId(award.pkg().packageId()), done, unfinished.size()));
        failSession("breakdown at tick " + tick + "; unfinished " + String.join(" ", unfinished));
    }

    private void failSession(String content) {
        if (session != null) {
            ACLMessage f = session.accept().createReply();
            f.setPerformative(ACLMessage.FAILURE);
            f.setContent(content);
            PackageBidResponder.Result s = session;
            session = null;
            s.complete(f);
        }
    }

    @Override
    public void changed() {
        double q = ctx.inputs().fleet().capacityKg();
        Long edge = fsm.edgeId();
        Long node = fsm.nodeId();
        // Physical state into World (this Plow is its only writer), then the visible state text.
        ctx.world().reportPlow(new PlowState(plowId, fsm.status(), node, edge, fsm.offsetM(), fsm.saltKg()));
        String salt = String.format("salt %.0f/%.0f kg", fsm.saltKg(), q);
        String text;
        RouteExecution run = fsm.run();
        switch (fsm.status()) {
            case DRIVING -> text = String.format("Driving · %s · %d/%d passes · %s",
                    shortId(fsm.award().pkg().packageId()), run == null ? 0 : run.servicedCount(),
                    run == null ? 0 : run.serviceTotal(), salt);
            case REFILLING -> text = String.format("Refilling · %.0f min left · %s", fsm.refillLeftS() / 60.0, salt);
            case FAILED -> text = "Failed · stopped" + (edge != null ? " on edge " + edge : node != null ? " at node " + node : "")
                    + " · " + salt;
            default -> text = "Idle · " + (node != null && node == ctx.world().network().depot().nodeId()
                    ? "at depot" : "at node " + node) + " · " + salt;
        }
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

    /** "plan-01-pkg-03" → "pkg-03" for compact logs. */
    static String shortId(String packageId) {
        int i = packageId == null ? -1 : packageId.indexOf("pkg-");
        return i < 0 ? String.valueOf(packageId) : packageId.substring(i);
    }

    public long plowId() {
        return plowId;
    }

    /** Edge the Plow is driving on, or null; used later for hazard sensing. */
    DirectedEdge currentEdge() {
        Long e = fsm.edgeId();
        return e == null ? null : ctx.world().network().edge(e);
    }
}
