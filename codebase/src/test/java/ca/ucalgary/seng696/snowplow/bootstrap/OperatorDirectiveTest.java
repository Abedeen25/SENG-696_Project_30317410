package ca.ucalgary.seng696.snowplow.bootstrap;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Operator input on the real platform (data/test/operator-directives.json on the test grid):
 * every directive reaches the agent that owns the decision as a FIPA-REQUEST, that agent applies
 * or refuses it, the effect shows in its behaviour, the log still replays to the final World,
 * and the saved operator script reproduces the run at a different pacing (T11 with operator
 * input).
 */
class OperatorDirectiveTest {

    @Test
    void directivesChangeAgentBehaviourAndReplayExactly() throws IOException {
        RunHarness r = RunHarness.run("--operator", "data/test/operator-directives.json");

        assertTrue(r.errors().isEmpty(), "no errors: " + r.errors());
        assertEquals("CLOSED", r.metric("event.status"));
        assertEquals("1.000", r.metric("coverage"));
        assertEquals("23", r.metric("operator.directives"));
        assertEquals("21", r.metric("operator.applied"));
        assertEquals("1", r.metric("operator.refused"));
        assertTrue(r.replayDiff().isEmpty(), "log replays to the final World: " + r.replayDiff());

        // each directive is a FIPA-REQUEST from the operator and answered by its addressee
        assertTrue(r.has("operator", "orchestrator", "REQUEST", "fipa-request", "OperatorDirective"));
        assertTrue(r.has("plow-1", "operator", "INFORM", "DirectiveResult"));
        assertTrue(r.has("plow-2", "operator", "REFUSE", "has not failed"));

        // Weather: burst and rate, official incident and its clearance, hidden hazard found by a Plow
        assertTrue(r.has("weather", "operator dir-005: 2.0 cm of extra snow over ticks 40–49"));
        assertTrue(r.has("hazard-monitor", "COLLISION from official-feed on edge 40"));
        assertTrue(r.has("orchestrator", "COLLISION on edge 40 → VERIFIED"));
        assertTrue(r.has("hazard-monitor", "official clearance of op-dir-013"));
        assertTrue(r.has("hazard-monitor", "ICE from plow-", "on edge 50"), "the hidden ice was sensed by a Plow");

        // Orchestrator: closure → repair; reopening; priority promotion → repair and re-award; policy switch; re-plan
        assertTrue(r.has("orchestrator", "operator dir-006: closed edge(s) [7, 8]"));
        assertTrue(r.has("orchestrator", "repair transaction at tick 50: closure-dir-006-e7"));
        assertTrue(r.has("orchestrator", "operator dir-015: reopened edge(s) [7, 8]"));
        assertTrue(r.has("orchestrator", "operator dir-007:", "unfinished pass(es) promoted"));
        assertTrue(r.has("orchestrator", "repair transaction at tick 25: priority-dir-007-e30"));
        assertTrue(r.has("orchestrator", "recovery of priority-dir-007-e30 complete"));
        assertTrue(r.has("orchestrator", "operator dir-018: fixed-assignment baseline from now on"));
        assertTrue(r.has("orchestrator", "operator dir-019: adaptive repair from now on"));
        assertTrue(r.has("orchestrator", "requested plan-", "(operator request)"));

        // Planner, Monitor, Orchestrator parameters
        assertTrue(r.has("planner", "operator dir-002: local search off"));
        assertTrue(r.has("hazard-monitor", "reporter weights now official 0.90, plow 0.70"));
        assertTrue(r.has("orchestrator", "hazards are verified at confidence ≥ 0.60"));

        // Plows: breakdown → repair → back in service; standby refusals; speed; a new Plow joins
        assertTrue(r.has("plow-1", "operator dir-008: broke down"));
        assertTrue(r.has("plow-1", "operator dir-009: repaired"));
        assertTrue(r.has("orchestrator", "plow-1 is back in service after repair"));
        assertTrue(r.has("plow-3", "on standby (operator)"));
        assertTrue(r.has("plow-2", "operator dir-011: speed ×1.50"));
        assertTrue(r.has("orchestrator", "plow-4 joined the fleet"));
        assertTrue(r.has("won", "plow-4") || r.has("plow-4", "won "), "the added Plow takes work");

        // the saved script replays the same run at another pacing
        RunHarness again = RunHarness.run("--operator", r.runDir.resolve("operator-script.json").toString(),
                "--tick-ms", "3");
        List<String> a = RepeatabilityTest.semantic(r);
        List<String> b = RepeatabilityTest.semantic(again);
        assertEquals(a.size(), b.size(), "same number of semantic records");
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i), b.get(i), "first difference at semantic record " + i);
        }
    }
}
