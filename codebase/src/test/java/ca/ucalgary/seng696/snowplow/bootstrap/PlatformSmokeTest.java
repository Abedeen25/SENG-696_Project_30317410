package ca.ucalgary.seng696.snowplow.bootstrap;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Boots the real JADE platform headless with the sample inputs and checks, from the CSV log,
 * that every agent registered, both weather subscriptions were accepted, the event opened at
 * the forecast trigger and the RequestPlan conversation delivered a validated plan.
 */
class PlatformSmokeTest {

    @Test
    void platformBootsAndAgentsConverse() throws IOException {
        Path out = Files.createTempDirectory("snowplow-smoke");
        Path png = out.resolve("monitor.png");
        int code = Main.run(new String[]{"--headless", "--ticks", "40", "--tick-ms", "5", "--port", "1299",
                "--out", out.toString(), "--snapshot", png.toString()}, false);
        assertEquals(0, code, "run exit code");

        Path csv;
        try (Stream<Path> s = Files.walk(out)) {
            csv = s.filter(p -> p.getFileName().toString().equals("events.csv")).findFirst().orElseThrow();
        }
        List<String> log = Files.readAllLines(csv);
        assertTrue(Files.exists(out.resolve("snowplow.db")), "SQLite store written");
        // The monitor (district map + route board, and the ACL message tab) renders off-screen.
        assertTrue(Files.size(png) > 10_000, "map snapshot rendered");
        assertTrue(Files.size(out.resolve("monitor-messages.png")) > 10_000, "messages snapshot rendered");

        for (String agent : List.of("weather", "planner", "hazard-monitor", "plow-1", "plow-2", "plow-3", "orchestrator")) {
            assertTrue(contains(log, "LIFECYCLE," + agent + ",", "registered"), agent + " registered with DF");
        }
        assertTrue(contains(log, "DECISION,weather,", "subscription from orchestrator"), "orchestrator subscribed");
        assertTrue(contains(log, "DECISION,weather,", "subscription from hazard-monitor"), "monitor subscribed");
        assertTrue(contains(log, "DECISION,orchestrator,", "opened event-01"), "event opened at trigger");
        assertTrue(contains(log, "MESSAGE,orchestrator,planner,REQUEST,fipa-request", "ComputePlan"), "plan requested");
        assertTrue(contains(log, "MESSAGE,planner,orchestrator,AGREE,fipa-request", ""), "planner agreed");
        assertTrue(contains(log, "DECISION,planner,", "validated package"), "planner built a validated plan");
        assertTrue(contains(log, "MESSAGE,planner,orchestrator,INFORM,fipa-request", "PlanReady"), "PlanReady sent");
        assertTrue(contains(log, "DECISION,orchestrator,", "plan-01 accepted"), "plan published on route board");
        assertTrue(log.stream().noneMatch(l -> l.contains(",ERROR,")), "no ERROR records:\n" + String.join("\n",
                log.stream().filter(l -> l.contains(",ERROR,")).toList()));
    }

    private static boolean contains(List<String> log, String prefix, String text) {
        return log.stream().anyMatch(l -> l.contains(prefix) && l.contains(text));
    }
}
