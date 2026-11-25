package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import jade.core.AID;
import jade.core.behaviours.TickerBehaviour;

import java.util.List;
import java.util.function.Consumer;

/** Polls the DF until at least one provider of {@code serviceType} is registered, then calls back once. */
public class ServiceDiscovery extends TickerBehaviour {

    private final SnowAgent agent;
    private final String serviceType;
    private final Consumer<List<AID>> onFound;

    public ServiceDiscovery(SnowAgent agent, String serviceType, Consumer<List<AID>> onFound) {
        super(agent, 250);
        this.agent = agent;
        this.serviceType = serviceType;
        this.onFound = onFound;
    }

    @Override
    public void onStart() {
        super.onStart();
        onTick(); // try immediately
    }

    @Override
    protected void onTick() {
        if (done()) {
            return;
        }
        List<AID> found = agent.search(serviceType);
        if (!found.isEmpty()) {
            stop();
            onFound.accept(found);
        }
    }
}
