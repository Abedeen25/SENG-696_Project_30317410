package ca.ucalgary.seng696.snowplow.ontology;

/**
 * Application header carried by every payload (A2 &sect;11.1): run, event, logical tick,
 * sender sequence and model revision. The FIPA envelope handles conversation correlation;
 * these fields handle domain consistency.
 *
 * <p>Beans are registered with {@code buildHierarchy=false}, so these getters become
 * ordinary slots of each concrete action/predicate.</p>
 *
 * <p>FIPA-SL encodes predicate arguments by position, so an empty slot may not precede a
 * filled one. Header slots are therefore never null: {@link #NO_EVENT} stands for "no event".</p>
 */
public abstract class SnowContent {

    /** eventId value used before any snow event is open. */
    public static final String NO_EVENT = "none";

    private String runId;
    private String eventId = NO_EVENT;
    private int tick;
    private long senderSequence;
    private int modelRevision;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public int getTick() { return tick; }
    public void setTick(int tick) { this.tick = tick; }

    public long getSenderSequence() { return senderSequence; }
    public void setSenderSequence(long senderSequence) { this.senderSequence = senderSequence; }

    public int getModelRevision() { return modelRevision; }
    public void setModelRevision(int modelRevision) { this.modelRevision = modelRevision; }

    /** Copies the header fields; used when building replies. */
    public void header(String runId, String eventId, int tick, long senderSequence, int modelRevision) {
        this.runId = runId;
        this.eventId = eventId == null ? NO_EVENT : eventId;
        this.tick = tick;
        this.senderSequence = senderSequence;
        this.modelRevision = modelRevision;
    }
}
