package ca.ucalgary.seng696.snowplow.domain;

/**
 * Plow execution FSM states (A2 Figure 13). RETURNING is Driving on a recovery path back to the
 * depot after a revocation or refused entry; LEFT marks a Plow that has left the fleet (FR14).
 */
public enum PlowStatus {
    IDLE, DRIVING, RETURNING, REFILLING, FAILED, LEFT
}
