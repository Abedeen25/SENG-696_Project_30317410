package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.proto.ContractNetResponder;

/**
 * AllocateRoutes, Plow side (A2 Table 8, UC-P1).
 *
 * <p>Currently refuses every CFP. TODO(A2 UC-P1, &sect;6.1): check capacity/reachability, propose
 * deadhead cost + refill penalty, and on accept-proposal keep the responder session pending
 * with an execution-result behaviour that sends the final inform Done/failure only after the
 * package finishes and the Plow is back at the depot.</p>
 */
public class PackageBidResponder extends ContractNetResponder {

    private final SnowAgent plow;

    public PackageBidResponder(SnowAgent plow) {
        super(plow, ContractNetResponder.createMessageTemplate(FIPANames.InteractionProtocol.FIPA_CONTRACT_NET));
        this.plow = plow;
    }

    @Override
    protected ACLMessage handleCfp(ACLMessage cfp) {
        ACLMessage refuse = cfp.createReply();
        refuse.setPerformative(ACLMessage.REFUSE);
        refuse.setContent("bidding not implemented yet");
        plow.context().bus().decision(plow.getLocalName(), "refused CFP " + cfp.getConversationId() + " (bidding TODO)");
        return refuse;
    }
}
