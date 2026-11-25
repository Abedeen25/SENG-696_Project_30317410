package ca.ucalgary.seng696.snowplow.planning;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Directed Dijkstra over the street network that never uses blocked edges (A2 &sect;5.2).
 * Edges are only traversed in their own direction. Among equal-length alternatives the
 * predecessor edge with the smaller id wins, so results are deterministic.
 */
public final class ShortestPaths {

    private static final double EPS = 1e-9;

    /** An ordered list of directed edges and its total length. */
    public record Route(List<Long> edgeIds, double lengthM) {
        public static final Route EMPTY = new Route(List.of(), 0.0);
    }

    private final Map<Long, List<DirectedEdge>> outgoing = new HashMap<>();
    private final Map<Long, List<DirectedEdge>> incoming = new HashMap<>();

    public ShortestPaths(StreetNetwork network, Set<Long> blockedEdges) {
        for (DirectedEdge e : network.edges().values()) {
            if (blockedEdges.contains(e.edgeId())) {
                continue;
            }
            outgoing.computeIfAbsent(e.fromNodeId(), k -> new ArrayList<>()).add(e);
            incoming.computeIfAbsent(e.toNodeId(), k -> new ArrayList<>()).add(e);
        }
        Comparator<DirectedEdge> byId = Comparator.comparingLong(DirectedEdge::edgeId);
        outgoing.values().forEach(l -> l.sort(byId));
        incoming.values().forEach(l -> l.sort(byId));
    }

    /** Shortest paths from {@code source} to every node. */
    public Tree from(long source) {
        return run(source, false);
    }

    /** Shortest paths from every node to {@code target} (reverse search). */
    public Tree to(long target) {
        return run(target, true);
    }

    /** Shortest route from {@code fromNode} to {@code toNode}, or null if unreachable. */
    public Route route(long fromNode, long toNode) {
        return from(fromNode).routeTo(toNode);
    }

    private Tree run(long root, boolean reverse) {
        Map<Long, Double> dist = new HashMap<>();
        Map<Long, DirectedEdge> via = new HashMap<>();
        Set<Long> settled = new HashSet<>();
        PriorityQueue<double[]> queue = new PriorityQueue<>(
                Comparator.<double[]>comparingDouble(a -> a[0]).thenComparingDouble(a -> a[1]));
        dist.put(root, 0.0);
        queue.add(new double[]{0.0, root});
        while (!queue.isEmpty()) {
            double[] head = queue.poll();
            long node = (long) head[1];
            if (!settled.add(node)) {
                continue;
            }
            double d = dist.get(node);
            List<DirectedEdge> edges = (reverse ? incoming : outgoing).getOrDefault(node, List.of());
            for (DirectedEdge e : edges) {
                long next = reverse ? e.fromNodeId() : e.toNodeId();
                if (settled.contains(next)) {
                    continue;
                }
                double nd = d + e.lengthM();
                Double old = dist.get(next);
                boolean better = old == null || nd < old - EPS
                        || (Math.abs(nd - old) <= EPS && e.edgeId() < via.get(next).edgeId());
                if (better) {
                    dist.put(next, nd);
                    via.put(next, e);
                    queue.add(new double[]{nd, next});
                }
            }
        }
        return new Tree(root, reverse, dist, via);
    }

    /** Result of one single-source (or single-target) search. */
    public static final class Tree {
        private final long root;
        private final boolean reverse;
        private final Map<Long, Double> dist;
        private final Map<Long, DirectedEdge> via;

        private Tree(long root, boolean reverse, Map<Long, Double> dist, Map<Long, DirectedEdge> via) {
            this.root = root;
            this.reverse = reverse;
            this.dist = dist;
            this.via = via;
        }

        /** Distance between the root and {@code node}; infinity if unreachable. */
        public double distance(long node) {
            return dist.getOrDefault(node, Double.POSITIVE_INFINITY);
        }

        public boolean reaches(long node) {
            return dist.containsKey(node);
        }

        /** Forward tree only: route root -> node, or null if unreachable. */
        public Route routeTo(long node) {
            if (reverse) {
                throw new IllegalStateException("routeTo needs a forward tree; use routeFrom");
            }
            if (!reaches(node)) {
                return null;
            }
            List<Long> edges = new ArrayList<>();
            long cur = node;
            while (cur != root) {
                DirectedEdge e = via.get(cur);
                edges.add(e.edgeId());
                cur = e.fromNodeId();
            }
            Collections.reverse(edges);
            return new Route(List.copyOf(edges), dist.get(node));
        }

        /** Reverse tree only: route node -> root, or null if unreachable. */
        public Route routeFrom(long node) {
            if (!reverse) {
                throw new IllegalStateException("routeFrom needs a reverse tree; use routeTo");
            }
            if (!reaches(node)) {
                return null;
            }
            List<Long> edges = new ArrayList<>();
            long cur = node;
            while (cur != root) {
                DirectedEdge e = via.get(cur);
                edges.add(e.edgeId());
                cur = e.toNodeId();
            }
            return new Route(List.copyOf(edges), dist.get(node));
        }
    }
}
