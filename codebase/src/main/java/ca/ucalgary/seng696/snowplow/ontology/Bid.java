package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

/** Plow proposal in the Contract Net (A2 Table 9). */
public class Bid implements Concept {

    private long plowId;
    private double costM;
    private boolean requiresRefill;
    private boolean feasible;

    public long getPlowId() { return plowId; }
    public void setPlowId(long plowId) { this.plowId = plowId; }
    public double getCostM() { return costM; }
    public void setCostM(double costM) { this.costM = costM; }
    public boolean isRequiresRefill() { return requiresRefill; }
    public void setRequiresRefill(boolean requiresRefill) { this.requiresRefill = requiresRefill; }
    public boolean isFeasible() { return feasible; }
    public void setFeasible(boolean feasible) { this.feasible = feasible; }
}
