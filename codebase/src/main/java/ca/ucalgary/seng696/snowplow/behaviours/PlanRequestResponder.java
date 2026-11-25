package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.domain.FIPAAgentManagement.NotUnderstoodException;
import jade.domain.FIPAAgentManagement.RefuseException;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.proto.AchieveREResponder;

import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * RequestPlan, Planner side (A2 Table 8, UC-R1): agree, then inform PlanReady or failure.
 *
 * <p>TODO(A2 &sect;5.2): run construction in a worker future with cooperative cancellation so the
 * agent thread stays responsive; enforce the wall budget including validation.</p>
 */
public class PlanRequestResponder extends AchieveREResponder {

    private final SnowAgent planner;
    private final Function<ComputePlan, String> admit;
    private final BiFunction<ACLMessage, ComputePlan, ACLMessage> compute;

    /**
     * @param admit   returns null to accept, or a refusal reason
     * @param compute builds the INFORM/FAILURE result for an admitted request
     */
    public PlanRequestResponder(SnowAgent planner, Function<ComputePlan, String> admit,
                                BiFunction<ACLMessage, ComputePlan, ACLMessage> compute) {
        super(planner, MessageTemplate.and(
                MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_REQUEST),
                MessageTemplate.and(MessageTemplate.MatchPerformative(ACLMessage.REQUEST),
                        MessageTemplate.MatchOntology(SnowVocabulary.ONTOLOGY_NAME))));
        this.planner = planner;
        this.admit = admit;
        this.compute = compute;
    }

    @Override
    protected ACLMessage handleRequest(ACLMessage request) throws NotUnderstoodException, RefuseException {
        ComputePlan cp = decode(request);
        String refusal = admit.apply(cp);
        if (refusal != null) {
            throw new RefuseException(refusal);
        }
        ACLMessage agree = request.createReply();
        agree.setPerformative(ACLMessage.AGREE);
        return agree;
    }

    @Override
    protected ACLMessage prepareResultNotification(ACLMessage request, ACLMessage response) {
        try {
            return compute.apply(request, decode(request));
        } catch (NotUnderstoodException e) {
            ACLMessage f = request.createReply();
            f.setPerformative(ACLMessage.FAILURE);
            f.setContent(e.getMessage());
            return f;
        }
    }

    private ComputePlan decode(ACLMessage request) throws NotUnderstoodException {
        try {
            ContentElement ce = planner.extract(request);
            if (ce instanceof Action a && a.getAction() instanceof ComputePlan cp) {
                return cp;
            }
            throw new NotUnderstoodException("expected (action ... (ComputePlan ...))");
        } catch (NotUnderstoodException e) {
            throw e;
        } catch (Exception e) {
            throw new NotUnderstoodException("malformed content: " + e.getMessage());
        }
    }
}
