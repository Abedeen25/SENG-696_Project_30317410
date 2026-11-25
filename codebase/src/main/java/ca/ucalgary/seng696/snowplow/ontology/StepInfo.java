package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/** One ordered route step inside a {@link PackageInfo}; demandId is set iff mode is SERVICE. */
public class StepInfo implements Concept {

    private int sequence;
    private long edgeId;
    private String demandId;
    private String mode;

    public int getSequence() { return sequence; }
    public void setSequence(int sequence) { this.sequence = sequence; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public String getDemandId() { return demandId; }
    public void setDemandId(String demandId) { this.demandId = demandId; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
}
