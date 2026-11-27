package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.FailureReported;
import ca.ucalgary.seng696.snowplow.ontology.PlanReady;
import ca.ucalgary.seng696.snowplow.ontology.PlanSummary;
import jade.content.ContentElement;
import jade.lang.acl.ACLMessage;
import jade.proto.AchieveREInitiator;

import java.util.Vector;

/**
 * RequestPlan, Orchestrator side (A2 Table 8): FIPA Request carrying a ComputePlan action;
 * the result is INFORM PlanReady or FAILURE.
 */
public class PlanRequestBehaviour extends AchieveREInitiator {

    /** Callbacks into the Orchestrator. */
    public interface Listener {
        void planAgreed(String requestId);

        void planReady(String requestId, PlanSummary plan);

        void planFailed(String requestId, String reason);
    }

    private final SnowAgent owner;
    private final String requestId;
    private final Listener listener;
    private boolean resolved;

    public PlanRequestBehaviour(SnowAgent owner, ACLMessage request, String requestId, Listener listener) {
        super(owner, request);
        this.owner = owner;
        this.requestId = requestId;
        this.listener = listener;
    }

    @Override
    protected void handleAgree(ACLMessage agree) {
        listener.planAgreed(requestId);
    }

    @Override
    protected void handleRefuse(ACLMessage refuse) {
        resolve("refused: " + refuse.getContent());
    }

    @Override
    protected void handleNotUnderstood(ACLMessage nu) {
        resolve("not understood: " + nu.getContent());
    }

    @Override
    protected void handleFailure(ACLMessage failure) {
        String reason = failure.getContent();
        try {
            ContentElement ce = owner.extract(failure);
            if (ce instanceof jade.content.ContentElementList l) {
                for (int i = 0; i < l.size(); i++) {
                    if (l.get(i) instanceof FailureReported fr && fr.getDetail() != null) {
                        reason = fr.getDetail().getCode() + ": " + fr.getDetail().getReason();
                    }
                }
            }
        } catch (Exception ignored) {
            // plain-text reason
        }
        resolve(reason);
    }

    @Override
    protected void handleInform(ACLMessage inform) {
        try {
            ContentElement ce = owner.extract(inform);
            if (ce instanceof PlanReady p && p.getPlan() != null) {
                resolved = true;
                listener.planReady(requestId, p.getPlan());
            } else {
                resolve("unexpected result content " + ce);
            }
        } catch (Exception e) {
            resolve("cannot decode PlanReady: " + e.getMessage());
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    protected void handleAllResultNotifications(Vector notifications) {
        if (!resolved) {
            resolve("no result before the reply-by deadline");
        }
    }

    private void resolve(String reason) {
        if (!resolved) {
            resolved = true;
            listener.planFailed(requestId, reason);
        }
    }
}
