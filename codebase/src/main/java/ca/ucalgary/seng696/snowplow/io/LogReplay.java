package ca.ucalgary.seng696.snowplow.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Independent log reader (A2 &sect;10.6, T9): rebuilds the event demand, the service receipts and
 * the holder history of every package from the structured {@code RECORD} rows of a run's
 * {@code events.csv} alone, and checks them against what the final World wrote
 * ({@code route-board.csv} and {@code metrics.txt}). Shares no code with the writers.
 *
 * <p>Command line: {@code java … LogReplay output/<runId>} prints the reconstruction and exits
 * with 0 when it agrees with the run's outputs.</p>
 */
public final class LogReplay {

    /** One assignment as reconstructed from the log. */
    public static final class Holder {
        final String assignmentId;
        final String packageId;
        final long plowId;
        final int awardedTick;
        Integer endedTick;
        String status = "ACTIVE";

        Holder(String assignmentId, String packageId, long plowId, int awardedTick) {
            this.assignmentId = assignmentId;
            this.packageId = packageId;
            this.plowId = plowId;
            this.awardedTick = awardedTick;
        }

        String format() {
            return assignmentId + ":plow-" + plowId + ":" + awardedTick + "-" + (endedTick == null ? "" : endedTick)
                    + ":" + status;
        }
    }

    private final Map<String, String> demandCause = new LinkedHashMap<>();
    private final Map<String, String> receiptHolder = new LinkedHashMap<>();
    private final Map<String, Holder> holders = new TreeMap<>();
    private final List<String> problems = new ArrayList<>();
    private String outcome;

    public static LogReplay read(Path eventsCsv) throws IOException {
        LogReplay r = new LogReplay();
        List<List<String>> rows = parseCsv(Files.readString(eventsCsv, StandardCharsets.UTF_8));
        if (rows.isEmpty()) {
            throw new IOException("empty log " + eventsCsv);
        }
        List<String> header = rows.get(0);
        int type = header.indexOf("recordType");
        int summary = header.indexOf("summary");
        int detail = header.indexOf("detail");
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() <= detail || !"RECORD".equals(row.get(type))) {
                continue;
            }
            r.apply(row.get(summary), payload(row.get(detail)));
        }
        return r;
    }

    private void apply(String kind, Map<String, String> p) {
        switch (kind) {
            case "DEMAND" -> {
                if (demandCause.put(p.get("demandId"), p.get("cause")) != null) {
                    problems.add("demand " + p.get("demandId") + " created twice");
                }
            }
            case "RECEIPT" -> {
                String d = p.get("demandId");
                if (!demandCause.containsKey(d)) {
                    problems.add("receipt for unknown demand " + d);
                }
                if (receiptHolder.put(d, p.get("assignmentId")) != null) {
                    problems.add("demand " + d + " credited twice");
                }
            }
            case "AWARD" -> holders.put(p.get("assignmentId"), new Holder(p.get("assignmentId"), p.get("packageId"),
                    Long.parseLong(p.get("plowId")), Integer.parseInt(p.get("tick"))));
            case "PACKAGE_END" -> end(p.get("assignmentId"), p.get("outcome"), Integer.parseInt(p.get("tick")));
            case "REVOKE" -> end(p.get("assignmentId"), "REVOKED", Integer.parseInt(p.get("tick")));
            case "EVENT" -> {
                String s = p.get("status");
                if (!"OPENED".equals(s)) {
                    outcome = s;
                }
            }
            default -> {
            }
        }
    }

    private void end(String assignmentId, String status, int tick) {
        Holder h = holders.get(assignmentId);
        if (h == null) {
            problems.add("end of unknown assignment " + assignmentId);
            return;
        }
        if (!"ACTIVE".equals(h.status)) {
            problems.add(assignmentId + " ended twice");
            return;
        }
        h.status = status;
        h.endedTick = tick;
    }

    // ---- reconstruction ----------------------------------------------------------------------

    public int demandCount() {
        return demandCause.size();
    }

    public int receiptCount() {
        return receiptHolder.size();
    }

    public double coverage() {
        return demandCause.isEmpty() ? 1.0 : (double) receiptHolder.size() / demandCause.size();
    }

    public String outcome() {
        return outcome;
    }

    /** packageId → holder history, in the route-board history format. */
    public Map<String, String> holdersByPackage() {
        Map<String, String> m = new TreeMap<>();
        holders.values().stream().collect(Collectors.groupingBy(h -> h.packageId, TreeMap::new, Collectors.toList()))
                .forEach((pkg, list) -> m.put(pkg, list.stream().map(Holder::format).collect(Collectors.joining(" "))));
        return m;
    }

    /** Internal inconsistencies found while reading (duplicate credit, unknown references). */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /**
     * Compares the reconstruction with the run's {@code route-board.csv} and {@code metrics.txt};
     * returns the differences (empty when the log replays to the final World).
     */
    public List<String> compareWith(Path runDir) throws IOException {
        List<String> diff = new ArrayList<>(problems);
        Map<String, String> metrics = new LinkedHashMap<>();
        for (String line : Files.readAllLines(runDir.resolve("metrics.txt"), StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) {
                metrics.putIfAbsent(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        check(diff, "passes.total", String.valueOf(demandCount()), metrics.get("passes.total"));
        check(diff, "passes.done", String.valueOf(receiptCount()), metrics.get("passes.done"));
        if (outcome != null) {
            check(diff, "event.status", outcome, metrics.get("event.status"));
        }
        Map<String, String> board = new TreeMap<>();
        List<List<String>> rows = parseCsv(Files.readString(runDir.resolve("route-board.csv"), StandardCharsets.UTF_8));
        for (List<String> row : rows.subList(1, rows.size())) {
            if (row.size() >= 9 && !"-".equals(row.get(8))) {
                board.put(row.get(2), row.get(8));
            }
        }
        Map<String, String> replay = holdersByPackage();
        if (!board.equals(replay)) {
            for (String pkg : new java.util.TreeSet<>(union(board.keySet(), replay.keySet()))) {
                if (!Objects.equals(board.get(pkg), replay.get(pkg))) {
                    diff.add("holders of " + pkg + ": world=" + board.get(pkg) + " log=" + replay.get(pkg));
                }
            }
        }
        return diff;
    }

    private static java.util.Set<String> union(java.util.Set<String> a, java.util.Set<String> b) {
        java.util.Set<String> u = new java.util.HashSet<>(a);
        u.addAll(b);
        return u;
    }

    private static void check(List<String> diff, String what, String log, String world) {
        if (!Objects.equals(log, world)) {
            diff.add(what + ": log=" + log + " world=" + world);
        }
    }

    // ---- parsing ---------------------------------------------------------------------------------

    static Map<String, String> payload(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null) {
            return m;
        }
        for (String part : s.split(";")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                m.put(part.substring(0, eq), part.substring(eq + 1));
            }
        }
        return m;
    }

    /** RFC-4180 parser (quoted fields may contain commas, quotes and newlines). */
    static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("usage: LogReplay <run directory containing events.csv>");
            System.exit(2);
        }
        Path dir = Path.of(args[0]);
        LogReplay r = read(dir.resolve("events.csv"));
        System.out.printf("demands %d, receipts %d, coverage %.3f, assignments %d, outcome %s%n", r.demandCount(),
                r.receiptCount(), r.coverage(), r.holders.size(), r.outcome());
        List<String> diff = r.compareWith(dir);
        if (diff.isEmpty()) {
            System.out.println("log replay matches the final World (route-board.csv, metrics.txt)");
        } else {
            diff.forEach(d -> System.out.println("DIFF " + d));
        }
        System.exit(diff.isEmpty() ? 0 : 1);
    }
}
