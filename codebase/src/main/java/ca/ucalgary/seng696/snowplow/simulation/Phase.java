package ca.ucalgary.seng696.snowplow.simulation;

/**
 * The six ordered phases of one tick (A2 &sect;3.4). The clock announces each phase to every
 * agent and waits until the platform is quiet before announcing the next one, so the outcome of
 * a run does not depend on wall-clock pacing or JADE scheduling.
 */
public enum Phase {
    /** (1) scenario weather, scheduled incidents, breakdowns and membership changes. */
    WEATHER,
    /** (2) observations are scored and hazards reviewed. */
    REVIEW,
    /** (3) override changes, reconciliation and the repair transaction. */
    REPAIR,
    /** (4) planning and auctions. */
    ALLOCATE,
    /** (5) movement and service. */
    MOVE,
    /** (6) progress reconciliation, closure checks and logging. */
    RECONCILE
}
