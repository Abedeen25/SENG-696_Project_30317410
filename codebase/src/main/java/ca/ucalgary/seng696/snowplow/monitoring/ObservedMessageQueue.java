package ca.ucalgary.seng696.snowplow.monitoring;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.simulation.Quiescence;
import jade.core.MessageQueue;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;

/**
 * Agent mailbox that reports every delivered message to the {@link ActivityBus}.
 *
 * <p>JADE makes {@code Agent.send} and {@code Agent.postMessage} final, but lets an agent
 * supply its own {@link MessageQueue}. Recording at delivery time captures every
 * conversation the agent takes part in without touching the protocol behaviours.
 * Behaviour of the queue itself mirrors JADE's internal FIFO queue.</p>
 */
public final class ObservedMessageQueue implements MessageQueue, Quiescence.Mailbox {

    private static final int MAX_SUMMARY = 160;

    private final LinkedList<ACLMessage> list = new LinkedList<>();
    private final String owner;
    private final ActivityBus bus;
    private final Quiescence quiet;
    private final java.util.IdentityHashMap<ACLMessage, Long> arrival = new java.util.IdentityHashMap<>();
    private int maxSize;

    public ObservedMessageQueue(String owner, ActivityBus bus, Quiescence quiet) {
        this.owner = owner;
        this.bus = bus;
        this.quiet = quiet;
        if (quiet != null) {
            quiet.register(this);
        }
    }

    /** Barrier view: JADE locks the queue object for every access, so this does too. */
    @Override
    public synchronized boolean hasFreshMessage(long staleNanos) {
        long now = System.nanoTime();
        for (Long t : arrival.values()) {
            if (now - t < staleNanos) {
                return true;
            }
        }
        return false;
    }

    private void consumed(ACLMessage m) {
        arrival.remove(m);
    }

    @Override
    public void addFirst(ACLMessage msg) {
        // Used by Agent.putBack(): not a new delivery, so not reported again.
        list.addFirst(msg);
        arrival.putIfAbsent(msg, 0L);
    }

    @Override
    public void addLast(ACLMessage msg) {
        if (maxSize != 0 && list.size() >= maxSize) {
            arrival.remove(list.removeFirst());
            bus.error(owner, "mailbox full; oldest message discarded");
        }
        list.addLast(msg);
        arrival.put(msg, System.nanoTime());
        report(msg);
        if (quiet != null) {
            quiet.delivered();
        }
    }

    private void report(ACLMessage msg) {
        String sender = msg.getSender() == null ? "?" : msg.getSender().getLocalName();
        String content = msg.getContent();
        boolean platform = !SnowVocabulary.ONTOLOGY_NAME.equals(msg.getOntology());
        bus.publish(new ActivityEvent(null, 0, -1, java.time.Instant.now(), ActivityType.MESSAGE,
                sender, owner, ACLMessage.getPerformative(msg.getPerformative()),
                msg.getProtocol(), msg.getConversationId(), platform,
                summarize(content), content));
    }

    static String summarize(String content) {
        if (content == null) {
            return "";
        }
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= MAX_SUMMARY ? flat : flat.substring(0, MAX_SUMMARY - 1) + "…";
    }

    @Override
    public int getMaxSize() {
        return maxSize;
    }

    @Override
    public void setMaxSize(int newSize) {
        if (newSize < 0) {
            throw new IllegalArgumentException("Invalid MsgQueue size");
        }
        maxSize = newSize;
    }

    @Override
    public boolean isEmpty() {
        return list.isEmpty();
    }

    @Override
    public int size() {
        return list.size();
    }

    @Override
    public ACLMessage receive(MessageTemplate pattern) {
        for (Iterator<ACLMessage> it = list.iterator(); it.hasNext(); ) {
            ACLMessage msg = it.next();
            if (pattern == null || pattern.match(msg)) {
                it.remove();
                consumed(msg);
                return msg;
            }
        }
        return null;
    }

    @Override
    public java.util.List<ACLMessage> receive(MessageTemplate pattern, int max) {
        java.util.List<ACLMessage> result = null;
        for (Iterator<ACLMessage> it = list.iterator(); it.hasNext(); ) {
            ACLMessage msg = it.next();
            if (pattern == null || pattern.match(msg)) {
                it.remove();
                consumed(msg);
                if (result == null) {
                    result = new ArrayList<>(max);
                }
                result.add(msg);
                if (result.size() == max) {
                    break;
                }
            }
        }
        return result;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void copyTo(jade.util.leap.List messages) {
        for (ACLMessage m : list) {
            messages.add(m);
        }
    }
}
