package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.ComputePlan;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.core.behaviours.SimpleBehaviour;
import jade.domain.FIPAAgentManagement.NotUnderstoodException;
import jade.domain.FIPAAgentManagement.RefuseException;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import jade.proto.AchieveREResponder;

/**
 * RequestPlan, Planner side (A2 Table 8, UC-R1): agree, then inform PlanReady or failure.
 *
 * <p>The agent thread never waits for the computation (A2 &sect;13 risk "computation that blocks
 * the JADE scheduler"): after AGREE, a registered result-notification behaviour starts the
 * worker and polls it every few milliseconds, then hands the finished INFORM/FAILURE to the
 * protocol.</p>
 */
public class PlanRequestResponder extends AchieveREResponder {

    /** The planner's side of the conversation. */
    public interface Planner {
        /** Null to agree, or a refusal reason. */
        String admit(ComputePlan cp);

        /** Starts the bounded computation in the worker. */
        void start(ComputePlan cp);

        /** The result notification once the worker is done (or its budget expired), else null. */
        ACLMessage poll(ACLMessage request, ComputePlan cp);
    }

    private final SnowAgent planner;
    private final Planner logic;

    public PlanRequestResponder(SnowAgent planner, Planner logic) {
        super(planner, MessageTemplate.and(
                MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_REQUEST),
                MessageTemplate.and(MessageTemplate.MatchPerformative(ACLMessage.REQUEST),
                        MessageTemplate.and(MessageTemplate.MatchOntology(SnowVocabulary.ONTOLOGY_NAME),
                                MessageTemplate.not(DirectiveReceiver.TEMPLATE)))));
        this.planner = planner;
        this.logic = logic;
        registerPrepareResultNotification(new Poller());
    }

    @Override
    protected ACLMessage handleRequest(ACLMessage request) throws NotUnderstoodException, RefuseException {
        ComputePlan cp = decode(request);
        String refusal = logic.admit(cp);
        if (refusal != null) {
            throw new RefuseException(refusal);
        }
        ACLMessage agree = request.createReply();
        agree.setPerformative(ACLMessage.AGREE);
        return agree;
    }

    /** Result-notification state: start the worker, then poll without blocking the agent. */
    private final class Poller extends SimpleBehaviour {
        private ACLMessage request;
        private ComputePlan cp;
        private boolean finished;

        @Override
        public void onStart() {
            finished = false;
            request = (ACLMessage) getDataStore().get(REQUEST_KEY);
            try {
                cp = decode(request);
                logic.start(cp);
            } catch (NotUnderstoodException e) {
                ACLMessage f = request.createReply();
                f.setPerformative(ACLMessage.FAILURE);
                f.setContent(e.getMessage());
                getDataStore().put(RESULT_NOTIFICATION_KEY, f);
                finished = true;
            }
        }

        @Override
        public void action() {
            if (finished) {
                return;
            }
            ACLMessage result = logic.poll(request, cp);
            if (result == null) {
                block(5);
                return;
            }
            getDataStore().put(RESULT_NOTIFICATION_KEY, result);
            finished = true;
        }

        @Override
        public boolean done() {
            return finished;
        }

        @Override
        public int onEnd() {
            reset();
            return super.onEnd();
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
