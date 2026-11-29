package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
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
    // Operator input (WeatherAgent directives): applied on top of the script.
    private double rate = 1.0;
    private final java.util.Map<Integer, Double> extraSnow = new java.util.HashMap<>();
    private final java.util.Map<Integer, List<ScriptedIncident>> extraIncidents = new java.util.HashMap<>();
    private final java.util.Map<Integer, List<ScriptedClearance>> extraClearances = new java.util.HashMap<>();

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
        ScenarioTick entry = withOperatorInput(scenario.entryAt(tick));
        List<Long> crossed = world.addSnow(entry.snowfallCm(), thresholdCm, tick);
        List<ServiceDemand> created = new ArrayList<>();
        for (long edgeId : crossed) {
            created.addAll(world.startGeneration(edgeId, tick));
        }
        return new Step(entry, crossed, created);
    }

    /** Scripted entry plus operator snowfall, rate, incidents and clearances for its tick. */
    private ScenarioTick withOperatorInput(ScenarioTick e) {
        int t = e.tick();
        double snow = e.snowfallCm() * rate + extraSnow.getOrDefault(t, 0.0);
        List<ScriptedIncident> inc = new ArrayList<>(e.incidents());
        inc.addAll(extraIncidents.getOrDefault(t, List.of()));
        List<ScriptedClearance> clr = new ArrayList<>(e.clearances());
        clr.addAll(extraClearances.getOrDefault(t, List.of()));
        return new ScenarioTick(t, Math.round(snow * 1e6) / 1e6, e.forecastCm(), inc, clr, e.breakdownPlowIds(),
                e.joinPlowIds(), e.leavePlowIds());
    }

    /** Adds {@code cm} of snow spread evenly over ticks {@code from .. from+ticks-1}. */
    public void addBurst(int from, double cm, int ticks) {
        int n = Math.max(1, ticks);
        for (int t = from; t < from + n; t++) {
            extraSnow.merge(t, cm / n, Double::sum);
        }
    }

    /** Multiplier on the scripted snowfall from now on (0 stops the scripted snow). */
    public void setRate(double r) {
        rate = r;
    }

    public double rate() {
        return rate;
    }

    /** Operator snow still to fall from {@code tick} on. */
    public double scheduledExtra(int tick) {
        return extraSnow.entrySet().stream().filter(e -> e.getKey() >= tick).mapToDouble(java.util.Map.Entry::getValue).sum();
    }

    public void addIncident(int tick, ScriptedIncident i) {
        extraIncidents.computeIfAbsent(tick, k -> new ArrayList<>()).add(i);
    }

    public void addClearance(int tick, ScriptedClearance c) {
        extraClearances.computeIfAbsent(tick, k -> new ArrayList<>()).add(c);
    }

    public int lastTick() {
        return lastTick;
    }
}
