package ca.ucalgary.seng696.snowplow.bootstrap;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Platform-level acceptance checks T3, T10 and T12 (A2 Table 10) on small scripted scenarios. */
class ScenarioAcceptanceTest {

    /**
     * T3: forecast 1.9 cm then 2.0 cm opens exactly one event at 2.0; it cannot close while a pass is
     * outstanding. T12: a required edge blocked until the end leaves the event INCOMPLETE with the
     * cause reported; fresh ice after class 2 has completed adds class-1 work, and award order is
     * checked separately from completion order.
     */
    @Test
    void triggerPermanentBlockAndLateIce() throws IOException {
        RunHarness r = RunHarness.run("--scenario", "data/test/t3-t12.json");
        assertEquals(1, r.lines("DECISION,orchestrator,", "opened event-01").size(), "one event");
        assertTrue(r.has(",3,", "DECISION,orchestrator,", "forecast 2.0 cm ≥ 2.0 cm"), "opened at tick 3, not at 1.9");
        assertFalse(r.has("DECISION,orchestrator,", "CLOSED"), "no closure with a pass outstanding");
        assertEquals("INCOMPLETE", r.metric("event.status"));
        assertTrue(r.metric("outstandingCauses").contains("blocked edge"), r.metric("outstandingCauses"));
        assertEquals("incomplete", r.metric("T1"), "class 1 cannot complete behind the block");
        int t2 = Integer.parseInt(r.metric("T2"));
        assertTrue(r.has("DECISION,orchestrator,", "ICE on edge 50 → VERIFIED"), "late ice verified");
        String iceReceipt = r.lines("RECORD,plow-", "RECEIPT", "demandId=" + iceDemand(r)).get(0);
        int iceDone = Integer.parseInt(iceReceipt.split(",")[2]);
        assertTrue(iceDone > t2, "the ice pass (class 1) completes after class 2 had finished at " + t2);
        assertEquals("0", r.metric("awardOrderViolations"), "award gate still respected");
        assertTrue(r.replayDiff().isEmpty(), r.replayDiff().toString());
        assertTrue(r.errors().isEmpty(), String.join("\n", r.errors()));
    }

    private static String iceDemand(RunHarness r) {
        String line = r.lines("RECORD,orchestrator,", "DEMAND", "cause=ice").get(0);
        return line.replaceAll(".*demandId=(demand-\\d+).*", "$1");
    }

    /** T10: a Plow joining at a tick boundary takes work; a leaving Plow's unfinished work is preserved. */
    @Test
    void plowsJoinAndLeaveAtTickBoundaries() throws IOException {
        RunHarness r = RunHarness.run("--scenario", "data/test/membership.json");
        assertTrue(r.has("DECISION,orchestrator,", "plow-4 joined the fleet"), "join noticed via the DF");
        assertTrue(r.has("DECISION,plow-3,", "left the fleet at tick 15"), "plow-3 left");
        assertTrue(r.has("DECISION,orchestrator,", "plow-3 left the fleet"), "leave noticed via the DF");
        assertTrue(r.has("RECORD,orchestrator,", "AWARD", "plowId=4"), "the new plow won work");
        assertTrue(r.has("RECORD,orchestrator,", "DISRUPTION", "kind=LEFT_FLEET"), "leaving plow's package repaired");
        assertEquals("1.000", r.metric("coverage"), "unfinished work of the leaving plow was preserved and done");
        assertEquals("CLOSED", r.metric("event.status"));
        assertTrue(r.replayDiff().isEmpty(), r.replayDiff().toString());
        assertTrue(r.errors().isEmpty(), String.join("\n", r.errors()));
    }
}
