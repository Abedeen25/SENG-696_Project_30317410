package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;

import java.util.List;

/**
 * Runtime clock announcement delivered to every agent through JADE's object-to-agent
 * channel, so the clock adds no ACL traffic (A2 &sect;3.4).
 *
 * @param tick             logical tick
 * @param simSeconds       simulated seconds since start
 * @param breakdownPlowIds scripted breakdowns taking effect in phase 1 of this tick
 * @param sensedIncidents  conditions placed on edges for Plow sensors this tick
 * @param last             true for the final tick of the run
 */
public record TickNotice(int tick, int simSeconds, List<Long> breakdownPlowIds,
                         List<ScriptedIncident> sensedIncidents, boolean last) {
}
