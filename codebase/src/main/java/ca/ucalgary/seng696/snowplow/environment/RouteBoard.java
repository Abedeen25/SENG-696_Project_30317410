package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Route board (A2 Table 3): validated packages and their assignments. Orchestrator is the only
 * writer; each Plow reads its own award.
 *
 * <p>TODO(A2 &sect;4.2, UC-O2): commit award, revoke, revision checks, priority award gate,
 * one ACTIVE assignment per package and per Plow.</p>
 */
public final class RouteBoard {

    private final Map<String, RoutePackage> packages = new LinkedHashMap<>();
    private final Map<String, Assignment> assignments = new LinkedHashMap<>();
    private int revision;

    public synchronized int revision() {
        return revision;
    }

    public synchronized List<RoutePackage> packages() {
        return List.copyOf(packages.values());
    }

    public synchronized List<Assignment> assignments() {
        return List.copyOf(assignments.values());
    }
}
