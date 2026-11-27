package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Operator input on the Weather replay: bursts, rate, incidents and clearances (applied once). */
class WeatherReplayOperatorTest {

    @Test
    void operatorWeatherIsAddedOnTopOfTheScript() throws Exception {
        InputBundle in = InputLoader.load(Path.of("data/sample/district-grid.json"), Path.of("data/sample/fleet-3.json"),
                Path.of("data/sample/storm-6h.json"));
        ScenarioReader script = new ScenarioReader(in.scenario());
        WeatherReplay replay = new WeatherReplay(script, new World(in), 2.0);
        replay.addBurst(5, 1.0, 4);          // 0.25 cm on ticks 5..8
        replay.setRate(2.0);                 // scripted snowfall doubled
        replay.addIncident(6, new ScriptedIncident("op-dir-001", 19, HazardCategory.COLLISION, Severity.HIGH,
                DetectionSource.OFFICIAL_FEED, "reported by the operator"));
        replay.addClearance(7, new ScriptedClearance("op-dir-001", 19));
        double before = 0;
        for (int t = 0; t < 5; t++) {
            before += replay.replay(t).entry().snowfallCm();
        }
        double scripted = 0;
        for (int t = 0; t < 5; t++) {
            scripted += script.entryAt(t).snowfallCm();
        }
        assertEquals(2 * scripted, before, 1e-9, "rate applies to the scripted snowfall");
        assertEquals(2 * script.entryAt(5).snowfallCm() + 0.25, replay.replay(5).entry().snowfallCm(), 1e-9);
        WeatherReplay.Step six = replay.replay(6);
        assertEquals(1, six.entry().incidents().size());
        assertEquals("op-dir-001", six.entry().incidents().get(0).occurrenceId());
        assertEquals(1, replay.replay(7).entry().clearances().size());
        assertEquals(2 * script.entryAt(9).snowfallCm(), replay.replay(9).entry().snowfallCm(), 1e-9, "burst over");
        assertTrue(replay.replay(9) == null, "a tick is replayed once");
    }
}
