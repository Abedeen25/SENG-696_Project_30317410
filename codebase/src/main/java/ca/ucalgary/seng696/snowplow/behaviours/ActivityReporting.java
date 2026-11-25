package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.core.Agent;

/** Routes behaviour-level errors to the activity stream when the agent is a {@link SnowAgent}. */
final class ActivityReporting {

    private ActivityReporting() {
    }

    static void error(Agent agent, String text) {
        if (agent instanceof SnowAgent a) {
            a.context().bus().error(a.getLocalName(), text);
        } else {
            System.err.println("[" + agent.getLocalName() + "] " + text);
        }
    }
}
