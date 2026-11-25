package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/** Official incident inside a WeatherAvailable update. Category/severity are enum names. */
public class IncidentReport implements Concept {

    private String occurrenceId;
    private long edgeId;
    private String category;
    private String severity;
    private String note;

    public String getOccurrenceId() { return occurrenceId; }
    public void setOccurrenceId(String occurrenceId) { this.occurrenceId = occurrenceId; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
}
