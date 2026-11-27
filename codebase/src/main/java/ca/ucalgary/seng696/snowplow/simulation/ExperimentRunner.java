package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.io.LogReplay;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Experiment matrix of A2 &sect;12.2-12.3 (Table 11): adaptive repair versus the fixed-assignment
 * baseline, with 3 and 6 Plows, on the disrupted storm and on the no-disruption control. Every
 * run is a separate headless JVM ({@code Main --tick-ms 0}) on the same network, seed and scenario,
 * so runs cannot influence each other. Each run's log is replayed independently (T9). Writes
 * {@code summary.csv} and {@code summary.md} into the output directory.
 *
 * <p>Usage: {@code scripts/experiments.sh [--out DIR] [--network FILE] [--storm FILE] [--calm FILE]
 * [--fleets 3,6] [--policies adaptive,fixed]}</p>
 */
public final class ExperimentRunner {

    private record Run(String scenarioTag, Path scenario, String policy, int plows) {
        String tag() {
            return scenarioTag + "-" + policy + "-" + plows;
        }
    }

    private ExperimentRunner() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = new LinkedHashMap<>(Map.of(
                "--out", "output/experiments",
                "--network", "data/sample/district-grid.json",
                "--storm", "data/sample/storm-6h.json",
                "--calm", "data/sample/calm-6h.json",
                "--fleets", "3,6",
                "--policies", "adaptive,fixed"));
        for (int i = 0; i + 1 < args.length; i += 2) {
            if (!opt.containsKey(args[i])) {
                System.err.println("unknown option " + args[i]);
                System.exit(2);
            }
            opt.put(args[i], args[i + 1]);
        }
        Path out = Path.of(opt.get("--out"));
        Files.createDirectories(out);
        List<Run> runs = new ArrayList<>();
        for (String policy : opt.get("--policies").split(",")) {
            for (String fleet : opt.get("--fleets").split(",")) {
                int n = Integer.parseInt(fleet.trim());
                runs.add(new Run("storm", Path.of(opt.get("--storm")), policy.trim(), n));
                runs.add(new Run("calm", Path.of(opt.get("--calm")), policy.trim(), n));
            }
        }
        List<Map<String, String>> results = new ArrayList<>();
        int port = 1400;
        for (Run r : runs) {
            System.out.printf("%-26s ", r.tag());
            System.out.flush();
            long t0 = System.nanoTime();
            Path dir = out.resolve(r.tag());
            int code = launch(r, opt.get("--network"), dir, port++);
            double secs = (System.nanoTime() - t0) / 1e9;
            Map<String, String> m = new LinkedHashMap<>();
            m.put("run", r.tag());
            m.put("scenario", r.scenarioTag());
            m.put("policy", r.policy());
            m.put("plows", String.valueOf(r.plows()));
            Path runDir = latestRun(dir);
            if (code != 0 || runDir == null) {
                m.put("outcome", "FAILED (exit " + code + ")");
                results.add(m);
                System.out.println("failed (exit " + code + ")");
                continue;
            }
            Map<String, String> metrics = readMetrics(runDir.resolve("metrics.txt"));
            for (String k : List.of("outcome", "coverage", "passes.total", "passes.done", "T1", "T2", "T3",
                    "deadheadRatio", "distance.serviceKm", "distance.deadheadKm", "revocations", "planRevisions",
                    "assignments", "awardOrderViolations", "completionsBeforeHigherClass", "messages.total",
                    "messages.fipa-contract-net", "planner.responseMillis.mean", "event.closedTick")) {
                m.put(k, metrics.getOrDefault(k, "-"));
            }
            m.put("recovery", recovery(metrics));
            List<String> diff = LogReplay.read(runDir.resolve("events.csv")).compareWith(runDir);
            m.put("replay", diff.isEmpty() ? "ok" : "DIFF " + diff.size());
            m.put("wallSeconds", String.format(Locale.ROOT, "%.1f", secs));
            results.add(m);
            System.out.printf("%s, coverage %s, deadhead %s, R %s, replay %s (%.1f s)%n", shortOutcome(m.get("outcome")),
                    m.get("coverage"), m.get("deadheadRatio"), m.get("recovery"), m.get("replay"), secs);
        }
        writeCsv(out.resolve("summary.csv"), results);
        writeMarkdown(out.resolve("summary.md"), results, opt);
        System.out.println("summary: " + out.resolve("summary.md") + ", " + out.resolve("summary.csv"));
    }

    private static int launch(Run r, String network, Path dir, int port) throws IOException, InterruptedException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        List<String> cmd = new ArrayList<>(List.of(java, "-cp", System.getProperty("java.class.path"),
                "ca.ucalgary.seng696.snowplow.bootstrap.Main", "--headless", "--tick-ms", "0",
                "--port", String.valueOf(port), "--out", dir.toString(), "--network", network,
                "--plows", String.valueOf(r.plows()), "--scenario", r.scenario().toString(),
                "--set", "allocation.policy=" + r.policy()));
        Files.createDirectories(dir);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true)
                .redirectOutput(dir.resolve("console.log").toFile()).start();
        return p.waitFor();
    }

    private static Path latestRun(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> Files.exists(p.resolve("metrics.txt"))).max(Path::compareTo).orElse(null);
        }
    }

    static Map<String, String> readMetrics(Path file) throws IOException {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                m.putIfAbsent(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return m;
    }

    /** "R" per disruption: ticks to the last replacement award, "c" when censored. */
    private static String recovery(Map<String, String> metrics) {
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> e : metrics.entrySet()) {
            if (e.getKey().startsWith("disruption.")) {
                String v = e.getValue();
                String kind = v.replaceAll("kind (\\w+).*", "$1").toLowerCase(Locale.ROOT);
                String r = v.replaceAll(".*R (\\S+)$", "$1");
                if (!r.equals("n/a")) {
                    parts.add(kind + ":" + (r.equals("censored") ? "c" : r));
                }
            }
        }
        return parts.isEmpty() ? "-" : String.join(" ", parts);
    }

    private static String shortOutcome(String o) {
        return o == null ? "-" : o.length() > 40 ? o.substring(0, 40) + "…" : o;
    }

    private static final String[] COLUMNS = {"run", "scenario", "policy", "plows", "outcome", "coverage",
            "passes.total", "passes.done", "T1", "T2", "T3", "deadheadRatio", "distance.serviceKm", "distance.deadheadKm",
            "recovery", "revocations", "planRevisions", "assignments", "awardOrderViolations",
            "completionsBeforeHigherClass", "messages.total", "messages.fipa-contract-net",
            "planner.responseMillis.mean", "event.closedTick", "replay", "wallSeconds"};

    private static void writeCsv(Path file, List<Map<String, String>> rows) throws IOException {
        StringBuilder sb = new StringBuilder(String.join(",", COLUMNS)).append('\n');
        for (Map<String, String> r : rows) {
            List<String> cells = new ArrayList<>();
            for (String c : COLUMNS) {
                String v = r.getOrDefault(c, "");
                cells.add(v.contains(",") || v.contains(" ") ? '"' + v.replace("\"", "\"\"") + '"' : v);
            }
            sb.append(String.join(",", cells)).append('\n');
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void writeMarkdown(Path file, List<Map<String, String>> rows, Map<String, String> opt)
            throws IOException {
        StringBuilder sb = new StringBuilder("# Experiment summary\n\n");
        sb.append("Network `").append(opt.get("--network")).append("`, storm `").append(opt.get("--storm"))
                .append("`, control `").append(opt.get("--calm")).append("`.\n\n");
        sb.append("| Scenario | Policy | Plows | Outcome | Coverage | Passes | T1 | T2 | T3 | Deadhead | R_j (ticks) | "
                + "Revoked | Plans | ACL msgs | Replay |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (Map<String, String> r : rows) {
            String outcome = r.getOrDefault("outcome", "-");
            sb.append(String.format("| %s | %s | %s | %s | %s | %s/%s | %s | %s | %s | %s | %s | %s | %s | %s | %s |%n",
                    r.get("scenario"), r.get("policy"), r.get("plows"),
                    outcome.startsWith("INCOMPLETE") ? "INCOMPLETE" : outcome, r.getOrDefault("coverage", "-"),
                    r.getOrDefault("passes.done", "-"), r.getOrDefault("passes.total", "-"), r.getOrDefault("T1", "-"),
                    r.getOrDefault("T2", "-"), r.getOrDefault("T3", "-"), r.getOrDefault("deadheadRatio", "-"), r.getOrDefault("recovery", "-"),
                    r.getOrDefault("revocations", "-"), r.getOrDefault("planRevisions", "-"),
                    r.getOrDefault("messages.total", "-"), r.getOrDefault("replay", "-")));
        }
        sb.append("\nR_j: ticks from verification/failure to the last replacement award of the released work "
                + "(c = censored: not re-awarded by the horizon). T_k: tick of the last class-k pass "
                + "(\"incomplete\" if any remains). Coverage counts every pass created during the event.\n");
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }
}
