package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/**
 * The Orchestrator's authoritative review decision.
 * Carried inside the {@link HazardDecisionRecorded} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class HazardDecision extends SnowContent implements Concept {

    private String decisionId;
    private String hazardId;
    private int evidenceRevision;
    private String status;
    private String reason;
    private int decisionTick;

    public String getDecisionId() { return decisionId; }
    public void setDecisionId(String decisionId) { this.decisionId = decisionId; }
    public String getHazardId() { return hazardId; }
    public void setHazardId(String hazardId) { this.hazardId = hazardId; }
    public int getEvidenceRevision() { return evidenceRevision; }
    public void setEvidenceRevision(int evidenceRevision) { this.evidenceRevision = evidenceRevision; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public int getDecisionTick() { return decisionTick; }
    public void setDecisionTick(int decisionTick) { this.decisionTick = decisionTick; }
}
