package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** T2 (one publication per tick, snow applied once) and the snow-generation model of A2 §10.5. */
class WeatherReplayTest {

    private static ScenarioReader script(double perTick, int ticks) {
        List<ScenarioTick> t = new ArrayList<>();
        for (int i = 0; i < ticks; i++) {
            t.add(new ScenarioTick(i, perTick, i == 0 ? 2.5 : null, List.of(), List.of(), List.of()));
        }
        return new ScenarioReader(new StormScenario("t", 1, 60, ticks, t));
    }

    @Test
    void sameTickTwiceIsAppliedAndPublishedOnce() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        World w = new World(in);
        WeatherReplay replay = new WeatherReplay(script(0.4, 10), w, 2.0);
        assertNotNull(replay.replay(3));
        assertNull(replay.replay(3), "duplicate tick: no second publication");
        assertNull(replay.replay(2), "older tick: no replay");
        assertEquals(0.4, w.totalSnowfallCm(), 1e-9, "snowfall applied once");
    }

    @Test
    void crossingTheThresholdCreatesOneGenerationUntilTheEdgeIsCleared() throws Exception {
        InputBundle in = PlanningFixtures.sample();
        World w = new World(in);
        List<ServiceDemand> initial = w.openEvent("event-01", 0);
        WeatherReplay replay = new WeatherReplay(script(0.5, 20), w, 2.0);
        int created = 0;
        for (int t = 0; t < 8; t++) {
            created += replay.replay(t).newDemand().size();
        }
        assertEquals(0, created, "edges covered by generation 1 are disarmed: no duplicate work every tick");
        // Clear one edge completely, then let snow fall again.
        ServiceDemand d = initial.get(0);
        for (ServiceDemand x : w.ledger().outstandingOn(d.edgeId())) {
            assertNotNull(w.commitService(1, "asg-x", "pkg-x", 0, x.demandId(), 8));
        }
        assertEquals(0.0, w.depthCm(d.edgeId()), 1e-9, "bare after its last pass");
        List<ServiceDemand> second = new ArrayList<>();
        for (int t = 8; t < 20; t++) {
            second.addAll(replay.replay(t).newDemand());
        }
        assertTrue(second.stream().allMatch(x -> x.edgeId() == d.edgeId()), "only the re-armed edge regenerates");
        assertEquals(in.network().edge(d.edgeId()).basePasses(), second.size(), "one new generation of its passes");
        assertEquals(2, second.get(0).generation());
    }
}
