package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Route board (A2 Table 3): validated packages and their assignments. The Orchestrator is the
 * only writer; each Plow reads its own award.
 *
 * <p>Invariants enforced here (A2 &sect;4.2, UC-O2): an award names the current plan revision
 * and an OPEN package; at most one ACTIVE assignment per package and per Plow; an assignment
 * ends once (COMPLETED, FAILED or REVOKED).</p>
 *
 * <p>TODO(A2 &sect;4.2, UC-O3): revocation during repair; keep earlier revisions as history.</p>
 */
public final class RouteBoard {

    /** Route-board status of a package. */
    public enum PackageStatus { OPEN, AWARDED, COMPLETED, FAILED, REVOKED }

    /** Rejected route-board write; the message is the policy reason. */
    public static final class BoardException extends IllegalStateException {
        public BoardException(String message) {
            super(message);
        }
    }

    private final Map<String, RoutePackage> packages = new LinkedHashMap<>();
    private final Map<String, PackageStatus> status = new LinkedHashMap<>();
    private final Map<String, Assignment> assignments = new LinkedHashMap<>();
    private String planId;
    private int revision;
    private int nextAssignment = 1;

    /** Replaces the open plan with a newer validated revision (Orchestrator only). */
    public synchronized void publishPlan(String planId, int revision, List<RoutePackage> validated) {
        if (revision <= this.revision) {
            throw new BoardException("plan revision " + revision + " is not newer than " + this.revision);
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

    /**
     * Commits one award (UC-O2 main flow). Fails without any change if the revision is stale,
     * the package is not OPEN, or either side already has an ACTIVE assignment.
     */
    public synchronized Assignment award(String packageId, int planRevision, long plowId, int tick) {
        if (planRevision != revision) {
            throw new BoardException("stale revision " + planRevision + " (board is at " + revision + ")");
        }
        if (status.get(packageId) != PackageStatus.OPEN) {
            throw new BoardException(packageId + " is " + status.get(packageId) + ", not OPEN");
        }
        if (activeForPlow(plowId).isPresent()) {
            throw new BoardException("plow " + plowId + " already holds " + activeForPlow(plowId).get().packageId());
        }
        if (activeForPackage(packageId).isPresent()) {
            throw new BoardException(packageId + " already has an active holder");
        }
        Assignment a = new Assignment(String.format("asg-%03d", nextAssignment++), packageId, plowId, tick, null,
                Assignment.Status.ACTIVE);
        assignments.put(a.assignmentId(), a);
        status.put(packageId, PackageStatus.AWARDED);
        return a;
    }

    /** Ends an ACTIVE assignment after the holder's final Contract Net result. */
    public synchronized Assignment finish(String assignmentId, boolean success, int tick) {
        Assignment a = assignments.get(assignmentId);
        if (a == null) {
            throw new BoardException("unknown assignment " + assignmentId);
        }
        if (a.status() != Assignment.Status.ACTIVE) {
            return a; // duplicate result: no additional effect
        }
        Assignment ended = new Assignment(a.assignmentId(), a.packageId(), a.plowId(), a.awardedTick(), tick,
                success ? Assignment.Status.COMPLETED : Assignment.Status.FAILED);
        assignments.put(assignmentId, ended);
        if (status.containsKey(a.packageId())) {
            status.put(a.packageId(), success ? PackageStatus.COMPLETED : PackageStatus.FAILED);
        }
        return ended;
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

    public synchronized RoutePackage pkg(String packageId) {
        return packages.get(packageId);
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

    public synchronized Assignment assignment(String assignmentId) {
        return assignments.get(assignmentId);
    }

    public synchronized Optional<Assignment> activeForPlow(long plowId) {
        return assignments.values().stream()
                .filter(a -> a.plowId() == plowId && a.status() == Assignment.Status.ACTIVE).findFirst();
    }

    public synchronized Optional<Assignment> activeForPackage(String packageId) {
        return assignments.values().stream()
                .filter(a -> a.packageId().equals(packageId) && a.status() == Assignment.Status.ACTIVE).findFirst();
    }

    /** Plows holding an ACTIVE assignment. */
    public synchronized Set<Long> busyPlows() {
        Set<Long> busy = new TreeSet<>();
        assignments.values().stream().filter(a -> a.status() == Assignment.Status.ACTIVE)
                .forEach(a -> busy.add(a.plowId()));
        return busy;
    }

    public synchronized long activeCount() {
        return assignments.values().stream().filter(a -> a.status() == Assignment.Status.ACTIVE).count();
    }
}
