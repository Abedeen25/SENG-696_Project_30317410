package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.agents.SnowAgent;
import ca.ucalgary.seng696.snowplow.ontology.WeatherAvailable;
import jade.lang.acl.ACLMessage;
import jade.proto.SubscriptionResponder;

import java.util.Vector;

/**
 * WeatherUpdate, Weather side (A2 Table 8): FIPA Subscribe responder. Each accepted
 * subscription receives one INFORM per tick with the same WeatherAvailable content.
 */
public class WeatherPublisher extends SubscriptionResponder {

    private final SnowAgent weather;

    public WeatherPublisher(SnowAgent weather) {
        super(weather, SubscriptionResponder.createMessageTemplate(ACLMessage.SUBSCRIBE));
        this.weather = weather;
    }

    @Override
    protected ACLMessage handleSubscription(ACLMessage subscription) {
        createSubscription(subscription);
        String who = subscription.getSender().getLocalName();
        weather.context().bus().decision(weather.getLocalName(), "accepted WeatherUpdate subscription from " + who);
        weather.context().markSubscribed(who);
        ACLMessage agree = subscription.createReply();
        agree.setPerformative(ACLMessage.AGREE);
        return agree;
    }

    /** Sends {@code report} to every current subscriber; returns how many were notified. */
    @SuppressWarnings("unchecked")
    public int publish(WeatherAvailable report) {
        Vector<Subscription> subs = getSubscriptions();
        for (Subscription s : subs) {
            ACLMessage inform = s.getMessage().createReply();
            inform.setPerformative(ACLMessage.INFORM);
            weather.fill(inform, report);
            s.notify(inform);
        }
        return subs.size();
    }
}
