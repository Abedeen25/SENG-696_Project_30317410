package ca.ucalgary.seng696.snowplow.domain;

/** Typed observation categories (A2 &sect;7.2). */
public enum HazardCategory {
    ICE, COLLISION, STALLED_VEHICLE, OBSTRUCTION;

    /** Ice adds a class-1 pass; the others block the edge. */
    public boolean blocksEdge() {
        return this != ICE;
    }
}
