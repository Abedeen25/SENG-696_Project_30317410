package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.allocation.AwardPolicy;
import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.ontology.Bid;
import ca.ucalgary.seng696.snowplow.ontology.BidOffered;
import ca.ucalgary.seng696.snowplow.ontology.ExecutePackage;
import ca.ucalgary.seng696.snowplow.ontology.FailureDetail;
import ca.ucalgary.seng696.snowplow.ontology.FailureReported;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import jade.content.ContentElement;
import jade.content.ContentElementList;
import jade.content.onto.basic.Action;
import jade.content.onto.basic.Done;
import jade.core.AID;
import jade.lang.acl.ACLMessage;
import jade.proto.ContractNetInitiator;

import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

/**
 * AllocateRoutes, Orchestrator side (A2 Table 8, UC-O2): one Contract Net per validated package.
 *
 * <p>Collects every proposal and refusal (or waits until the CFP reply-by), decodes the bids
 * and asks the Orchestrator to choose and commit the award. The winner gets accept-proposal
 * carrying the committed assignment id; every other proposer gets reject-proposal. The session
 * then stays open until the holder's final result: INFORM Done after its depot return, or
 * FAILURE. Progress messages travel on their own stream and never end this conversation.</p>
 */
public class PackageAuctionBehaviour extends ContractNetInitiator {

    /** Orchestrator callbacks. */
    public interface Listener {
        /** Chooses and commits the award; null when nobody can take the package. */
        Assignment award(RoutePackage pkg, int planRevision, List<AwardPolicy.Offer> offers, List<String> refusals);

        /** The CFP round is over (award made or not); the next auction may start. */
        void auctionClosed(RoutePackage pkg, Assignment award);

        /** Final Contract Net result from the holder; {@code detail} is null for a success or plain-text failure. */
        void packageResult(Assignment award, boolean success, String reason, FailureDetail detail);
    }

    private final SnowAgent owner;
    private final RoutePackage pkg;
    private final int planRevision;
    private final ExecutePackage action;
    private final Listener listener;
    private Assignment award;
    private AID holder;
    private boolean resulted;
    private boolean decided;
    private boolean closed;

    public PackageAuctionBehaviour(SnowAgent owner, ACLMessage cfp, RoutePackage pkg, int planRevision,
                                   ExecutePackage action, Listener listener) {
        super(owner, cfp);
        this.owner = owner;
        this.pkg = pkg;
        this.planRevision = planRevision;
        this.action = action;
        this.listener = listener;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    protected void handleAllResponses(Vector responses, Vector acceptances) {
        List<AwardPolicy.Offer> offers = new ArrayList<>();
        List<String> refusals = new ArrayList<>();
        List<ACLMessage> proposals = new ArrayList<>();
        // Stable order of sender identifier, never JADE arrival order (A2 §3.4).
        List<ACLMessage> ordered = new ArrayList<>();
        for (Object o : responses) {
            ordered.add((ACLMessage) o);
        }
        ordered.sort(java.util.Comparator.comparingLong(PackageAuctionBehaviour::senderOrder)
                .thenComparing(m -> m.getSender().getLocalName()));
        for (ACLMessage m : ordered) {
            String who = m.getSender().getLocalName();
            if (m.getPerformative() == ACLMessage.PROPOSE) {
                proposals.add(m);
                try {
                    ContentElement ce = owner.extract(m);
                    if (ce instanceof BidOffered bo && bo.getBid() != null
                            && SnowVocabulary.plowName(bo.getBid().getPlowId()).equals(who)) {
                        Bid b = bo.getBid();
                        offers.add(new AwardPolicy.Offer(b.getPlowId(), b.getPackageId(), b.getPlanRevision(),
                                b.getCostM(), b.isFeasible(), b.isRequiresRefill()));
                    } else {
                        refusals.add(who + ": unreadable bid");
                    }
                } catch (Exception e) {
                    refusals.add(who + ": undecodable bid (" + e.getMessage() + ")");
                }
            } else {
                String reason = m.getContent() == null ? "" : m.getContent();
                refusals.add(who + ": " + (m.getPerformative() == ACLMessage.REFUSE ? reason
                        : ACLMessage.getPerformative(m.getPerformative()).toLowerCase() + " " + reason));
            }
        }

        award = listener.award(pkg, planRevision, offers, refusals);
        for (ACLMessage p : proposals) {
            ACLMessage reply = p.createReply();
            reply.setReplyByDate(null); // the result arrives after execution, not by a deadline
            if (award != null && p.getSender().getLocalName().equals(SnowVocabulary.plowName(award.plowId()))) {
                reply.setPerformative(ACLMessage.ACCEPT_PROPOSAL);
                action.setAssignmentId(award.assignmentId());
                owner.fill(reply, new Action(p.getSender(), action));
                holder = p.getSender();
            } else {
                reply.setPerformative(ACLMessage.REJECT_PROPOSAL);
                reply.setContent(award == null ? "no award" : "awarded to plow-" + award.plowId());
            }
            acceptances.add(reply);
        }
        decided = true;
        if (acceptances.isEmpty()) {
            close();
        }
    }

    /** The round is closed only once accept/reject have actually been sent. */
    @Override
    @SuppressWarnings("rawtypes")
    protected void sendInitiations(Vector initiations) {
        super.sendInitiations(initiations);
        if (decided) {
            close();
        }
    }

    private void close() {
        if (!closed) {
            closed = true;
            listener.auctionClosed(pkg, award);
        }
    }

    @Override
    protected void handleInform(ACLMessage inform) {
        if (!fromHolder(inform)) {
            return;
        }
        try {
            ContentElement ce = owner.extract(inform);
            if (ce instanceof Done) {
                result(true, null);
            } else {
                result(false, "unexpected result " + ce);
            }
        } catch (Exception e) {
            result(false, "cannot decode result: " + e.getMessage());
        }
    }

    @Override
    protected void handleFailure(ACLMessage failure) {
        if (!fromHolder(failure)) {
            return;
        }
        FailureDetail detail = null;
        String reason = failure.getContent();
        try {
            ContentElement ce = owner.extract(failure);
            if (ce instanceof ContentElementList l) {
                for (int i = 0; i < l.size(); i++) {
                    if (l.get(i) instanceof FailureReported fr && fr.getDetail() != null) {
                        detail = fr.getDetail();
                        reason = detail.getCode() + ": " + detail.getReason();
                    }
                }
            }
        } catch (Exception ignored) {
            // plain-text failure (e.g. refused to start): keep the text as the reason
        }
        if (!resulted) {
            resulted = true;
            listener.packageResult(award, false, reason, detail);
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    protected void handleAllResultNotifications(Vector notifications) {
        if (award != null && !resulted) {
            result(false, "no result from the holder");
        }
    }

    private static long senderOrder(ACLMessage m) {
        String n = m.getSender().getLocalName();
        try {
            return n.startsWith(SnowVocabulary.PLOW_PREFIX) ? Long.parseLong(n.substring(SnowVocabulary.PLOW_PREFIX.length()))
                    : Long.MAX_VALUE;
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private boolean fromHolder(ACLMessage m) {
        return award != null && holder != null && holder.equals(m.getSender());
    }

    private void result(boolean success, String reason) {
        if (!resulted) {
            resulted = true;
            listener.packageResult(award, success, reason, null);
        }
    }
}
