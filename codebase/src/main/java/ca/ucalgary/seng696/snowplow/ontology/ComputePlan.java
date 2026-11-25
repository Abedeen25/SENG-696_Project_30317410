package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.AgentAction;

/**
 * RequestPlan action (A2 Table 9, Listing 1). The snapshot itself stays in World;
 * the message carries its versioned reference.
 */
public class ComputePlan extends SnowContent implements AgentAction {

    private String requestId;
    private int snapshotRevision;
    private String snapshotId;
    private int timeLimitSeconds;
    private long seed;

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public int getSnapshotRevision() { return snapshotRevision; }
    public void setSnapshotRevision(int snapshotRevision) { this.snapshotRevision = snapshotRevision; }
    public String getSnapshotId() { return snapshotId; }
    public void setSnapshotId(String snapshotId) { this.snapshotId = snapshotId; }
    public int getTimeLimitSeconds() { return timeLimitSeconds; }
    public void setTimeLimitSeconds(int timeLimitSeconds) { this.timeLimitSeconds = timeLimitSeconds; }
    public long getSeed() { return seed; }
    public void setSeed(long seed) { this.seed = seed; }
}
