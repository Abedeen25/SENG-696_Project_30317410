package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/**
 * Reason part of a FAILURE (A2 &sect;11.1, Table 9 "Execution failure"): a reason code, a
 * readable explanation and the evidence needed for reconciliation. The list of unfinished demand
 * is evidence, not permission to erase completed work: receipts in World stay authoritative.
 */
public class FailureDetail implements Concept {

    private String code;
    private String reason;
    private String assignmentId;
    private int lastCompletedStep = -1;
    private List<String> unfinishedDemandIds = new ArrayList<>();
    private Position position;
    private double remainingSaltKg;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getAssignmentId() { return assignmentId; }
    public void setAssignmentId(String assignmentId) { this.assignmentId = assignmentId; }
    public int getLastCompletedStep() { return lastCompletedStep; }
    public void setLastCompletedStep(int lastCompletedStep) { this.lastCompletedStep = lastCompletedStep; }
    public List<String> getUnfinishedDemandIds() { return unfinishedDemandIds; }
    public void setUnfinishedDemandIds(List<String> ids) { this.unfinishedDemandIds = ids; }
    public Position getPosition() { return position; }
    public void setPosition(Position position) { this.position = position; }
    public double getRemainingSaltKg() { return remainingSaltKg; }
    public void setRemainingSaltKg(double remainingSaltKg) { this.remainingSaltKg = remainingSaltKg; }
}
