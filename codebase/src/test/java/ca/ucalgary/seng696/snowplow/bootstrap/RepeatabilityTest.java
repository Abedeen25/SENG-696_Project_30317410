package ca.ucalgary.seng696.snowplow.bootstrap;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T11: the same scenario and seed with a different wall-clock pacing give the same semantic log,
 * with 3 and with 6 Plows. Semantic log = decisions, structured records and application messages
 * per tick, with wall timestamps, run ids and measured milliseconds removed; records within one
 * tick are compared as a set (agents act concurrently inside a phase). Fleet size alone changes
 * the outcome.
 */
class RepeatabilityTest {

    @Test
    void pacingDoesNotChangeTheRunWithThreePlows() throws IOException {
        compare("3");
    }

    @Test
    void pacingDoesNotChangeTheRunWithSixPlows() throws IOException {
        compare("6");
    }

    private static void compare(String plows) throws IOException {
        RunHarness fast = RunHarness.run("--plows", plows);
        RunHarness paced = RunHarness.run("--plows", plows, "--tick-ms", "3");
        List<String> a = semantic(fast);
        List<String> b = semantic(paced);
        assertEquals(a.size(), b.size(), "same number of semantic records");
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i), b.get(i), "first difference at semantic record " + i);
        }
        assertEquals(fast.metric("coverage"), paced.metric("coverage"));
        assertTrue(fast.replayDiff().isEmpty() && paced.replayDiff().isEmpty());
    }

    static List<String> semantic(RunHarness r) throws IOException {
        String text = Files.readString(r.runDir.resolve("events.csv"), StandardCharsets.UTF_8);
        String runId = r.runDir.getFileName().toString();
        List<String> out = new ArrayList<>();
        List<String> tick = new ArrayList<>();
        int current = Integer.MIN_VALUE;
        for (List<String> row : LogReplayAccess.rows(text)) {
            if (row.size() < 13 || row.get(0).equals("runId")) {
                continue;
            }
            int t = Integer.parseInt(row.get(2));
            String type = row.get(4);
            boolean platform = Boolean.parseBoolean(row.get(10));
            if (t < 0 || platform || !(type.equals("DECISION") || type.equals("RECORD") || type.equals("MESSAGE")
                    || type.equals("ERROR"))) {
                continue;
            }
            if (t != current) {
                tick.sort(null);
                out.addAll(tick);
                tick.clear();
                current = t;
            }
            String body = String.join("|", type, row.get(5), row.get(6), row.get(7), row.get(8), row.get(9),
                    type.equals("MESSAGE") ? row.get(12) : row.get(11) + "|" + row.get(12));
            body = body.replace(runId, "RUN")
                    .replaceAll("\\d+ ms", "N ms")
                    .replaceAll("computeMillis[ =]\\d+", "computeMillis N");
            tick.add(t + "|" + body);
        }
        tick.sort(null);
        out.addAll(tick);
        return out;
    }

    /** Uses the replay's CSV parser (package-private) through a tiny bridge. */
    private static final class LogReplayAccess {
        static List<List<String>> rows(String text) {
            return ca.ucalgary.seng696.snowplow.io.LogReplayBridge.parse(text);
        }
    }
}
