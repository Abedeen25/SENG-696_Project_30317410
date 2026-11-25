package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Greedy depot-to-depot package construction (A2 &sect;5.1-5.2).
 *
 * <p>For each priority class in order (1 first): start at the depot, repeatedly take the nearest
 * reachable unassigned demand of that class that still fits the salt load (ties: distance, then
 * edge id, then demand order), insert the shortest deadhead path to it, add its service step,
 * and close the package with a shortest return to the depot when nothing more fits. Deadhead
 * paths may cross edges of any class without servicing them. Blocked edges are never used;
 * demand on a blocked edge is deferred, not dropped.</p>
 *
 * <p>Failure (no partial plan is ever returned as complete): unblocked demand that cannot be
 * reached from the depot or cannot return to it, a single pass heavier than a full load, or
 * the time budget running out.</p>
 */
public final class GreedyPackageBuilder {

    /** Deterministic demand order used for ties: edge, generation, pass, id. */
    static final Comparator<ServiceDemand> DEMAND_ORDER = Comparator.comparingLong(ServiceDemand::edgeId)
            .thenComparingInt(ServiceDemand::generation)
            .thenComparingInt(ServiceDemand::passNo)
            .thenComparing(ServiceDemand::demandId);

    private final StreetNetwork network;

    public GreedyPackageBuilder(StreetNetwork network) {
        this.network = network;
    }

    public PlanResult build(WorldSnapshot snapshot, PlanningDeadline deadline) {
        String planId = String.format("plan-%02d", snapshot.revision());
        try {
            return construct(planId, snapshot, deadline);
        } catch (PlanningDeadline.Expired e) {
            return PlanResult.failure(planId, e.getMessage(), List.of());
        }
    }

    private PlanResult construct(String planId, WorldSnapshot snapshot, PlanningDeadline deadline) {
        double capacity = snapshot.capacityKg();
        long depot = network.depot().nodeId();
        ShortestPaths paths = new ShortestPaths(network, snapshot.blockedEdgeIds());
        ShortestPaths.Tree fromDepot = paths.from(depot);
        ShortestPaths.Tree toDepot = paths.to(depot);

        // Partition plannable demand: deferred (blocked), infeasible, or by class.
        List<String> deferred = new ArrayList<>();
        List<String> unreachable = new ArrayList<>();
        List<String> tooHeavy = new ArrayList<>();
        TreeMap<Integer, List<ServiceDemand>> byClass = new TreeMap<>();
        List<ServiceDemand> plannable = snapshot.outstandingDemands().stream()
                .filter(d -> !snapshot.reservedDemandIds().contains(d.demandId()))
                .sorted(DEMAND_ORDER).toList();
        for (ServiceDemand d : plannable) {
            DirectedEdge e = network.edge(d.edgeId());
            if (snapshot.blockedEdgeIds().contains(d.edgeId())) {
                deferred.add(d.demandId());
            } else if (e.saltKgPerPass() > capacity) {
                tooHeavy.add(d.demandId());
            } else if (!fromDepot.reaches(e.fromNodeId()) || !toDepot.reaches(e.toNodeId())) {
                unreachable.add(d.demandId());
            } else {
                byClass.computeIfAbsent(d.effectivePriority(), k -> new ArrayList<>()).add(d);
            }
        }
        if (!tooHeavy.isEmpty()) {
            return PlanResult.failure(planId, "single pass exceeds one salt load: " + tooHeavy, tooHeavy);
        }
        if (!unreachable.isEmpty()) {
            return PlanResult.failure(planId, "demand unreachable from or back to the depot: " + unreachable,
                    unreachable);
        }

        Map<Long, ShortestPaths.Tree> treeCache = new HashMap<>();
        List<RoutePackage> packages = new ArrayList<>();
        for (Map.Entry<Integer, List<ServiceDemand>> cls : byClass.entrySet()) {
            List<ServiceDemand> remaining = new ArrayList<>(cls.getValue());
            while (!remaining.isEmpty()) {
                deadline.check();
                String packageId = String.format("%s-pkg-%02d", planId, packages.size() + 1);
                List<RouteStep> steps = new ArrayList<>();
                long position = depot;
                double salt = 0.0;
                double distance = 0.0;
                while (true) {
                    deadline.check();
                    ShortestPaths.Tree here = treeCache.computeIfAbsent(position, paths::from);
                    ServiceDemand next = null;
                    double best = Double.POSITIVE_INFINITY;
                    for (ServiceDemand d : remaining) { // remaining is in DEMAND_ORDER: first wins ties
                        DirectedEdge e = network.edge(d.edgeId());
                        double dist = here.distance(e.fromNodeId());
                        if (salt + e.saltKgPerPass() <= capacity + 1e-9 && dist < best) {
                            best = dist;
                            next = d;
                        }
                    }
                    if (next == null) {
                        break;
                    }
                    DirectedEdge e = network.edge(next.edgeId());
                    for (long edgeId : here.routeTo(e.fromNodeId()).edgeIds()) {
                        steps.add(new RouteStep(packageId, steps.size(), edgeId, null, StepMode.DEADHEAD));
                        distance += network.edge(edgeId).lengthM();
                    }
                    steps.add(new RouteStep(packageId, steps.size(), e.edgeId(), next.demandId(), StepMode.SERVICE));
                    distance += e.lengthM();
                    salt += e.saltKgPerPass();
                    position = e.toNodeId();
                    remaining.remove(next);
                }
                if (steps.isEmpty()) {
                    // Cannot happen after the reachability check; guard against an infinite loop.
                    return PlanResult.failure(planId, "no demand of class " + cls.getKey() + " can be started",
                            remaining.stream().map(ServiceDemand::demandId).toList());
                }
                for (long edgeId : toDepot.routeFrom(position).edgeIds()) {
                    steps.add(new RouteStep(packageId, steps.size(), edgeId, null, StepMode.DEADHEAD));
                    distance += network.edge(edgeId).lengthM();
                }
                packages.add(new RoutePackage(packageId, planId, cls.getKey(), salt, distance, List.copyOf(steps)));
            }
        }
        return new PlanResult(planId, List.copyOf(packages), List.copyOf(deferred), null, List.of());
    }
}
