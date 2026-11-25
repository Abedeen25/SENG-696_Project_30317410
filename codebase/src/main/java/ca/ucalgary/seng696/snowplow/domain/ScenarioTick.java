package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/**
 * One scripted tick entry. Ticks without an entry publish zero snowfall and carry the
 * previous forecast forward (A2 UC-W1).
 */
public record ScenarioTick(int tick, double snowfallCm, Double forecastCm,
                           List<ScriptedIncident> incidents,
                           List<ScriptedClearance> clearances,
                           List<Long> breakdownPlowIds) {
}
