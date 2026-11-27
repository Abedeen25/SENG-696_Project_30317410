package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.environment.World;

import java.util.ArrayList;
import java.util.List;

/**
 * The Weather agent's replay step (A2 &sect;8.1.1, UC-W1), free of JADE: reads one scenario tick,
 * applies its snowfall to World exactly once and creates the pass obligations of a new snow
 * generation on every required edge whose depth crossed the service threshold (A2 &sect;10.5).
 * A duplicate or older tick is a no-op (T2).
 */
public final class WeatherReplay {

    /** What one tick produced; {@code null} from {@link #replay} for a duplicate tick. */
    public record Step(ScenarioTick entry, List<Long> crossedEdges, List<ServiceDemand> newDemand) {
    }

    private final ScenarioReader scenario;
    private final World world;
    private final double thresholdCm;
    private int lastTick = -1;

    public WeatherReplay(ScenarioReader scenario, World world, double thresholdCm) {
        this.scenario = scenario;
        this.world = world;
        this.thresholdCm = thresholdCm;
    }

    public Step replay(int tick) {
        if (tick <= lastTick) {
            return null; // duplicate tick: no repeated accumulation or publication
        }
        lastTick = tick;
        ScenarioTick entry = scenario.entryAt(tick);
        List<Long> crossed = world.addSnow(entry.snowfallCm(), thresholdCm, tick);
        List<ServiceDemand> created = new ArrayList<>();
        for (long edgeId : crossed) {
            created.addAll(world.startGeneration(edgeId, tick));
        }
        return new Step(entry, crossed, created);
    }

    public int lastTick() {
        return lastTick;
    }
}
