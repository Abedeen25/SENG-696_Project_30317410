package ca.ucalgary.seng696.snowplow.bootstrap;

import ca.ucalgary.seng696.snowplow.io.LogReplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs the real JADE platform headless at full speed and reads back its outputs. */
final class RunHarness {

    private static final AtomicInteger PORT = new AtomicInteger(1500);

    final Path outDir;
    final Path runDir;
    final List<String> log;
    final Map<String, String> metrics;

    private RunHarness(Path outDir, Path runDir) throws IOException {
        this.outDir = outDir;
        this.runDir = runDir;
        this.log = Files.readAllLines(runDir.resolve("events.csv"), StandardCharsets.UTF_8);
        this.metrics = new LinkedHashMap<>();
        for (String line : Files.readAllLines(runDir.resolve("metrics.txt"), StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                metrics.putIfAbsent(line.substring(0, eq), line.substring(eq + 1));
            }
        }
    }

    static RunHarness run(String... args) throws IOException {
        Path out = Files.createTempDirectory("snowplow-it");
        // The tests run on the 5 x 5 test grid (the window's default is the Beltline district);
        // later arguments override these.
        List<String> all = new ArrayList<>(List.of("--headless", "--tick-ms", "0", "--port",
                String.valueOf(PORT.getAndIncrement()), "--out", out.toString(),
                "--network", "data/sample/district-grid.json", "--fleet", "data/sample/fleet-3.json",
                "--scenario", "data/sample/storm-6h.json"));
        all.addAll(List.of(args));
        int code = Main.run(all.toArray(new String[0]), false);
        assertEquals(0, code, "run exit code");
        Path runDir;
        try (Stream<Path> s = Files.list(out)) {
            runDir = s.filter(p -> Files.exists(p.resolve("events.csv"))).findFirst().orElseThrow();
        }
        return new RunHarness(out, runDir);
    }

    /** Log lines that contain all fragments. */
    List<String> lines(String... fragments) {
        return log.stream().filter(l -> {
            for (String f : fragments) {
                if (!l.contains(f)) {
                    return false;
                }
            }
            return true;
        }).toList();
    }

    boolean has(String... fragments) {
        return !lines(fragments).isEmpty();
    }

    List<String> errors() {
        return lines(",ERROR,");
    }

    String metric(String key) {
        return metrics.get(key);
    }

    List<String> replayDiff() throws IOException {
        return LogReplay.read(runDir.resolve("events.csv")).compareWith(runDir);
    }
}
