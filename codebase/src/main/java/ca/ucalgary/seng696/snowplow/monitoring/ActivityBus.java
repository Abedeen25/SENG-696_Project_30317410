package ca.ucalgary.seng696.snowplow.monitoring;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single ordered stream of everything the agents do.
 *
 * <p>All sinks (console, CSV, SQLite, Swing monitor) receive the same records in the same
 * order, so the UI never shows something the log does not contain. Publication is
 * serialized so log sequence numbers are gap-free.</p>
 */
public final class ActivityBus implements AutoCloseable {

    private final String runId;
    private final List<ActivitySink> sinks = new CopyOnWriteArrayList<>();
    private long sequence;
    private volatile int currentTick = -1;
    private volatile boolean closed;

    public ActivityBus(String runId) {
        this.runId = runId;
    }

    public String runId() {
        return runId;
    }

    public void addSink(ActivitySink sink) {
        sinks.add(sink);
    }

    public void setCurrentTick(int tick) {
        this.currentTick = tick;
    }

    public int currentTick() {
        return currentTick;
    }

    public synchronized void publish(ActivityEvent event) {
        if (closed) {
            return;
        }
        ActivityEvent stamped = event.stamped(runId, ++sequence, currentTick);
        for (ActivitySink sink : sinks) {
            try {
                sink.accept(stamped);
            } catch (RuntimeException e) {
                System.err.println("[activity] sink " + sink.getClass().getSimpleName() + " failed: " + e);
            }
        }
    }

    // ---- convenience publishers -------------------------------------------------------

    public void lifecycle(String agent, String summary) {
        publish(ActivityEvent.of(ActivityType.LIFECYCLE, agent, summary));
    }

    public void state(String agent, String state) {
        publish(ActivityEvent.of(ActivityType.AGENT_STATE, agent, state));
    }

    public void decision(String agent, String summary) {
        publish(ActivityEvent.of(ActivityType.DECISION, agent, summary));
    }

    /** Structured record: {@code kind} in the summary, {@code key=value;…} payload in the detail. */
    public void record(String agent, String kind, String payload) {
        publish(new ActivityEvent(null, 0, -1, java.time.Instant.now(), ActivityType.RECORD, agent, null, null,
                null, null, false, kind, payload));
    }

    public void error(String agent, String summary) {
        publish(ActivityEvent.of(ActivityType.ERROR, agent, summary));
    }

    @Override
    public synchronized void close() {
        closed = true;
        for (ActivitySink sink : sinks) {
            try {
                sink.close();
            } catch (Exception e) {
                System.err.println("[activity] closing " + sink.getClass().getSimpleName() + " failed: " + e);
            }
        }
    }
}
