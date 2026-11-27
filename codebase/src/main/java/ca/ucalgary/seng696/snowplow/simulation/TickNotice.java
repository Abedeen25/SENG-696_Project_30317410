package ca.ucalgary.seng696.snowplow.simulation;

import java.util.List;

/**
 * Runtime clock announcement of one phase of one tick, delivered to every agent through JADE's
 * object-to-agent channel, so the clock adds no ACL traffic (A2 &sect;3.4).
 *
 * @param tick             logical tick
 * @param phase            phase of the tick being announced
 * @param simSeconds       simulated seconds since start
 * @param tickSeconds      length of one tick in simulated seconds (the movement budget)
 * @param breakdownPlowIds scripted breakdowns taking effect in the WEATHER phase of this tick
 * @param leavePlowIds     Plows leaving the fleet at this tick boundary (FR14)
 * @param last             true for the final tick of the run
 */
public record TickNotice(int tick, Phase phase, int simSeconds, int tickSeconds, List<Long> breakdownPlowIds,
                         List<Long> leavePlowIds, boolean last) {

    public boolean is(Phase p) {
        return phase == p;
    }
}
