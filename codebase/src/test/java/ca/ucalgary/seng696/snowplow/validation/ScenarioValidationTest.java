package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import ca.ucalgary.seng696.snowplow.validation.InputValidationException;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A2 T1, scenario references: every edge and Plow reference must exist; ids and ticks are ordered. */
class ScenarioValidationTest {

    private final InputBundle sample = InputLoader.load(Path.of("data/sample/district-grid.json"),
            Path.of("data/sample/fleet-3.json"), Path.of("data/sample/storm-6h.json"));

    ScenarioValidationTest() throws Exception {
    }

    private List<String> check(ScenarioTick... ticks) {
        return InputValidator.checkScenario(new StormScenario("t", 1, 60, 100, List.of(ticks)), sample.network(),
                sample.fleet());
    }

    private static ScriptedIncident incident(String id, long edge) {
        return new ScriptedIncident(id, edge, HazardCategory.ICE, Severity.HIGH, DetectionSource.PLOW_SENSOR, "");
    }

    @Test
    void allShippedScenariosLoad() throws Exception {
        for (String s : List.of("data/sample/storm-6h.json", "data/sample/calm-6h.json", "data/test/t3-t12.json",
                "data/test/membership.json")) {
            InputLoader.load(Path.of("data/sample/district-grid.json"), Path.of("data/sample/fleet-3.json"), Path.of(s));
        }
        InputBundle d = InputLoader.load(Path.of("data/calgary/beltline-district.json"),
                Path.of("data/sample/fleet-6.json"), Path.of("data/calgary/storm-6h.json"));
        assertTrue(d.network().edges().size() >= 280 && d.network().edges().size() <= 320,
                "representative district has about 300 directed edges");
    }

    @Test
    void unknownEdgeAndPlowReferencesRejected() {
        List<String> p = check(new ScenarioTick(1, 0, null, List.of(incident("a", 9999)), List.of(), List.of(42L)));
        assertTrue(p.stream().anyMatch(s -> s.contains("unknown edge 9999")), p::toString);
        assertTrue(p.stream().anyMatch(s -> s.contains("breakdown of unknown plow 42")), p::toString);
    }

    @Test
    void duplicateOccurrenceAndDecreasingTicksRejected() {
        List<String> p = check(new ScenarioTick(5, 0, null, List.of(incident("a", 15)), List.of(), List.of()),
                new ScenarioTick(4, 0, null, List.of(incident("a", 15)), List.of(), List.of()));
        assertTrue(p.stream().anyMatch(s -> s.contains("strictly increasing")), p::toString);
        assertTrue(p.stream().anyMatch(s -> s.contains("duplicate occurrence id a")), p::toString);
    }

    @Test
    void clearanceOfUnknownOccurrenceAndNegativeSnowRejected() {
        List<String> p = check(new ScenarioTick(1, -0.5, null, List.of(), List.of(new ScriptedClearance("x", 15)),
                List.of()));
        assertTrue(p.stream().anyMatch(s -> s.contains("negative snowfall")), p::toString);
        assertTrue(p.stream().anyMatch(s -> s.contains("clearance of unknown")), p::toString);
    }

    @Test
    void membershipChangesAreChecked() {
        List<String> p = check(new ScenarioTick(1, 0, null, List.of(), List.of(), List.of(), List.of(2L), List.of()),
                new ScenarioTick(2, 0, null, List.of(), List.of(), List.of(), List.of(), List.of(9L)));
        assertTrue(p.stream().anyMatch(s -> s.contains("plow 2 cannot join")), p::toString);
        assertTrue(p.stream().anyMatch(s -> s.contains("unknown plow 9 cannot leave")), p::toString);
        assertTrue(check(new ScenarioTick(1, 0, null, List.of(), List.of(), List.of(), List.of(4L), List.of()),
                new ScenarioTick(2, 0, null, List.of(), List.of(), List.of(4L), List.of(), List.of(4L))).isEmpty(),
                "a joined plow can later break down or leave");
    }

    @Test
    void invalidEnumInFileRejectedBeforeAgentsStart() throws Exception {
        Path bad = Files.createTempFile("bad-storm", ".json");
        Files.writeString(bad, """
                {"formatVersion":1,"name":"bad","seed":1,"tickSeconds":60,"horizonTicks":10,"ticks":[
                 {"tick":1,"snowfallCm":0.1,"incidents":[{"occurrenceId":"o","edgeId":15,"category":"VOLCANO",
                  "severity":"HIGH","detection":"PLOW_SENSOR","note":""}]}]}""");
        InputValidationException e = assertThrows(InputValidationException.class, () -> InputLoader.load(
                Path.of("data/sample/district-grid.json"), Path.of("data/sample/fleet-3.json"), bad));
        assertTrue(e.getMessage().contains("invalid category"), e.getMessage());
        assertEquals(3, sample.fleet().size());
        FleetConfig f = sample.fleet();
        assertTrue(f.capacityKg() > 0);
    }
}
