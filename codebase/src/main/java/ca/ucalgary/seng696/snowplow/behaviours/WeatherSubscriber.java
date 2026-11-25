package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherAvailable;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import jade.content.ContentElement;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.proto.SubscriptionInitiator;

import java.util.function.Consumer;

/**
 * WeatherUpdate, subscriber side (A2 Table 8). Used by the Orchestrator and Hazard Monitor;
 * each subscriber initiates its own subscription.
 */
public class WeatherSubscriber extends SubscriptionInitiator {

    private final SnowAgent subscriber;
    private final Consumer<WeatherReport> onUpdate;

    public WeatherSubscriber(SnowAgent subscriber, AID weather, Consumer<WeatherReport> onUpdate) {
        super(subscriber, buildSubscribe(subscriber, weather));
        this.subscriber = subscriber;
        this.onUpdate = onUpdate;
    }

    private static ACLMessage buildSubscribe(SnowAgent a, AID weather) {
        ACLMessage m = a.newMessage(ACLMessage.SUBSCRIBE, FIPANames.InteractionProtocol.FIPA_SUBSCRIBE,
                a.conversationId(null, SnowVocabulary.CONV_WEATHER_UPDATE + "/" + a.getLocalName()), weather);
        // Referential expression: every WeatherAvailable report of this run, for any tick.
        m.setContent("((all ?t (WeatherAvailable :runId \"" + a.context().runId() + "\" :tick ?t)))");
        return m;
    }

    @Override
    protected void handleAgree(ACLMessage agree) {
        subscriber.context().bus().decision(subscriber.getLocalName(), "subscribed to WeatherUpdate");
    }

    @Override
    protected void handleRefuse(ACLMessage refuse) {
        subscriber.context().bus().error(subscriber.getLocalName(), "weather subscription refused: " + refuse.getContent());
    }

    @Override
    protected void handleInform(ACLMessage inform) {
        try {
            ContentElement ce = subscriber.extract(inform);
            if (ce instanceof WeatherAvailable w && w.getReport() != null) {
                onUpdate.accept(w.getReport());
            } else {
                subscriber.context().bus().error(subscriber.getLocalName(), "unexpected weather content " + ce);
            }
        } catch (Exception e) {
            subscriber.context().bus().error(subscriber.getLocalName(), "cannot decode weather update: " + e.getMessage());
        }
    }

    @Override
    protected void handleFailure(ACLMessage failure) {
        subscriber.context().bus().error(subscriber.getLocalName(), "weather subscription failed: " + failure.getContent());
    }
}
