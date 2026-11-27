package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.proto.ProposeResponder;

/**
 * ReviewHazard, Orchestrator side (A2 Table 8, UC-O3): FIPA Propose responder for the Monitor's
 * PublishAssessment offers. The reply is accept-proposal (verified or resolved) or
 * reject-proposal (dismissed, or a proposal that cannot change the status), both carrying the
 * HazardDecisionRecorded decision; the policy and its effects live in the Orchestrator.
 */
public class HazardReviewBehaviour extends ProposeResponder {

    /** The reviewer's policy. */
    public interface Reviewer {
        ACLMessage review(ACLMessage propose);
    }

    private final Reviewer reviewer;

    public HazardReviewBehaviour(SnowAgent orchestrator, Reviewer reviewer) {
        super(orchestrator, MessageTemplate.and(MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_PROPOSE),
                MessageTemplate.MatchPerformative(ACLMessage.PROPOSE)));
        this.reviewer = reviewer;
    }

    @Override
    protected ACLMessage prepareResponse(ACLMessage propose) {
        return reviewer.review(propose);
    }
}
