package ca.ucalgary.seng696.snowplow.monitoring;

/**
 * Record types of the run log (A2 &sect;10.4, LogRecord.recordType).
 * The same stream feeds the console, CSV log, SQLite store and the monitor UI.
 */
public enum ActivityType {
    /** Run started / finished, container up, readiness reached. */
    LIFECYCLE,
    /** An agent changed its externally visible state (Idle, Planning, Failed, ...). */
    AGENT_STATE,
    /** An ACL message was delivered to an application agent. */
    MESSAGE,
    /** An autonomous decision with its policy reason (event opened, bid chosen, hazard verified, ...). */
    DECISION,
    /** The simulation clock advanced. */
    TICK,
    /** Something went wrong; the run continues unless stated otherwise. */
    ERROR,
    /**
     * Structured business record (award, receipt, revocation, plan, demand, hazard decision,
     * override, outcome) with a key=value payload, read back by the log replay (T9).
     */
    RECORD
}
