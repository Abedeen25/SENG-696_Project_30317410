package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.AgentAction;

/**
 * AllocateRoutes CFP action (A2 Table 9).
 * TODO(A2 &sect;11.3): add the ordered step list as a concept aggregate.
 */
public class ExecutePackage extends SnowContent implements AgentAction {

    private String packageId;
    private int planRevision;
    private String assignmentId;
    private int priority;
    private double saltRequiredKg;
    private long firstServiceEdgeId;

    public String getPackageId() { return packageId; }
    public void setPackageId(String packageId) { this.packageId = packageId; }
    public int getPlanRevision() { return planRevision; }
    public void setPlanRevision(int planRevision) { this.planRevision = planRevision; }
    public String getAssignmentId() { return assignmentId; }
    public void setAssignmentId(String assignmentId) { this.assignmentId = assignmentId; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public double getSaltRequiredKg() { return saltRequiredKg; }
    public void setSaltRequiredKg(double saltRequiredKg) { this.saltRequiredKg = saltRequiredKg; }
    public long getFirstServiceEdgeId() { return firstServiceEdgeId; }
    public void setFirstServiceEdgeId(long firstServiceEdgeId) { this.firstServiceEdgeId = firstServiceEdgeId; }
}
