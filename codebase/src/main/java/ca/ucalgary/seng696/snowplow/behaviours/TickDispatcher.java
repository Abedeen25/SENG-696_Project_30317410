package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;

import java.util.function.Consumer;

/**
 * Drains clock notices from the agent's object-to-agent queue and hands them to the agent.
 * The clock is a runtime service, not an application agent, so ticks add no ACL traffic.
 */
public class TickDispatcher extends CyclicBehaviour {

    private final Consumer<TickNotice> handler;

    public TickDispatcher(Agent agent, Consumer<TickNotice> handler) {
        super(agent);
        this.handler = handler;
    }

    @Override
    public void action() {
        Object o = myAgent.getO2AObject();
        if (o == null) {
            block();
            return;
        }
        while (o != null) {
            if (o instanceof TickNotice t) {
                try {
                    handler.accept(t);
                } catch (RuntimeException e) {
                    // An exception would otherwise kill the agent thread.
                    ActivityReporting.error(myAgent, "tick " + t.tick() + " handling failed: " + e);
                }
            }
            o = myAgent.getO2AObject();
        }
    }
}
