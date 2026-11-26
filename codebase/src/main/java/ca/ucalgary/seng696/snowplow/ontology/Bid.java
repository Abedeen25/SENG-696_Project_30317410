package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/**
 * Plow proposal in the Contract Net (A2 Table 9): deadhead distance from the Plow's position to
 * the first service edge, plus the refill penalty when its salt is insufficient. Names the
 * package and plan revision it was computed for so stale bids can be discarded.
 */
public class Bid implements Concept {

    private long plowId;
    private String packageId;
    private int planRevision;
    private double costM;
    private boolean requiresRefill;
    private boolean feasible;

    public long getPlowId() { return plowId; }
    public void setPlowId(long plowId) { this.plowId = plowId; }
    public String getPackageId() { return packageId; }
    public void setPackageId(String packageId) { this.packageId = packageId; }
    public int getPlanRevision() { return planRevision; }
    public void setPlanRevision(int planRevision) { this.planRevision = planRevision; }
    public double getCostM() { return costM; }
    public void setCostM(double costM) { this.costM = costM; }
    public boolean isRequiresRefill() { return requiresRefill; }
    public void setRequiresRefill(boolean requiresRefill) { this.requiresRefill = requiresRefill; }
    public boolean isFeasible() { return feasible; }
    public void setFeasible(boolean feasible) { this.feasible = feasible; }
}
