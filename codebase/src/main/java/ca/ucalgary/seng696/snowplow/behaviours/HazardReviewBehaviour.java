package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.proto.ProposeResponder;

/**
 * ReviewHazard, Orchestrator side (A2 Table 8, UC-O3): FIPA Propose responder for the Monitor's
 * PublishAssessment offers.
 *
 * <p>Currently rejects every proposal. TODO(A2 UC-O3, &sect;7.2): verify when confidence &ge; 0.5 or
 * severity is CRITICAL, else dismiss; record HazardDecision; apply the idempotent effect
 * (ICE: one class-1 pass + priority override; others: edge BLOCK); replay duplicates; trigger
 * the repair transaction of &sect;4.2.</p>
 */
public class HazardReviewBehaviour extends ProposeResponder {

    private final SnowAgent orchestrator;

    public HazardReviewBehaviour(SnowAgent orchestrator) {
        super(orchestrator, MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_PROPOSE));
        this.orchestrator = orchestrator;
    }

    @Override
    protected ACLMessage prepareResponse(ACLMessage propose) {
        ACLMessage reply = propose.createReply();
        reply.setPerformative(ACLMessage.REJECT_PROPOSAL);
        reply.setContent("hazard review not implemented yet");
        orchestrator.context().bus().decision(orchestrator.getLocalName(),
                "rejected hazard proposal " + propose.getConversationId() + " (review TODO)");
        return reply;
    }
}
