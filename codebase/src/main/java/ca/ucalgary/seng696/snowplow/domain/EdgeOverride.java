package ca.ucalgary.seng696.snowplow.domain;

/**
 * Effect of a verified hazard on one edge (A2 &sect;10.4 EdgeOverride). One application per
 * decision; the effective block is the union of active BLOCK overrides.
 */
public record EdgeOverride(String overrideId, String decisionId, String hazardId, long edgeId, OverrideKind kind,
                           int activeFromTick, Integer endedTick) {

    public boolean active() {
        return endedTick == null;
    }

    public EdgeOverride ended(int tick) {
        return new EdgeOverride(overrideId, decisionId, hazardId, edgeId, kind, activeFromTick, tick);
    }
}
