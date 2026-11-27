package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.core.behaviours.SimpleBehaviour;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.proto.SSContractNetResponder;
import jade.proto.SSResponderDispatcher;

/**
 * AllocateRoutes, Plow side (A2 Table 8, UC-P1, &sect;6.1).
 *
 * <p>A dispatcher starts one single-session Contract Net responder per CFP, so a Plow keeps
 * answering new CFPs (with a refusal while busy) while an accepted session stays open. On
 * accept-proposal the session does not reply at once: an execution-result behaviour is
 * registered for the accept state and sends the final INFORM (Done) or FAILURE only when the
 * package has finished and the Plow is back at the depot, or when it fails (A2 &sect;6.1).</p>
 */
public class PackageBidResponder extends SSResponderDispatcher {

    /** The Plow's decisions; all calls run on the Plow's own thread. */
    public interface Bidder {
        /** PROPOSE (with a bid) or REFUSE (with the reason) for this CFP. */
        ACLMessage onCfp(ACLMessage cfp);

        /**
         * Starts the accepted package. Returns null when execution began (the result is sent
         * later through {@code result}), or the FAILURE reason when it cannot start.
         */
        String onAccept(ACLMessage accept, Result result);
    }

    /** Handle the Plow uses to send the session's final result. */
    public interface Result {
        void complete(ACLMessage finalReply);

        ACLMessage accept();
    }

    private final Bidder bidder;

    public PackageBidResponder(Agent plow, Bidder bidder) {
        super(plow, MessageTemplate.and(MessageTemplate.MatchPerformative(ACLMessage.CFP),
                MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_CONTRACT_NET)));
        this.bidder = bidder;
    }

    @Override
    protected Behaviour createResponder(ACLMessage cfp) {
        return new Session(myAgent, cfp);
    }

    private final class Session extends SSContractNetResponder {

        private final String pendingKey;

        Session(Agent a, ACLMessage cfp) {
            super(a, cfp);
            pendingKey = "result-" + cfp.getConversationId();
            registerHandleAcceptProposal(new AwaitResult());
        }

        @Override
        protected ACLMessage handleCfp(ACLMessage cfp) {
            return bidder.onCfp(cfp);
        }

        @Override
        protected void handleRejectProposal(ACLMessage cfp, ACLMessage propose, ACLMessage reject) {
            // Tentative bid discarded; nothing was reserved.
        }

        @Override
        protected void afterReply(ACLMessage reply) {
            if (reply != null && (reply.getPerformative() == ACLMessage.INFORM
                    || reply.getPerformative() == ACLMessage.FAILURE)) {
                pending(false); // the final result has left: the clock may advance
            }
        }

        private void pending(boolean on) {
            if (myAgent instanceof SnowAgent a) {
                a.busy(pendingKey, on);
            }
        }

        /** Keeps the accepted session open until the Plow reports the package outcome. */
        private final class AwaitResult extends SimpleBehaviour implements Result {
            private ACLMessage accept;
            private ACLMessage reply;

            @Override
            public void onStart() {
                accept = (ACLMessage) getDataStore().get(ACCEPT_PROPOSAL_KEY);
                reply = null;
                String refused = bidder.onAccept(accept, this);
                if (refused != null) {
                    ACLMessage f = accept.createReply();
                    f.setPerformative(ACLMessage.FAILURE);
                    f.setContent(refused);
                    reply = f;
                    pending(true);
                }
            }

            @Override
            public void action() {
                if (reply == null) {
                    block();
                    return;
                }
                getDataStore().put(REPLY_KEY, reply);
            }

            @Override
            public boolean done() {
                return reply != null;
            }

            @Override
            public void complete(ACLMessage finalReply) {
                if (reply == null) {
                    reply = finalReply;
                    pending(true);
                    restart();
                }
            }

            @Override
            public ACLMessage accept() {
                return accept;
            }
        }
    }
}
