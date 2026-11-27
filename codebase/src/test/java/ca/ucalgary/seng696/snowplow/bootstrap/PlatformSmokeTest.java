package ca.ucalgary.seng696.snowplow.bootstrap;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The whole system on the sample storm (A2 &sect;12.5 demonstration as a test): startup and DF
 * registration, threshold-triggered event, validated plan, Contract Net awards, service passes and
 * a depot refill, new snow generations, black ice sensed by a Plow, a stalled vehicle from the
 * official feed with its clearance, a Plow breakdown, residual re-planning and re-auction, guarded
 * closure, metrics and a log that replays to the final World (T8, T9). Also renders the GUI.
 */
class PlatformSmokeTest {

    @Test
    void sixHourStormRunsToClosureWithEveryDisruptionRepaired() throws IOException {
        RunHarness r = RunHarness.run("--snapshot", System.getProperty("java.io.tmpdir") + "/snowplow-smoke.png");
        assertTrue(Files.size(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"), "snowplow-smoke.png")) > 10_000,
                "network snapshot rendered");

        for (String agent : new String[]{"weather", "planner", "hazard-monitor", "plow-1", "plow-2", "plow-3", "orchestrator"}) {
            assertTrue(r.has("LIFECYCLE," + agent + ",", "registered"), agent + " registered with the DF");
        }
        assertTrue(r.has("DECISION,orchestrator,", "opened event-01"), "event opened at the trigger");
        assertEquals(1, r.lines("DECISION,orchestrator,", "opened event-01").size(), "exactly one event");
        assertTrue(r.has("MESSAGE,planner,orchestrator,INFORM,fipa-request", "PlanReady"), "validated plan");
        assertTrue(r.has("MESSAGE,orchestrator,plow-1,ACCEPT-PROPOSAL,fipa-contract-net", "asg-001"), "first award");
        assertTrue(r.has("MESSAGE,plow-1,orchestrator,INFORM,snow-progress-v1", "AtNode"), "progress with position");
        assertTrue(r.has("refilling salt at the depot first"), "a depot refill happened");
        assertTrue(r.has("DECISION,weather,", "new generation"), "snow generations created new work");

        // 1. black ice sensed by a Plow → verified → one class-1 pass → resolved after service
        assertTrue(r.has("MESSAGE,", "hazard-monitor,INFORM,snow-observation-v1", "ICE"), "ice observation sent");
        assertTrue(r.has("DECISION,orchestrator,", "ICE on edge 15 → VERIFIED"), "ice verified");
        assertEquals("1", r.metric("passes.iceDemands"), "exactly one ice pass");
        assertTrue(r.has("DECISION,orchestrator,", "RESOLVED (its ice pass"), "ice resolved by its service pass");
        // 2. stalled vehicle from the official feed → block → revocation → clearance lifts the block
        assertTrue(r.has("DECISION,orchestrator,", "STALLED_VEHICLE on edge 4 → VERIFIED"), "block verified");
        assertTrue(r.has("RECORD,orchestrator,", "OVERRIDE", "kind=BLOCK;action=APPLY"), "block applied");
        assertTrue(r.has("RECORD,orchestrator,", "OVERRIDE", "action=END"), "block lifted after clearance");
        // 3. breakdown → failure with unfinished work → residual re-plan
        assertTrue(r.has("DECISION,plow-2,", "scripted breakdown at tick 200"), "plow-2 broke down");
        assertTrue(r.has("RECORD,orchestrator,", "DISRUPTION", "kind=BREAKDOWN"), "breakdown repaired");
        assertTrue(r.has("DECISION,orchestrator,", "repair transaction"), "repair transaction ran");

        assertEquals("CLOSED", r.metric("event.status"), "event closed");
        assertEquals("1.000", r.metric("coverage"), "every pass of the event done");
        assertEquals("0", r.metric("awardOrderViolations"), "award gate respected (FR6)");
        assertEquals("0", r.metric("watchdogTimeouts"), "every phase settled");
        assertTrue(r.replayDiff().isEmpty(), "log replays to the final World (T9): " + r.replayDiff());
        assertTrue(r.errors().isEmpty(), "no ERROR records:\n" + String.join("\n", r.errors()));
    }
}
