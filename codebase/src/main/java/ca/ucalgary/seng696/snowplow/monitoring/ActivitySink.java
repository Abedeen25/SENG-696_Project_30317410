package ca.ucalgary.seng696.snowplow.monitoring;

/** Consumer of the activity stream. Implementations must not block for long. */
public interface ActivitySink extends AutoCloseable {

    void accept(ActivityEvent event);

    @Override
    default void close() {
        // nothing by default
    }
}
