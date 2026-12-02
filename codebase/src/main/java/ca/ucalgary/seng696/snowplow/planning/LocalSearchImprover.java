package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Route-quality stretch goal (A2 &sect;1.2): improves each greedy package by reordering its
 * service passes. The set of passes, their class and the salt load never change, so capacity,
 * coverage and the award gate are unaffected; only the deadhead connectors between passes change.
 *
 * <p>Moves, first improvement until none improves or the planning budget runs low:
 * <b>2-opt</b> (visit a run of passes in reverse order; each pass still drives its directed edge
 * in its own direction) and <b>relocate</b> (move one pass to another position). Connectors are
 * directed shortest paths that avoid blocked edges. Deterministic: moves are tried in index order
 * and only strict improvements are taken.</p>
 *
 * <p>With a salt capacity, {@link #improve(List, Set, PlanningDeadline, double)} also moves
 * passes <b>between packages of the same priority class</b> (inter-package relocate): a pass
 * leaves one package for the best position in another when the receiver's salt stays within one
 * load and the two packages together get strictly shorter. Every package keeps at least one
 * pass and its class, so the award gate is unaffected; the salt of both packages is
 * recomputed.</p>
 */
public final class LocalSearchImprover {

    private static final double EPS = 1e-6;

    private final StreetNetwork network;

    public LocalSearchImprover(StreetNetwork network) {
        this.network = network;
    }

    /** Improved packages (same ids, passes and salt), or the input when nothing improves. */
    public List<RoutePackage> improve(List<RoutePackage> packages, Set<Long> blocked, PlanningDeadline deadline) {
        ShortestPaths paths = new ShortestPaths(network, blocked);
        Map<Long, ShortestPaths.Tree> trees = new HashMap<>();
        List<RoutePackage> out = new ArrayList<>(packages.size());
        for (RoutePackage p : packages) {
            out.add(improve(p, paths, trees, deadline));
        }
        return out;
    }

    /**
     * Intra-package improvement, then passes moved between packages of the same class while it
     * shortens the plan (receiver salt at most {@code capacityKg}), then intra-package again.
     */
    public List<RoutePackage> improve(List<RoutePackage> packages, Set<Long> blocked, PlanningDeadline deadline,
                                      double capacityKg) {
        ShortestPaths paths = new ShortestPaths(network, blocked);
        Map<Long, ShortestPaths.Tree> trees = new HashMap<>();
        long depot = network.depot().nodeId();
        List<RoutePackage> pk = new ArrayList<>(packages.size());
        for (RoutePackage p : packages) {
            pk.add(improve(p, paths, trees, deadline));
        }
        int n = pk.size();
        List<List<RouteStep>> orders = new ArrayList<>();
        double[] salt = new double[n];
        double[] cost = new double[n];
        for (int k = 0; k < n; k++) {
            List<RouteStep> o = new ArrayList<>(pk.get(k).steps().stream().filter(x -> x.mode() == StepMode.SERVICE).toList());
            orders.add(o);
            salt[k] = saltOf(o);
            cost[k] = cost(o, depot, paths, trees);
        }
        boolean[] changed = new boolean[n];
        boolean improved = true;
        while (improved && deadline.remainingMillis() > 100) {
            improved = false;
            search:
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < n; b++) {
                    if (a == b || pk.get(a).priority() != pk.get(b).priority() || orders.get(a).size() < 2) {
                        continue;
                    }
                    for (int i = 0; i < orders.get(a).size(); i++) {
                        if (deadline.remainingMillis() <= 100) {
                            break search;
                        }
                        RouteStep s = orders.get(a).get(i);
                        double passSalt = network.edge(s.edgeId()).saltKgPerPass();
                        if (salt[b] + passSalt > capacityKg + 1e-9) {
                            continue;
                        }
                        List<RouteStep> without = new ArrayList<>(orders.get(a));
                        without.remove(i);
                        double costA = cost(without, depot, paths, trees);
                        double bestB = Double.POSITIVE_INFINITY;
                        int bestJ = -1;
                        for (int j = 0; j <= orders.get(b).size(); j++) {
                            List<RouteStep> with = new ArrayList<>(orders.get(b));
                            with.add(j, s);
                            double c = cost(with, depot, paths, trees);
                            if (c < bestB - EPS) {
                                bestB = c;
                                bestJ = j;
                            }
                        }
                        if (bestJ >= 0 && costA + bestB < cost[a] + cost[b] - EPS) {
                            orders.set(a, without);
                            List<RouteStep> with = new ArrayList<>(orders.get(b));
                            with.add(bestJ, s);
                            orders.set(b, with);
                            salt[a] -= passSalt;
                            salt[b] += passSalt;
                            cost[a] = costA;
                            cost[b] = bestB;
                            changed[a] = true;
                            changed[b] = true;
                            improved = true;
                            break search;
                        }
                    }
                }
            }
        }
        List<RoutePackage> out = new ArrayList<>(n);
        for (int k = 0; k < n; k++) {
            RoutePackage p = pk.get(k);
            if (changed[k]) {
                // salt summed in route order, exactly as the independent validator recomputes it
                RoutePackage moved = rebuild(p, orders.get(k), depot, paths, trees, saltOf(orders.get(k)));
                p = improve(moved, paths, trees, deadline);
            }
            out.add(p);
        }
        return out;
    }

    private double saltOf(List<RouteStep> service) {
        double s = 0;
        for (RouteStep r : service) {
            s += network.edge(r.edgeId()).saltKgPerPass();
        }
        return s;
    }

    private RoutePackage improve(RoutePackage p, ShortestPaths paths, Map<Long, ShortestPaths.Tree> trees,
                                 PlanningDeadline deadline) {
        List<RouteStep> service = p.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).toList();
        if (service.size() < 2) {
            return p;
        }
        long depot = network.depot().nodeId();
        List<RouteStep> order = new ArrayList<>(service);
        double best = cost(order, depot, paths, trees);
        boolean improved = true;
        while (improved && deadline.remainingMillis() > 50) {
            improved = false;
            int n = order.size();
            // 2-opt: reverse order[i..j]
            for (int i = 0; i < n - 1 && !improved; i++) {
                for (int j = i + 1; j < n && !improved; j++) {
                    List<RouteStep> cand = new ArrayList<>(order);
                    java.util.Collections.reverse(cand.subList(i, j + 1));
                    double c = cost(cand, depot, paths, trees);
                    if (c < best - EPS) {
                        order = cand;
                        best = c;
                        improved = true;
                    }
                }
            }
            // relocate: move order[i] to position j
            for (int i = 0; i < n && !improved; i++) {
                for (int j = 0; j < n && !improved; j++) {
                    if (i == j) {
                        continue;
                    }
                    List<RouteStep> cand = new ArrayList<>(order);
                    RouteStep moved = cand.remove(i);
                    cand.add(j, moved);
                    double c = cost(cand, depot, paths, trees);
                    if (c < best - EPS) {
                        order = cand;
                        best = c;
                        improved = true;
                    }
                }
            }
        }
        if (best >= p.distanceM() - EPS) {
            return p;
        }
        return rebuild(p, order, depot, paths, trees, p.saltRequiredKg());
    }

    private double cost(List<RouteStep> order, long depot, ShortestPaths paths, Map<Long, ShortestPaths.Tree> trees) {
        double total = 0;
        long at = depot;
        for (RouteStep s : order) {
            DirectedEdge e = network.edge(s.edgeId());
            double d = tree(at, paths, trees).distance(e.fromNodeId());
            if (Double.isInfinite(d)) {
                return Double.POSITIVE_INFINITY;
            }
            total += d + e.lengthM();
            at = e.toNodeId();
        }
        double back = tree(at, paths, trees).distance(depot);
        return Double.isInfinite(back) ? Double.POSITIVE_INFINITY : total + back;
    }

    private RoutePackage rebuild(RoutePackage p, List<RouteStep> order, long depot, ShortestPaths paths,
                                 Map<Long, ShortestPaths.Tree> trees, double saltKg) {
        List<RouteStep> steps = new ArrayList<>();
        double distance = 0;
        long at = depot;
        for (RouteStep s : order) {
            DirectedEdge e = network.edge(s.edgeId());
            for (long edgeId : tree(at, paths, trees).routeTo(e.fromNodeId()).edgeIds()) {
                steps.add(new RouteStep(p.packageId(), steps.size(), edgeId, null, StepMode.DEADHEAD));
                distance += network.edge(edgeId).lengthM();
            }
            steps.add(new RouteStep(p.packageId(), steps.size(), e.edgeId(), s.demandId(), StepMode.SERVICE));
            distance += e.lengthM();
            at = e.toNodeId();
        }
        for (long edgeId : tree(at, paths, trees).routeTo(depot).edgeIds()) {
            steps.add(new RouteStep(p.packageId(), steps.size(), edgeId, null, StepMode.DEADHEAD));
            distance += network.edge(edgeId).lengthM();
        }
        return new RoutePackage(p.packageId(), p.planId(), p.priority(), saltKg, distance,
                List.copyOf(steps));
    }

    private static ShortestPaths.Tree tree(long node, ShortestPaths paths, Map<Long, ShortestPaths.Tree> trees) {
        return trees.computeIfAbsent(node, paths::from);
    }
}
