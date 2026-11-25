package ca.ucalgary.seng696.snowplow.domain;

/** Snow-event lifecycle (A2 Figure 6). */
public enum EventStatus {
    MONITORING, PLANNING, ALLOCATING, EXECUTING, RECONCILING, CLOSED, INCOMPLETE
}
