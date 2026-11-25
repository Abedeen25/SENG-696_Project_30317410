package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.PackageBidResponder;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.domain.FIPAAgentManagement.Property;
import jade.domain.FIPAAgentManagement.ServiceDescription;

/**
 * PlowOperator (A2 &sect;6, UC-P1..P3): one truck and its driver. Private knowledge: position,
 * remaining salt, current step, residual travel time, assignment and status.
 *
 * <p>Implemented: DF registration with plowId, Idle-at-depot state with a full salt load,
 * scripted breakdown to Failed. TODO: bidding (UC-P1), execution FSM (UC-P2), hazard sensing and
 * failure report to the Orchestrator (UC-P3).</p>
 */
public class PlowAgent extends SnowAgent {

    private final long plowId;
    private PlowStatus status = PlowStatus.IDLE;
    private double saltKg;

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
        saltKg = ctx.inputs().fleet().capacityKg();
        addBehaviour(new PackageBidResponder(this));
        showState();
    }

    @Override
    protected void onTick(TickNotice t) {
        if (status != PlowStatus.FAILED && t.breakdownPlowIds().contains(plowId)) {
            status = PlowStatus.FAILED;
            decision("scripted breakdown at tick " + t.tick() + " → Failed (failure report to orchestrator: TODO)");
            showState();
        }
        // TODO(A2 UC-P2): advance PlowExecutionFSM with this tick's 60 s budget.
        // TODO(A2 UC-P3): sense t.sensedIncidents() on the edge being traversed; report once to the Monitor.
    }

    private void showState() {
        // Physical state into World (this Plow is its only writer), then the visible state text.
        ctx.world().reportPlow(PlowState.atNode(plowId, status, ctx.world().network().depot().nodeId(), saltKg));
        String where = status == PlowStatus.FAILED ? "stopped" : "at depot";
        state(String.format("%s · %s · salt %.0f/%.0f kg", label(status), where, saltKg,
                ctx.inputs().fleet().capacityKg()));
    }

    private static String label(PlowStatus s) {
        return s.name().charAt(0) + s.name().substring(1).toLowerCase();
    }

    public long plowId() {
        return plowId;
    }
}
