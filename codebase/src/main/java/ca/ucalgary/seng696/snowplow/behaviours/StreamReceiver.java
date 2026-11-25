package ca.ucalgary.seng696.snowplow.behaviours;

import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.function.Consumer;

/**
 * Receiver for the two application streams (A2 &sect;11.1): snow-progress-v1 (Plow to
 * Orchestrator) and snow-observation-v1 (Plow to Monitor). Each has its own protocol name and
 * template so stream messages are never consumed as a Contract Net result.
 */
public class StreamReceiver extends CyclicBehaviour {

    private final MessageTemplate template;
    private final Consumer<ACLMessage> handler;

    public StreamReceiver(Agent agent, String protocol, Consumer<ACLMessage> handler) {
        super(agent);
        this.template = MessageTemplate.MatchProtocol(protocol);
        this.handler = handler;
    }

    @Override
    public void action() {
        ACLMessage m = myAgent.receive(template);
        if (m == null) {
            block();
            return;
        }
        try {
            handler.accept(m);
        } catch (RuntimeException e) {
            ActivityReporting.error(myAgent, "cannot handle " + m.getProtocol() + " message: " + e);
        }
    }
}
