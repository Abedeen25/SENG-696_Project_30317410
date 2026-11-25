package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/**
 * Typed hazard evidence reported by a Plow.
 * Carried inside the {@link ObservationRecorded} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class HazardObservation extends SnowContent implements Concept {

    private String observationId;
    private String reporterId;
    private long edgeId;
    private int observedTick;
    private String category;
    private String severityHint;
    private String note;

    public String getObservationId() { return observationId; }
    public void setObservationId(String observationId) { this.observationId = observationId; }
    public String getReporterId() { return reporterId; }
    public void setReporterId(String reporterId) { this.reporterId = reporterId; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public int getObservedTick() { return observedTick; }
    public void setObservedTick(int observedTick) { this.observedTick = observedTick; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSeverityHint() { return severityHint; }
    public void setSeverityHint(String severityHint) { this.severityHint = severityHint; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
