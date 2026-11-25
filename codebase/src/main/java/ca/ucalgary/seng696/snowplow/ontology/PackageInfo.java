package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/** A validated depot-to-depot package as carried in PlanReady and ExecutePackage (A2 Table 9). */
public class PackageInfo implements Concept {

    private String packageId;
    private int priority;
    private double saltRequiredKg;
    private double distanceM;
    private List<StepInfo> steps = new ArrayList<>();

    public String getPackageId() { return packageId; }
    public void setPackageId(String packageId) { this.packageId = packageId; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public double getSaltRequiredKg() { return saltRequiredKg; }
    public void setSaltRequiredKg(double saltRequiredKg) { this.saltRequiredKg = saltRequiredKg; }
    public double getDistanceM() { return distanceM; }
    public void setDistanceM(double distanceM) { this.distanceM = distanceM; }
    public List<StepInfo> getSteps() { return steps; }
    public void setSteps(List<StepInfo> steps) { this.steps = steps; }
}
