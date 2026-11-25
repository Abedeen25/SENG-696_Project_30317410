package ca.ucalgary.seng696.snowplow.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Metrics summary of a run (A2 &sect;12.3).
 *
 * <p>Currently writes the run identity, configuration and outcome only.
 * TODO(A2 &sect;12.3): coverage, deadhead ratio, class completion ticks T_k, recovery ticks R_j,
 * ACL messages per protocol and planner wall/response time.</p>
 */
public final class MetricsWriter {

    private MetricsWriter() {
    }

    public static void write(Path file, String runId, String outcome, int lastTick, InputBundle in,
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
        sb.append("\n# ACL messages delivered to application agents, by protocol\n");
        messageCounts.forEach((k, v) -> sb.append("messages.").append(k).append('=').append(v).append('\n'));
        sb.append("\n# configuration\n");
        config.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
        sb.append("\n# TODO: coverage, deadheadRatio, T1/T2/T3, recovery ticks (A2 12.3)\n");
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }
}
