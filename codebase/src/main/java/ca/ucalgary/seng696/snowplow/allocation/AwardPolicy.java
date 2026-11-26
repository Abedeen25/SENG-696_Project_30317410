package ca.ucalgary.seng696.snowplow.allocation;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard.PackageStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The Orchestrator's allocation rules (A2 &sect;2, UC-O2), kept free of JADE so they can be tested
 * directly:
 * <ul>
 *   <li>{@link #next}: which package to auction next. Packages go in (priority, package id) order,
 *       one auction at a time. The priority award gate (FR6): a class-k package is announced only
 *       after every higher-priority package has been awarded; a higher-priority package that got no
 *       bids keeps the gate closed for lower classes.</li>
 *   <li>{@link #choose}: winner selection. Discards stale, infeasible and busy bids; minimum cost
 *       wins; equal costs go to the lower numeric Plow ID (never message arrival order).</li>
 * </ul>
 */
public final class AwardPolicy {

    private AwardPolicy() {
    }

    /** One decoded proposal. */
    public record Offer(long plowId, String packageId, int planRevision, double costM, boolean feasible,
                        boolean requiresRefill) {
    }

    /** Winner (null if none) and the reason each discarded offer was set aside. */
    public record Selection(Offer winner, List<String> discarded, boolean tieBroken) {
    }

    /**
     * The next package to announce, or {@code blockedBy} when the award gate is closed by an
     * unawarded higher-priority package that is waiting for an available Plow.
     */
    public record Candidate(RoutePackage pkg, RoutePackage blockedBy) {
        public static final Candidate NONE = new Candidate(null, null);
    }

    public static Candidate next(List<RoutePackage> packages, Function<String, PackageStatus> status,
                                 Set<String> waiting) {
        List<RoutePackage> ordered = new ArrayList<>(packages);
        ordered.sort(Comparator.comparingInt(RoutePackage::priority).thenComparing(RoutePackage::packageId));
        RoutePackage gate = null;
        for (RoutePackage p : ordered) {
            if (status.apply(p.packageId()) != PackageStatus.OPEN) {
                continue;
            }
            if (gate != null && p.priority() > gate.priority()) {
                return new Candidate(null, gate);
            }
            if (waiting.contains(p.packageId())) {
                if (gate == null) {
                    gate = p;
                }
                continue;
            }
            return new Candidate(p, null);
        }
        return Candidate.NONE;
    }

    public static Selection choose(String packageId, int planRevision, Collection<Offer> offers, Set<Long> busyPlows) {
        List<String> discarded = new ArrayList<>();
        List<Offer> valid = new ArrayList<>();
        for (Offer o : offers) {
            String why = null;
            if (!packageId.equals(o.packageId())) {
                why = "bid names " + o.packageId();
            } else if (o.planRevision() != planRevision) {
                why = "stale revision " + o.planRevision();
            } else if (!o.feasible() || !Double.isFinite(o.costM()) || o.costM() < 0) {
                why = "infeasible bid";
            } else if (busyPlows.contains(o.plowId())) {
                why = "already holds an active package";
            }
            if (why == null) {
                valid.add(o);
            } else {
                discarded.add("plow-" + o.plowId() + ": " + why);
            }
        }
        valid.sort(Comparator.comparingDouble(Offer::costM).thenComparingLong(Offer::plowId));
        if (valid.isEmpty()) {
            return new Selection(null, discarded, false);
        }
        boolean tie = valid.size() > 1 && Double.compare(valid.get(0).costM(), valid.get(1).costM()) == 0;
        return new Selection(valid.get(0), discarded, tie);
    }
}
