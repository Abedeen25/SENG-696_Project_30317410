package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A2 UC-W1: a tick without an entry has zero snowfall and carries the forecast forward. */
class ScenarioReaderTest {

    private final ScenarioReader reader = new ScenarioReader(new StormScenario("s", 1, 60, 100, List.of(
            new ScenarioTick(0, 0.0, 1.2, List.of(), List.of(), List.of()),
            new ScenarioTick(20, 0.4, 2.4, List.of(), List.of(), List.of()),
            new ScenarioTick(30, 0.5, null, List.of(), List.of(), List.of(2L)))));

    @Test
    void missingTickCarriesForecastForward() {
        ScenarioTick t = reader.entryAt(25);
        assertEquals(0.0, t.snowfallCm());
        assertEquals(2.4, t.forecastCm());
    }

    @Test
    void entryWithoutForecastUsesPreviousForecast() {
        ScenarioTick t = reader.entryAt(30);
        assertEquals(0.5, t.snowfallCm());
        assertEquals(2.4, t.forecastCm());
        assertEquals(List.of(2L), t.breakdownPlowIds());
    }

    @Test
    void exactEntryIsReturned() {
        assertEquals(1.2, reader.entryAt(5).forecastCm());
        assertEquals(0.4, reader.entryAt(20).snowfallCm());
    }
}
