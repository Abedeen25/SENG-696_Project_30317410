package ca.ucalgary.seng696.snowplow.domain;

/**
 * One required pass on one directed edge (A2 &sect;10.4). A pass is an obligation, not an
 * increment to a mutable edge total.
 *
 * @param causeHazardId set only for the extra pass created by a verified ice hazard
 */
public record ServiceDemand(String demandId, String eventId, long edgeId, int generation, int passNo,
                            int effectivePriority, String causeHazardId) {
}
