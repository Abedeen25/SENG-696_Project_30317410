package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/**
 * One directed road segment (A2 &sect;10.4). A two-way street is two edges linked by
 * {@code twinEdgeId}; direction is never inferred from geometry.
 *
 * @param basePriority  1 (highest) .. 3
 * @param basePasses    required passes per snow generation; 0 for connectors that are never serviced
 * @param geometry      list of [longitude, latitude] points
 */
public record DirectedEdge(
        long edgeId,
        long fromNodeId,
        long toNodeId,
        Long twinEdgeId,
        double lengthM,
        int basePriority,
        int basePasses,
        double saltKgPerPass,
        List<double[]> geometry) {

    public boolean requiresService() {
        return basePasses > 0;
    }
}
