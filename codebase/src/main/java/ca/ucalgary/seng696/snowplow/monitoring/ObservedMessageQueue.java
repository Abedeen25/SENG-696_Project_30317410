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
    /** Per waiting message: {arrival nanos, nanos of the first receive() scan that passed it over (0 = none)}. */
    private final java.util.IdentityHashMap<ACLMessage, long[]> arrival = new java.util.IdentityHashMap<>();

    /** A message no behaviour has looked at yet is pending work, but at most this long. */
    private static final long MAX_UNSEEN_NANOS = 10_000_000_000L;
    /** After the first behaviour passed a message over, the others get this long to take it. */
    private static final long SCAN_GRACE_NANOS = 150_000_000L;
    private int maxSize;

    public ObservedMessageQueue(String owner, ActivityBus bus, Quiescence quiet) {
        this.owner = owner;
        this.bus = bus;
        this.quiet = quiet;
        if (quiet != null) {
            quiet.register(this);
        }
    }

    /**
     * Barrier view: JADE locks the queue object for every access, so this does too. A message is
     * still pending while it is younger than {@code staleNanos}, or while the agent's behaviours
     * have not looked at it yet (its thread may be starved under load) plus a short grace after
     * the first look; a message nobody takes is never pending for more than 10 s.
     */
    @Override
    public synchronized boolean hasFreshMessage(long staleNanos) {
        long now = System.nanoTime();
        for (long[] t : arrival.values()) {
            long age = now - t[0];
            if (age < staleNanos) {
                return true;
            }
            if (age < MAX_UNSEEN_NANOS && (t[1] == 0 || now - t[1] < SCAN_GRACE_NANOS)) {
                return true;
            }
        }
        return false;
    }

    private void consumed(ACLMessage m) {
        arrival.remove(m);
    }

    /** A behaviour scanned the queue and did not want this message. */
    private void passedOver(ACLMessage m) {
        long[] t = arrival.get(m);
        if (t != null && t[1] == 0) {
            t[1] = System.nanoTime();
        }
    }

    @Override
    public void addFirst(ACLMessage msg) {
        // Used by Agent.putBack(): not a new delivery, so not reported again.
        list.addFirst(msg);
        arrival.putIfAbsent(msg, new long[]{0L, 1L}); // deliberately put back: not pending
    }

    @Override
    public void addLast(ACLMessage msg) {
        if (maxSize != 0 && list.size() >= maxSize) {
            arrival.remove(list.removeFirst());
            bus.error(owner, "mailbox full; oldest message discarded");
        }
        list.addLast(msg);
        arrival.put(msg, new long[]{System.nanoTime(), 0L});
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
            passedOver(msg);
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
            } else {
                passedOver(msg);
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
