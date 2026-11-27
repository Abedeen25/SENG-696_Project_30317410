package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.DirectiveResult;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import jade.content.ContentElement;
import jade.content.ContentElementList;
import jade.content.onto.basic.Action;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.function.Function;

/**
 * Responder side of an operator directive (FIPA-REQUEST without AGREE: the directive is applied
 * at once, so the answer is INFORM {@link DirectiveResult} or REFUSE with the reason). Every
 * agent runs one; what a directive means is the agent's own decision.
 */
public class DirectiveReceiver extends CyclicBehaviour {

    /** REQUESTs whose conversation id marks an operator directive. */
    public static final MessageTemplate TEMPLATE = MessageTemplate.and(
            MessageTemplate.MatchProtocol(FIPANames.InteractionProtocol.FIPA_REQUEST),
            MessageTemplate.and(MessageTemplate.MatchPerformative(ACLMessage.REQUEST),
                    new MessageTemplate((MessageTemplate.MatchExpression) SnowVocabulary::isDirective)));

    private final SnowAgent agent;
    private final Function<OperatorDirective, DirectiveOutcome> handler;

    public DirectiveReceiver(SnowAgent agent, Function<OperatorDirective, DirectiveOutcome> handler) {
        super(agent);
        this.agent = agent;
        this.handler = handler;
    }

    @Override
    public void action() {
        ACLMessage m = agent.receive(TEMPLATE);
        if (m == null) {
            block();
            return;
        }
        ACLMessage reply = m.createReply();
        OperatorDirective d;
        try {
            ContentElement ce = agent.extract(m);
            d = (OperatorDirective) ((Action) ce).getAction();
        } catch (Exception e) {
            reply.setPerformative(ACLMessage.NOT_UNDERSTOOD);
            reply.setContent("cannot decode OperatorDirective: " + e.getMessage());
            agent.send(reply);
            return;
        }
        DirectiveOutcome out;
        try {
            out = handler.apply(d);
        } catch (RuntimeException e) {
            out = DirectiveOutcome.refused("could not apply: " + e.getMessage());
        }
        DirectiveResult result = new DirectiveResult(d.getDirectiveId(), out.applied(), out.summary());
        if (out.applied()) {
            reply.setPerformative(ACLMessage.INFORM);
            agent.fill(reply, result);
        } else { // FIPA REFUSE content: the action and the reason
            reply.setPerformative(ACLMessage.REFUSE);
            ContentElementList list = new ContentElementList();
            list.add(new Action(agent.getAID(), d));
            list.add(result);
            agent.fill(reply, list);
        }
        agent.send(reply);
    }
}
