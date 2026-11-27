package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/**
 * One completed service step reported by the holder Plow.
 * Carried inside the {@link ProgressRecorded} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class ServiceProgress extends SnowContent implements Concept {

    private String assignmentId;
    private String packageId;
    private int stepSequence;
    private String demandId;
    private String receiptId;
    private int completedTick;
    private int completionOrdinal;
    private double remainingSaltKg;
    private Position position;

    public String getAssignmentId() { return assignmentId; }
    public void setAssignmentId(String assignmentId) { this.assignmentId = assignmentId; }
    public String getPackageId() { return packageId; }
    public void setPackageId(String packageId) { this.packageId = packageId; }
    public int getStepSequence() { return stepSequence; }
    public void setStepSequence(int stepSequence) { this.stepSequence = stepSequence; }
    public String getDemandId() { return demandId; }
    public void setDemandId(String demandId) { this.demandId = demandId; }
    public String getReceiptId() { return receiptId; }
    public void setReceiptId(String receiptId) { this.receiptId = receiptId; }
    public int getCompletedTick() { return completedTick; }
    public void setCompletedTick(int completedTick) { this.completedTick = completedTick; }
    public int getCompletionOrdinal() { return completionOrdinal; }
    public void setCompletionOrdinal(int completionOrdinal) { this.completionOrdinal = completionOrdinal; }
    public Position getPosition() { return position; }
    public void setPosition(Position position) { this.position = position; }
    public double getRemainingSaltKg() { return remainingSaltKg; }
    public void setRemainingSaltKg(double remainingSaltKg) { this.remainingSaltKg = remainingSaltKg; }
}
