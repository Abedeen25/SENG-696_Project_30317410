package ca.ucalgary.seng696.snowplow.behaviours;

import jade.core.Agent;
import jade.lang.acl.ACLMessage;
import jade.proto.ContractNetInitiator;

import java.util.Vector;

/**
 * AllocateRoutes, Orchestrator side (A2 Table 8, UC-O2): one Contract Net per validated package.
 *
 * <p>TODO(A2 UC-O2): send CFP with ExecutePackage + reply-by; discard stale/invalid bids; pick the
 * minimum feasible cost with Plow-ID tie-break; reserve the winner and commit one Assignment;
 * accept the winner, reject the rest; keep the session open until Done/failure after depot
 * return; queue the package when everyone refuses; respect the priority award gate.</p>
 */
public class PackageAuctionBehaviour extends ContractNetInitiator {

    public PackageAuctionBehaviour(Agent orchestrator, ACLMessage cfp) {
        super(orchestrator, cfp);
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    protected void handleAllResponses(Vector responses, Vector acceptances) {
        // TODO(A2 UC-O2): winner selection.
    }
}
