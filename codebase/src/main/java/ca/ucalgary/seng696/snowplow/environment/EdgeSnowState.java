package ca.ucalgary.seng696.snowplow.environment;

/**
 * Snow on one directed edge (A2 &sect;10.4 EdgeSnowState). Depth never negative.
 * Mutated only through {@link World} by the role that owns the change.
 */
public final class EdgeSnowState {

    private double depthCm;
    private int generation;
    private boolean thresholdArmed = true;

    public double depthCm() { return depthCm; }
    public int generation() { return generation; }
    public boolean thresholdArmed() { return thresholdArmed; }

    void addSnow(double cm) {
        if (cm < 0) {
            throw new IllegalArgumentException("negative snowfall");
        }
        depthCm += cm;
    }

    /** A completed pass leaves bare pavement (salted). */
    void clear() {
        depthCm = 0.0;
    }

    // TODO(A2 §10.5): generation increment on threshold crossing, re-arming.
}
