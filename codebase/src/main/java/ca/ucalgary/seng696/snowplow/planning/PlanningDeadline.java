package ca.ucalgary.seng696.snowplow.planning;

/** Cooperative wall-clock budget for one ComputePlan request (A2 &sect;5.2). */
public final class PlanningDeadline {

    private final long deadlineNanos;

    public PlanningDeadline(double seconds) {
        this.deadlineNanos = System.nanoTime() + (long) (seconds * 1e9);
    }

    public boolean expired() {
        return System.nanoTime() >= deadlineNanos;
    }

    public long remainingMillis() {
        return Math.max(0, (deadlineNanos - System.nanoTime()) / 1_000_000);
    }
}
