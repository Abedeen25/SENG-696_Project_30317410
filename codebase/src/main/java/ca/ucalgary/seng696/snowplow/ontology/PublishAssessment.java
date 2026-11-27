package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.AgentAction;

/** ReviewHazard proposal: the Monitor offers to publish a scored candidate (A2 &sect;11.1). */
public class PublishAssessment extends SnowContent implements AgentAction {

    private String hazardId;
    private int evidenceRevision;
    private long edgeId;
    private String category;
    private String severity;
    private double confidence;
    private String suggestedEffect;
    private String previousCandidateId;
    private java.util.List<String> evidenceIds = new java.util.ArrayList<>();

    public String getHazardId() { return hazardId; }
    public void setHazardId(String hazardId) { this.hazardId = hazardId; }
    public int getEvidenceRevision() { return evidenceRevision; }
    public void setEvidenceRevision(int evidenceRevision) { this.evidenceRevision = evidenceRevision; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    public String getPreviousCandidateId() { return previousCandidateId; }
    public void setPreviousCandidateId(String previousCandidateId) { this.previousCandidateId = previousCandidateId; }
    public java.util.List<String> getEvidenceIds() { return evidenceIds; }
    public void setEvidenceIds(java.util.List<String> evidenceIds) { this.evidenceIds = evidenceIds; }
    public String getSuggestedEffect() { return suggestedEffect; }
    public void setSuggestedEffect(String suggestedEffect) { this.suggestedEffect = suggestedEffect; }
}
