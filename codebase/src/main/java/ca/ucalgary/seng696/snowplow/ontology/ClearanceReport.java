package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/** Scripted clear condition published by Weather. */
public class ClearanceReport implements Concept {

    private String occurrenceId;
    private long edgeId;

    public String getOccurrenceId() { return occurrenceId; }
    public void setOccurrenceId(String occurrenceId) { this.occurrenceId = occurrenceId; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
}
