package ca.ucalgary.seng696.snowplow.monitoring;

import java.util.Map;
import java.util.TreeMap;

/** Counts delivered application ACL messages by protocol (A2 &sect;12.3, message load). */
public final class MessageCounter implements ActivitySink {

    private final Map<String, Long> byProtocol = new TreeMap<>();

    @Override
    public synchronized void accept(ActivityEvent e) {
        if (e.type() == ActivityType.MESSAGE && !e.platform()) {
            byProtocol.merge(e.protocol() == null ? "none" : e.protocol(), 1L, Long::sum);
        }
    }

    public synchronized Map<String, Long> snapshot() {
        return new TreeMap<>(byProtocol);
    }
}
