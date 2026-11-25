package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Route board (A2 Table 3): validated packages and their assignments. The Orchestrator is the
 * only writer; each Plow reads its own award.
 *
 * <p>Implemented: publishing a validated plan revision. TODO(A2 &sect;4.2, UC-O2): commit award,
 * revoke, revision checks on awards, priority award gate, one ACTIVE assignment per package
 * and per Plow; keep earlier revisions as history.</p>
 */
public final class RouteBoard {

    /** Route-board status of a package. */
    public enum PackageStatus { OPEN, AWARDED, COMPLETED, FAILED, REVOKED }

    private final Map<String, RoutePackage> packages = new LinkedHashMap<>();
    private final Map<String, PackageStatus> status = new LinkedHashMap<>();
    private final Map<String, Assignment> assignments = new LinkedHashMap<>();
    private String planId;
    private int revision;

    /** Replaces the open plan with a newer validated revision (Orchestrator only). */
    public synchronized void publishPlan(String planId, int revision, List<RoutePackage> validated) {
        if (revision <= this.revision) {
            throw new IllegalStateException("plan revision " + revision + " is not newer than " + this.revision);
        }
        this.planId = planId;
        this.revision = revision;
        packages.clear();
        status.clear();
        for (RoutePackage p : validated) {
            packages.put(p.packageId(), p);
            status.put(p.packageId(), PackageStatus.OPEN);
        }
    }

    public synchronized int revision() {
        return revision;
    }

    public synchronized String planId() {
        return planId;
    }

    public synchronized List<RoutePackage> packages() {
        return List.copyOf(packages.values());
    }

    public synchronized PackageStatus status(String packageId) {
        return status.get(packageId);
    }

    public synchronized long count(PackageStatus s) {
        return status.values().stream().filter(x -> x == s).count();
    }

    public synchronized List<Assignment> assignments() {
        return List.copyOf(assignments.values());
    }
}
