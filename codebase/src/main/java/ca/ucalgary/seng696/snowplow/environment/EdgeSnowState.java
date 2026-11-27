package ca.ucalgary.seng696.snowplow.environment;

/**
 * Snow on one directed edge (A2 &sect;10.4 EdgeSnowState, &sect;10.5). Depth never negative.
 *
 * <p>Generations: when accumulated depth crosses the service threshold while the detector is
 * armed, a new generation of pass obligations is created and the detector is disarmed. Each
 * completed pass removes its share of the depth; when no pass is outstanding the edge is bare and
 * the detector re-arms, so a still-snowy edge never recreates identical work every tick.
 * Mutated only through {@link World}.</p>
 */
public final class EdgeSnowState {

    private double depthCm;
    private int generation;
    private boolean thresholdArmed = true;

    public double depthCm() { return depthCm; }
    public int generation() { return generation; }
    public boolean thresholdArmed() { return thresholdArmed; }

    /** Adds snow; returns true when this addition crosses {@code thresholdCm} while armed. */
    boolean addSnow(double cm, double thresholdCm) {
        if (cm < 0) {
            throw new IllegalArgumentException("negative snowfall");
        }
        depthCm += cm;
        return thresholdArmed && depthCm >= thresholdCm - 1e-9;
    }

    /** A new generation of passes now covers this snow. */
    int startGeneration() {
        generation++;
        thresholdArmed = false;
        return generation;
    }

    /** One of {@code outstandingBefore} passes completed: remove its share of the depth. */
    void passCompleted(int outstandingBefore) {
        if (outstandingBefore <= 1) {
            depthCm = 0.0;
            thresholdArmed = true;
        } else {
            depthCm = depthCm * (outstandingBefore - 1) / outstandingBefore;
        }
    }
}
