package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Route board (A2 Table 3, &sect;4.2): every published plan revision, its packages and their
 * assignments. The Orchestrator is the only writer; each Plow reads its own award.
 *
 * <p>Invariants: an award names an OPEN package at the revision it was published in; at most one
 * ACTIVE assignment per package and per Plow; an assignment ends once (COMPLETED, FAILED or
 * REVOKED). Publishing a new revision supersedes the OPEN packages of earlier revisions
 * (adaptive re-planning) or keeps them (fixed policy); awarded packages of earlier revisions keep
 * running until they end or are revoked. Nothing is deleted: the board is also the history.</p>
 */
public final class RouteBoard {

    /** Route-board status of a package. */
    public enum PackageStatus { OPEN, AWARDED, COMPLETED, FAILED, REVOKED, SUPERSEDED }

    /** One published plan revision. */
    public record Revision(String planId, int revision, int tick, List<String> packageIds, String cause) {
    }

    /** Rejected route-board write; the message is the policy reason. */
    public static final class BoardException extends IllegalStateException {
        public BoardException(String message) {
            super(message);
        }
    }

    private final Map<String, RoutePackage> packages = new LinkedHashMap<>();
    private final Map<String, PackageStatus> status = new LinkedHashMap<>();
    private final Map<String, Integer> revisionOf = new LinkedHashMap<>();
    private final Map<String, Assignment> assignments = new LinkedHashMap<>();
    private final List<Revision> revisions = new ArrayList<>();
    private String planId;
    private int revision;
    private int nextAssignment = 1;

    /** Publishes a validated revision and supersedes the OPEN packages of earlier ones. */
    public synchronized void publishPlan(String planId, int revision, List<RoutePackage> validated) {
        publishPlan(planId, revision, validated, 0, true, "");
    }

    /**
     * Publishes a newer validated revision (Orchestrator only).
     *
     * @param supersedeOpen true: OPEN packages of earlier revisions become SUPERSEDED (their demand
     *                      is in the new plan); false: they stay OPEN (fixed-assignment baseline)
     */
    public synchronized void publishPlan(String planId, int revision, List<RoutePackage> validated, int tick,
                                         boolean supersedeOpen, String cause) {
        if (revision <= this.revision) {
            throw new BoardException("plan revision " + revision + " is not newer than " + this.revision);
        }
        if (supersedeOpen) {
            status.replaceAll((id, s) -> s == PackageStatus.OPEN ? PackageStatus.SUPERSEDED : s);
        }
        this.planId = planId;
        this.revision = revision;
        List<String> ids = new ArrayList<>();
        for (RoutePackage p : validated) {
            packages.put(p.packageId(), p);
            status.put(p.packageId(), PackageStatus.OPEN);
            revisionOf.put(p.packageId(), revision);
            ids.add(p.packageId());
        }
        revisions.add(new Revision(planId, revision, tick, List.copyOf(ids), cause));
    }

    /**
     * Commits one award (UC-O2 main flow). Fails without any change if the revision is not the
     * package's, the package is not OPEN, or either side already has an ACTIVE assignment.
     */
    public synchronized Assignment award(String packageId, int planRevision, long plowId, int tick) {
        Integer rev = revisionOf.get(packageId);
        if (rev == null || planRevision != rev) {
            throw new BoardException("stale revision " + planRevision + " for " + packageId
                    + (rev == null ? " (unknown package)" : " (published in " + rev + ")"));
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
        return end(assignmentId, success ? Assignment.Status.COMPLETED : Assignment.Status.FAILED, tick);
    }

    /** Revokes an ACTIVE assignment during repair; the holder stops at its next edge boundary. */
    public synchronized Assignment revoke(String assignmentId, int tick) {
        return end(assignmentId, Assignment.Status.REVOKED, tick);
    }

    private Assignment end(String assignmentId, Assignment.Status outcome, int tick) {
        Assignment a = assignments.get(assignmentId);
        if (a == null) {
            throw new BoardException("unknown assignment " + assignmentId);
        }
        if (a.status() != Assignment.Status.ACTIVE) {
            return a; // duplicate result: no additional effect
        }
        Assignment ended = new Assignment(a.assignmentId(), a.packageId(), a.plowId(), a.awardedTick(),
                Math.max(tick, a.awardedTick()), outcome);
        assignments.put(assignmentId, ended);
        status.put(a.packageId(), switch (outcome) {
            case COMPLETED -> PackageStatus.COMPLETED;
            case FAILED -> PackageStatus.FAILED;
            default -> PackageStatus.REVOKED;
        });
        return ended;
    }

    // ---- queries ------------------------------------------------------------------------------

    public synchronized int revision() {
        return revision;
    }

    public synchronized String planId() {
        return planId;
    }

    /** Packages of the newest revision. */
    public synchronized List<RoutePackage> packages() {
        return select(id -> revisionOf.get(id) == revision);
    }

    /** Packages that can still be awarded (OPEN, any revision). */
    public synchronized List<RoutePackage> openPackages() {
        return select(id -> status.get(id) == PackageStatus.OPEN);
    }

    /** Every package ever published, oldest revision first. */
    public synchronized List<RoutePackage> allPackages() {
        return List.copyOf(packages.values());
    }

    private List<RoutePackage> select(Predicate<String> keep) {
        return packages.keySet().stream().filter(keep).map(packages::get).toList();
    }

    public synchronized RoutePackage pkg(String packageId) {
        return packages.get(packageId);
    }

    public synchronized PackageStatus status(String packageId) {
        return status.get(packageId);
    }

    public synchronized int revisionOf(String packageId) {
        return revisionOf.getOrDefault(packageId, 0);
    }

    /** Count by status over the live packages: the newest revision plus every still-awarded package. */
    public synchronized long count(PackageStatus s) {
        return status.entrySet().stream()
                .filter(e -> revisionOf.get(e.getKey()) == revision || e.getValue() == PackageStatus.AWARDED
                        || e.getValue() == PackageStatus.OPEN)
                .filter(e -> e.getValue() == s).count();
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

    public synchronized List<Assignment> active() {
        return assignments.values().stream().filter(a -> a.status() == Assignment.Status.ACTIVE).toList();
    }

    /** Plows holding an ACTIVE assignment. */
    public synchronized Set<Long> busyPlows() {
        Set<Long> busy = new TreeSet<>();
        active().forEach(a -> busy.add(a.plowId()));
        return busy;
    }

    public synchronized long activeCount() {
        return active().size();
    }

    /** Demand ids in SERVICE steps of packages with the given status. */
    public synchronized Set<String> demandIdsOf(PackageStatus s) {
        Set<String> ids = new TreeSet<>();
        for (Map.Entry<String, PackageStatus> e : status.entrySet()) {
            if (e.getValue() == s) {
                for (RouteStep step : packages.get(e.getKey()).steps()) {
                    if (step.demandId() != null) {
                        ids.add(step.demandId());
                    }
                }
            }
        }
        return ids;
    }

    public synchronized List<Revision> revisions() {
        return List.copyOf(revisions);
    }
}
