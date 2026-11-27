package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.environment.World;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Route-board history output (A2 &sect;10.6): every package of every plan revision with its final
 * status and the full holder history (assignment, plow, award and end ticks, outcome).
 */
public final class RouteBoardHistoryWriter {

    private static final String HEADER = "revision,planId,packageId,priority,passes,distanceM,saltKg,finalStatus,"
            + "holders";

    private RouteBoardHistoryWriter() {
    }

    public static void write(Path file, World world) throws IOException {
        RouteBoard b = world.routeBoard();
        List<Assignment> asg = b.assignments();
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (RoutePackage p : b.allPackages()) {
            String holders = asg.stream().filter(a -> a.packageId().equals(p.packageId()))
                    .map(a -> a.assignmentId() + ":plow-" + a.plowId() + ":" + a.awardedTick() + "-"
                            + (a.endedTick() == null ? "" : a.endedTick()) + ":" + a.status())
                    .collect(Collectors.joining(" "));
            long passes = p.steps().stream().filter(s -> s.demandId() != null).count();
            sb.append(String.join(",", String.valueOf(b.revisionOf(p.packageId())), p.planId(), p.packageId(),
                    String.valueOf(p.priority()), String.valueOf(passes), String.valueOf(Math.round(p.distanceM())),
                    String.valueOf(Math.round(p.saltRequiredKg())), String.valueOf(b.status(p.packageId())),
                    holders.isEmpty() ? "-" : holders)).append('\n');
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }
}
