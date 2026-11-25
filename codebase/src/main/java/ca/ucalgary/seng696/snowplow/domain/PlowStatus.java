package ca.ucalgary.seng696.snowplow.domain;

/** Plow execution FSM states (A2 Figure 13). */
public enum PlowStatus {
    IDLE, DRIVING, REFILLING, FAILED
}
