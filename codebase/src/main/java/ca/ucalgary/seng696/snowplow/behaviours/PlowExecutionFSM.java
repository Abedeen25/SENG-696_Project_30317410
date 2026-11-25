package ca.ucalgary.seng696.snowplow.behaviours;

import jade.core.Agent;
import jade.core.behaviours.FSMBehaviour;

/**
 * Plow execution state machine (A2 Figure 13): Idle, Driving, Refilling, Failed, advanced by
 * clock ticks with at most 60 s of movement/refill budget per tick and residual edge time
 * carried across ticks (A2 &sect;3.4).
 *
 * <p>TODO(A2 UC-P2): entry guard (revision + block status) before every edge, atomic receipt
 * commit and salt decrement on completed service, progress INFORMs on snow-progress-v1,
 * depot return and refill, failure with unfinished demand ids.</p>
 */
public class PlowExecutionFSM extends FSMBehaviour {

    public static final String IDLE = "Idle";
    public static final String DRIVING = "Driving";
    public static final String REFILLING = "Refilling";
    public static final String FAILED = "Failed";

    public PlowExecutionFSM(Agent plow) {
        super(plow);
    }
}
