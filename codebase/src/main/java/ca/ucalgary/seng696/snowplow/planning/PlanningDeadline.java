package ca.ucalgary.seng696.snowplow.planning;

/**
 * Cooperative wall-clock budget for one ComputePlan request (A2 &sect;5.2). The builder checks
 * it between steps; thread interruption (from a cancelled worker future) also counts as expiry.
 */
public final class PlanningDeadline {

    private final long deadlineNanos;

    public PlanningDeadline(double seconds) {
        this.deadlineNanos = System.nanoTime() + (long) (seconds * 1e9);
    }

    public boolean expired() {
        return Thread.currentThread().isInterrupted() || System.nanoTime() >= deadlineNanos;
    }

    public long remainingMillis() {
        return Math.max(0, (deadlineNanos - System.nanoTime()) / 1_000_000);
    }

    /** Thrown by the builder when the budget runs out. */
    public static final class Expired extends RuntimeException {
        public Expired() {
            super("planning time budget exceeded");
        }
    }

    public void check() {
        if (expired()) {
            throw new Expired();
        }
    }
}
