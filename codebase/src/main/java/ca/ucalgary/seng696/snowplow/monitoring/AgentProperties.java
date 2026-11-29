package ca.ucalgary.seng696.snowplow.monitoring;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * What each agent currently publishes about itself: its tunable parameters (policy, speed,
 * trust weights, …) and a few figures of its own state, as label → value. Agents write their
 * own entries; the GUI's agent inspector reads them. Not part of the run's logs or decisions.
 */
public final class AgentProperties {

    private final Map<String, Map<String, String>> byAgent = new ConcurrentHashMap<>();
    private final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    /** Sets one property of an agent (insertion order is kept for display). */
    public void set(String agent, String label, Object value) {
        String v = String.valueOf(value);
        Map<String, String> m = byAgent.computeIfAbsent(agent, k -> new LinkedHashMap<>());
        String old;
        synchronized (m) {
            old = m.put(label, v);
        }
        if (!v.equals(old)) {
            listeners.forEach(l -> l.accept(agent));
        }
    }

    /** A copy of an agent's properties, in the order they were first published. */
    public Map<String, String> of(String agent) {
        Map<String, String> m = byAgent.get(agent);
        if (m == null) {
            return Map.of();
        }
        synchronized (m) {
            return new LinkedHashMap<>(m);
        }
    }

    public String get(String agent, String label) {
        return of(agent).get(label);
    }

    /** Called with the agent's name after one of its properties changed (any thread). */
    public void addListener(Consumer<String> l) {
        listeners.add(l);
    }
}
