package ca.ucalgary.seng696.snowplow.ontology;

/** Position on a directed edge, {@code offsetM} metres from its start. */
public class OnEdge extends Position {

    private long edgeId;
    private double offsetM;

    public OnEdge() {
    }

    public OnEdge(long edgeId, double offsetM) {
        this.edgeId = edgeId;
        this.offsetM = offsetM;
    }

    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public double getOffsetM() { return offsetM; }
    public void setOffsetM(double offsetM) { this.offsetM = offsetM; }
}
