package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/** Storm scenario file (A2 &sect;10.6): ordered tick entries plus run horizon and seed. */
public record StormScenario(String name, long seed, int tickSeconds, int horizonTicks, List<ScenarioTick> ticks) {
}
