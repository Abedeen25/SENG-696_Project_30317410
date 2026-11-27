package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/**
 * Planner result for one ComputePlan request (A2 Table 9): the validated packages with their
 * ordered steps, deferred (blocked) demand, totals and the validation status.
 * Carried inside the {@link PlanReady} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class PlanSummary extends SnowContent implements Concept {

    private String requestId;
    private String planId;
    private int snapshotRevision;
    private List<PackageInfo> packages = new ArrayList<>();
    private List<String> deferredDemandIds = new ArrayList<>();
    private double distanceM;
    private double saltRequiredKg;
    private String validationStatus;
    private long computeMillis;
    private ValidationInfo validationReport;

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getPlanId() { return planId; }
    public void setPlanId(String planId) { this.planId = planId; }
    public int getSnapshotRevision() { return snapshotRevision; }
    public void setSnapshotRevision(int snapshotRevision) { this.snapshotRevision = snapshotRevision; }
    public List<PackageInfo> getPackages() { return packages; }
    public void setPackages(List<PackageInfo> packages) { this.packages = packages; }
    public List<String> getDeferredDemandIds() { return deferredDemandIds; }
    public void setDeferredDemandIds(List<String> ids) { this.deferredDemandIds = ids; }
    public double getDistanceM() { return distanceM; }
    public void setDistanceM(double distanceM) { this.distanceM = distanceM; }
    public double getSaltRequiredKg() { return saltRequiredKg; }
    public void setSaltRequiredKg(double saltRequiredKg) { this.saltRequiredKg = saltRequiredKg; }
    public String getValidationStatus() { return validationStatus; }
    public void setValidationStatus(String validationStatus) { this.validationStatus = validationStatus; }
    /** Wall time spent on construction + validation in the planner (NFR3 evidence). */
    public ValidationInfo getValidationReport() { return validationReport; }
    public void setValidationReport(ValidationInfo validationReport) { this.validationReport = validationReport; }
    public long getComputeMillis() { return computeMillis; }
    public void setComputeMillis(long computeMillis) { this.computeMillis = computeMillis; }
}
