package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/**
 * Planner result summary for one ComputePlan request.
 * Carried inside the {@link PlanReady} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class PlanSummary extends SnowContent implements Concept {

    private String requestId;
    private int snapshotRevision;
    private int packageCount;
    private List<String> deferredDemandIds = new ArrayList<>();
    private double distanceM;
    private double saltRequiredKg;
    private String validationStatus;

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public int getSnapshotRevision() { return snapshotRevision; }
    public void setSnapshotRevision(int snapshotRevision) { this.snapshotRevision = snapshotRevision; }
    public int getPackageCount() { return packageCount; }
    public void setPackageCount(int packageCount) { this.packageCount = packageCount; }
    public List<String> getDeferredDemandIds() { return deferredDemandIds; }
    public void setDeferredDemandIds(List<String> ids) { this.deferredDemandIds = ids; }
    public double getDistanceM() { return distanceM; }
    public void setDistanceM(double distanceM) { this.distanceM = distanceM; }
    public double getSaltRequiredKg() { return saltRequiredKg; }
    public void setSaltRequiredKg(double saltRequiredKg) { this.saltRequiredKg = saltRequiredKg; }
    public String getValidationStatus() { return validationStatus; }
    public void setValidationStatus(String validationStatus) { this.validationStatus = validationStatus; }
}
