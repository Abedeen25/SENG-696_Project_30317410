package ca.ucalgary.seng696.snowplow.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable district network: nodes, directed edges and the depot. Written only by the startup loader. */
public final class StreetNetwork {

    private final String name;
    private final Depot depot;
    private final Map<Long, Node> nodes;
    private final Map<Long, DirectedEdge> edges;

    public StreetNetwork(String name, Depot depot, List<Node> nodes, List<DirectedEdge> edges) {
        this.name = name;
        this.depot = depot;
        Map<Long, Node> n = new LinkedHashMap<>();
        nodes.forEach(x -> n.put(x.nodeId(), x));
        Map<Long, DirectedEdge> e = new LinkedHashMap<>();
        edges.forEach(x -> e.put(x.edgeId(), x));
        this.nodes = Collections.unmodifiableMap(n);
        this.edges = Collections.unmodifiableMap(e);
    }

    public String name() { return name; }
    public Depot depot() { return depot; }
    public Map<Long, Node> nodes() { return nodes; }
    public Map<Long, DirectedEdge> edges() { return edges; }

    public DirectedEdge edge(long id) { return edges.get(id); }
    public Node node(long id) { return nodes.get(id); }

    public long requiredEdgeCount() {
        return edges.values().stream().filter(DirectedEdge::requiresService).count();
    }
}
