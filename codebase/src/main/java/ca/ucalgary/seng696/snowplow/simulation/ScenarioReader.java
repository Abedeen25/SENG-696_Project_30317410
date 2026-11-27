package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Indexed, immutable view of the storm script. A tick without an entry has zero snowfall and
 * carries the last forecast forward (A2 UC-W1 alternative flow).
 */
public final class ScenarioReader {

    private final StormScenario scenario;
    private final TreeMap<Integer, ScenarioTick> byTick = new TreeMap<>();

    public ScenarioReader(StormScenario scenario) {
        this.scenario = scenario;
        scenario.ticks().forEach(t -> byTick.put(t.tick(), t));
    }

    public StormScenario scenario() {
        return scenario;
    }

    /** Entry for {@code tick} with forecast resolved (carried forward, 0 before any forecast). */
    public ScenarioTick entryAt(int tick) {
        ScenarioTick exact = byTick.get(tick);
        double forecast = 0.0;
        for (Map.Entry<Integer, ScenarioTick> e : byTick.headMap(tick, true).descendingMap().entrySet()) {
            if (e.getValue().forecastCm() != null) {
                forecast = e.getValue().forecastCm();
                break;
            }
        }
        if (exact == null) {
            return new ScenarioTick(tick, 0.0, forecast, List.of(), List.of(), List.of());
        }
        return new ScenarioTick(tick, exact.snowfallCm(), forecast, exact.incidents(), exact.clearances(),
                exact.breakdownPlowIds(), exact.joinPlowIds(), exact.leavePlowIds());
    }

    /** Plows that join the fleet at some tick (not started at launch). */
    public List<Long> joiningPlowIds() {
        return scenario.ticks().stream().flatMap(t -> t.joinPlowIds().stream()).distinct().toList();
    }

    public List<ScriptedIncident> officialIncidentsAt(int tick) {
        return entryAt(tick).incidents().stream().filter(i -> i.detection() == DetectionSource.OFFICIAL_FEED).toList();
    }

    public List<ScriptedIncident> sensedIncidentsAt(int tick) {
        return entryAt(tick).incidents().stream().filter(i -> i.detection() == DetectionSource.PLOW_SENSOR).toList();
    }
}
