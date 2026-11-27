package ca.ucalgary.seng696.snowplow.ontology;

/** Position at a node (A2 Listing 2: {@code :position (AtNode :nodeId 5)}). */
public class AtNode extends Position {

    private long nodeId;

    public AtNode() {
    }

    public AtNode(long nodeId) {
        this.nodeId = nodeId;
    }

    public long getNodeId() { return nodeId; }
    public void setNodeId(long nodeId) { this.nodeId = nodeId; }
}
