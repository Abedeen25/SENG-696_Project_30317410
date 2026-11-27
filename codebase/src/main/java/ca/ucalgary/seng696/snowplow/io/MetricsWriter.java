package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.monitoring.RunStats;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Metrics summary of a run (A2 &sect;12.3, Table 11): identity and outcome; coverage (eq. 7);
 * deadhead ratio from the Plows' odometers (eq. 8); class completion ticks T_k (eq. 9); recovery
 * ticks R_j and time to first replacement award per disruption (eq. 10); award order versus
 * completion order; planner computation and response time; ACL messages per protocol; and the
 * full configuration. Plain {@code key=value} lines so the experiment runner can read them.
 */
public final class MetricsWriter {

    private MetricsWriter() {
    }

    public static void write(Path file, String runId, String outcome, int lastTick, InputBundle in, World world,
                             RunStats stats, Map<String, String> config, Map<String, Long> messageCounts,
                             int watchdogTimeouts) throws IOException {
        StringBuilder sb = new StringBuilder();
        kv(sb, "runId", runId);
        kv(sb, "outcome", outcome);
        kv(sb, "policy", stats.policy());
        kv(sb, "lastTick", lastTick);
        kv(sb, "seed", in.scenario().seed());
        kv(sb, "fleetSize", in.fleet().size());
        kv(sb, "network", in.network().name());
        kv(sb, "scenario", in.scenario().name());
        kv(sb, "networkHash", in.networkHash());
        kv(sb, "fleetHash", in.fleetHash());
        kv(sb, "scenarioHash", in.scenarioHash());
        kv(sb, "watchdogTimeouts", watchdogTimeouts);

        sb.append("\n# event\n");
        kv(sb, "event.status", stats.eventStatus());
        kv(sb, "event.openedTick", stats.openedTick() == null ? "-" : stats.openedTick());
        kv(sb, "event.closedTick", stats.closedTick() == null ? "-" : stats.closedTick());

        sb.append("\n# coverage (eq. 7) over the full event demand, incl. snow generations and ice\n");
        List<ServiceDemand> demands = world.ledger().all();
        Map<String, ServiceReceipt> receipts = world.ledger().receipts();
        int n = demands.size();
        kv(sb, "passes.total", n);
        kv(sb, "passes.done", receipts.size());
        kv(sb, "passes.outstanding", n - receipts.size());
        kv(sb, "passes.iceDemands", demands.stream().filter(d -> d.causeHazardId() != null).count());
        kv(sb, "passes.generations", demands.stream().mapToInt(ServiceDemand::generation).max().orElse(0));
        kv(sb, "passes.promotions", world.ledger().promotions().size());
        kv(sb, "outstandingCauses", stats.outstandingCauses().isEmpty() ? "-" : stats.outstandingCauses());
        sb.append(String.format(Locale.ROOT, "coverage=%.3f%n", n == 0 ? 1.0 : (double) receipts.size() / n));

        sb.append("\n# class completion T_k (eq. 9): tick of the last pass of class k; incomplete if any remains\n");
        for (int k = 1; k <= 3; k++) {
            int cls = k;
            List<ServiceDemand> ofClass = demands.stream().filter(d -> d.effectivePriority() == cls).toList();
            String v;
            if (ofClass.isEmpty()) {
                v = "n/a";
            } else if (ofClass.stream().allMatch(d -> receipts.containsKey(d.demandId()))) {
                v = String.valueOf(ofClass.stream().mapToInt(d -> receipts.get(d.demandId()).completedTick()).max()
                        .orElse(-1));
            } else {
                v = "incomplete";
            }
            kv(sb, "T" + k, v);
        }
        stats.classCompleteFirstTick().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> kv(sb, "T" + e.getKey() + ".firstComplete", e.getValue()));

        sb.append("\n# distance (eq. 8) from the Plows' odometers, incl. recovery paths\n");
        double service = 0;
        double deadhead = 0;
        for (PlowState p : world.plowStates().values()) {
            service += p.serviceM();
            deadhead += p.deadheadM();
            sb.append(String.format(Locale.ROOT, "plow.%d=service %.1f km, deadhead %.1f km, final %s%n", p.plowId(),
                    p.serviceM() / 1000, p.deadheadM() / 1000, p.status()));
        }
        sb.append(String.format(Locale.ROOT, "distance.serviceKm=%.1f%n", service / 1000));
        sb.append(String.format(Locale.ROOT, "distance.deadheadKm=%.1f%n", deadhead / 1000));
        sb.append(String.format(Locale.ROOT, "deadheadRatio=%.3f%n",
                service + deadhead > 0 ? deadhead / (service + deadhead) : 0.0));

        sb.append("\n# allocation and repair\n");
        RouteBoard board = world.routeBoard();
        List<Assignment> asg = board.assignments();
        kv(sb, "planRevisions", board.revisions().size());
        kv(sb, "packages", board.allPackages().size());
        kv(sb, "assignments", asg.size());
        for (Assignment.Status s : Assignment.Status.values()) {
            kv(sb, "assignments." + s.name().toLowerCase(Locale.ROOT), asg.stream().filter(a -> a.status() == s).count());
        }
        kv(sb, "revocations", stats.revocations());
        kv(sb, "awardOrder", asg.stream().sorted(Comparator.comparingInt(Assignment::awardedTick)
                .thenComparing(Assignment::assignmentId))
                .map(a -> "c" + cls(board, a) + "@" + a.awardedTick()).collect(Collectors.joining(" ")));
        List<Assignment> completed = asg.stream().filter(a -> a.status() == Assignment.Status.COMPLETED)
                .sorted(Comparator.comparingInt(Assignment::endedTick).thenComparing(Assignment::assignmentId)).toList();
        kv(sb, "completionOrder", completed.stream().map(a -> "c" + cls(board, a) + "@" + a.endedTick())
                .collect(Collectors.joining(" ")));
        kv(sb, "awardOrderViolations", stats.awardOrderViolations());
        kv(sb, "completionsBeforeHigherClass", stats.completionsBeforeHigherClass());

        sb.append("\n# disruptions and recovery R_j (eq. 10); censored = not fully re-awarded by the horizon\n");
        List<RunStats.Disruption> ds = stats.disruptions();
        kv(sb, "disruptions", ds.size());
        for (RunStats.Disruption d : ds) {
            sb.append(String.format(Locale.ROOT, "disruption.%s=kind %s, tick %d, released %d, firstAward %s, R %s%n",
                    d.id, d.kind, d.tick, d.affectedDemandIds.size(),
                    d.firstAwardTicks() == null ? "-" : "+" + d.firstAwardTicks(),
                    d.recoveryTicks() == null ? (d.affectedDemandIds.isEmpty() ? "n/a" : "censored") : d.recoveryTicks()));
        }

        sb.append("\n# planner (wall clock; excluded from repeatability checks)\n");
        List<RunStats.PlannerTiming> pt = stats.plannerTimings();
        kv(sb, "planner.requests", pt.size());
        sb.append(String.format(Locale.ROOT, "planner.computeMillis.mean=%.1f%n",
                pt.stream().mapToLong(RunStats.PlannerTiming::computeMillis).average().orElse(0)));
        kv(sb, "planner.computeMillis.max", pt.stream().mapToLong(RunStats.PlannerTiming::computeMillis).max().orElse(0));
        sb.append(String.format(Locale.ROOT, "planner.responseMillis.mean=%.1f%n",
                pt.stream().mapToLong(RunStats.PlannerTiming::responseMillis).average().orElse(0)));
        kv(sb, "planner.responseMillis.max", pt.stream().mapToLong(RunStats.PlannerTiming::responseMillis).max().orElse(0));

        sb.append("\n# ACL messages delivered to application agents, by protocol\n");
        kv(sb, "messages.total", messageCounts.values().stream().mapToLong(Long::longValue).sum());
        messageCounts.forEach((k, v) -> kv(sb, "messages." + k, v));
        sb.append("\n# configuration\n");
        config.forEach((k, v) -> kv(sb, k, v));
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    private static int cls(RouteBoard board, Assignment a) {
        RoutePackage p = board.pkg(a.packageId());
        return p == null ? 0 : p.priority();
    }

    private static void kv(StringBuilder sb, String k, Object v) {
        sb.append(k).append('=').append(v).append('\n');
    }
}
