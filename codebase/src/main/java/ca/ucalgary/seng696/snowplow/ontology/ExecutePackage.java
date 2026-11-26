package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.AgentAction;

/**
 * AllocateRoutes action (A2 Table 9). The CFP carries the whole validated package so a Plow can
 * check capacity and reachability and later execute it; the accept-proposal repeats the action
 * with the committed {@code assignmentId}.
 */
public class ExecutePackage extends SnowContent implements AgentAction {

    private String packageId;
    private int planRevision;
    private String assignmentId;
    private int priority;
    private double saltRequiredKg;
    private long firstServiceEdgeId;
    private PackageInfo routePackage;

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
    public PackageInfo getRoutePackage() { return routePackage; }
    public void setRoutePackage(PackageInfo routePackage) { this.routePackage = routePackage; }
}
