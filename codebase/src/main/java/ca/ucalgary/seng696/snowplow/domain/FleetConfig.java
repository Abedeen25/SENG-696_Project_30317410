package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/**
 * Fleet file (A2 &sect;10.6): 3 or 6 identical Plows sharing capacity and speeds.
 *
 * @param capacityKg      full salt load Q
 * @param travelSpeedMps  deadhead speed
 * @param serviceSpeedMps plowing speed
 * @param refillSeconds   time to restore salt to Q at the depot
 */
public record FleetConfig(List<Long> plowIds, double capacityKg, double travelSpeedMps,
                          double serviceSpeedMps, int refillSeconds) {

    public int size() {
        return plowIds.size();
    }
}
