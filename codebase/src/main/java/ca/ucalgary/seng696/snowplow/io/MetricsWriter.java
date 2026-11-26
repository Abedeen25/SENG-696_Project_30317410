package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.environment.World;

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
 * Metrics summary of a run (A2 &sect;12.3): identity, outcome, coverage, class completion ticks
 * T_k, executed distance and deadhead ratio, award and completion order, ACL messages per protocol
 * and the configuration.
 *
 * <p>TODO(A2 &sect;12.3): recovery ticks R_j (needs repair, UC-O3) and planner wall/response time.</p>
 */
public final class MetricsWriter {

    private MetricsWriter() {
    }

    public static void write(Path file, String runId, String outcome, int lastTick, InputBundle in, World world,
                             Map<String, String> config, Map<String, Long> messageCounts) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("runId=").append(runId).append('\n');
        sb.append("outcome=").append(outcome).append('\n');
        sb.append("lastTick=").append(lastTick).append('\n');
        sb.append("seed=").append(in.scenario().seed()).append('\n');
        sb.append("fleetSize=").append(in.fleet().size()).append('\n');
        sb.append("networkHash=").append(in.networkHash()).append('\n');
        sb.append("fleetHash=").append(in.fleetHash()).append('\n');
        sb.append("scenarioHash=").append(in.scenarioHash()).append('\n');

        sb.append("\n# coverage and class completion (tick of the last pass of each class)\n");
        List<ServiceDemand> demands = world.ledger().all();
        Map<String, ServiceReceipt> receipts = world.ledger().receipts();
        sb.append("passes.total=").append(demands.size()).append('\n');
        sb.append("passes.done=").append(receipts.size()).append('\n');
        sb.append(String.format(Locale.ROOT, "coverage=%.3f%n",
                demands.isEmpty() ? 0.0 : (double) receipts.size() / demands.size()));
        for (int k = 1; k <= 3; k++) {
            int cls = k;
            List<ServiceDemand> ofClass = demands.stream().filter(d -> d.effectivePriority() == cls).toList();
            if (ofClass.isEmpty()) {
                continue;
            }
            boolean all = ofClass.stream().allMatch(d -> receipts.containsKey(d.demandId()));
            sb.append('T').append(k).append('=').append(all ? String.valueOf(ofClass.stream()
                    .mapToInt(d -> receipts.get(d.demandId()).completedTick()).max().orElse(-1)) : "not reached")
                    .append('\n');
        }

        sb.append("\n# execution (completed packages)\n");
        RouteBoard board = world.routeBoard();
        List<Assignment> asg = board.assignments();
        double driven = 0;
        double service = 0;
        for (Assignment a : asg) {
            RoutePackage p = board.pkg(a.packageId());
            if (a.status() == Assignment.Status.COMPLETED && p != null) {
                driven += p.distanceM();
                service += p.steps().stream().filter(s -> s.mode() == StepMode.SERVICE)
                        .mapToDouble(s -> world.network().edge(s.edgeId()).lengthM()).sum();
            }
        }
        sb.append("assignments=").append(asg.size()).append('\n');
        for (Assignment.Status s : Assignment.Status.values()) {
            sb.append("assignments.").append(s.name().toLowerCase(Locale.ROOT)).append('=')
                    .append(asg.stream().filter(a -> a.status() == s).count()).append('\n');
        }
        sb.append(String.format(Locale.ROOT, "distanceDrivenKm=%.1f%n", driven / 1000.0));
        sb.append(String.format(Locale.ROOT, "deadheadRatio=%.3f%n", driven > 0 ? (driven - service) / driven : 0.0));
        sb.append("awardOrder=").append(asg.stream().sorted(Comparator.comparingInt(Assignment::awardedTick)
                .thenComparing(Assignment::assignmentId))
                .map(a -> a.packageId() + "@" + a.awardedTick()).collect(Collectors.joining(" "))).append('\n');
        sb.append("completionOrder=").append(asg.stream().filter(a -> a.endedTick() != null)
                .sorted(Comparator.comparingInt(Assignment::endedTick).thenComparing(Assignment::assignmentId))
                .map(a -> a.packageId() + "@" + a.endedTick()).collect(Collectors.joining(" "))).append('\n');

        sb.append("\n# ACL messages delivered to application agents, by protocol\n");
        messageCounts.forEach((k, v) -> sb.append("messages.").append(k).append('=').append(v).append('\n'));
        sb.append("\n# configuration\n");
        config.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        sb.append("\n# TODO: recovery ticks R_j, planner response time (A2 12.3)\n");
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }
}
