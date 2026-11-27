package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/** The independent validator's report carried in PlanReady (A2 Table 9). */
public class ValidationInfo implements Concept {

    private String status;
    private int packagesChecked;
    private int demandsCovered;
    private int demandsDeferred;
    private List<String> violations = new ArrayList<>();

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getPackagesChecked() { return packagesChecked; }
    public void setPackagesChecked(int packagesChecked) { this.packagesChecked = packagesChecked; }
    public int getDemandsCovered() { return demandsCovered; }
    public void setDemandsCovered(int demandsCovered) { this.demandsCovered = demandsCovered; }
    public int getDemandsDeferred() { return demandsDeferred; }
    public void setDemandsDeferred(int demandsDeferred) { this.demandsDeferred = demandsDeferred; }
    public List<String> getViolations() { return violations; }
    public void setViolations(List<String> violations) { this.violations = violations; }
}
