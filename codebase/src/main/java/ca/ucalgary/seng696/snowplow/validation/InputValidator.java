package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

/**
 * Startup validation of the three input files (FR1, A2 T1). Invalid inputs are rejected
 * before agent dispatch.
 *
 * <p>Includes the reachability check of A2 &sect;13: every required edge must be reachable from
 * the depot along edge directions, and the depot must be reachable again after servicing it.</p>
 */
public final class InputValidator {

    private InputValidator() {
    }

    public static List<String> checkNetwork(StreetNetwork net) {
        List<String> p = new ArrayList<>();
        if (net.nodes().isEmpty()) {
            p.add("network has no nodes");
        }
        for (Node n : net.nodes().values()) {
            if (n.nodeId() < 0) {
                p.add("node " + n.nodeId() + ": negative id");
            }
            if (!Double.isFinite(n.longitude()) || n.longitude() < -180 || n.longitude() > 180
                    || !Double.isFinite(n.latitude()) || n.latitude() < -90 || n.latitude() > 90) {
                p.add("node " + n.nodeId() + ": coordinates out of WGS84 range (longitude first)");
            }
        }
        if (net.depot() == null) {
            p.add("network has no depot");
        } else if (net.node(net.depot().nodeId()) == null) {
            p.add("depot " + net.depot().depotId() + ": unknown node " + net.depot().nodeId());
        }
        for (DirectedEdge e : net.edges().values()) {
            String id = "edge " + e.edgeId();
            if (net.node(e.fromNodeId()) == null) {
                p.add(id + ": unknown from-node " + e.fromNodeId());
            }
            if (net.node(e.toNodeId()) == null) {
                p.add(id + ": unknown to-node " + e.toNodeId());
            }
            if (!Double.isFinite(e.lengthM()) || e.lengthM() <= 0) {
                p.add(id + ": length must be positive and finite");
            }
            if (e.basePriority() < 1 || e.basePriority() > 3) {
                p.add(id + ": priority must be 1..3");
            }
            if (e.basePasses() < 0) {
                p.add(id + ": passes must be nonnegative");
            }
            if (!Double.isFinite(e.saltKgPerPass()) || e.saltKgPerPass() < 0) {
                p.add(id + ": saltKgPerPass must be nonnegative and finite");
            }
            if (e.twinEdgeId() != null) {
                DirectedEdge twin = net.edge(e.twinEdgeId());
                if (twin == null) {
                    p.add(id + ": unknown twin " + e.twinEdgeId());
                } else if (!Long.valueOf(e.edgeId()).equals(twin.twinEdgeId())) {
                    p.add(id + ": twin " + twin.edgeId() + " is not reciprocal");
                } else if (twin.fromNodeId() != e.toNodeId() || twin.toNodeId() != e.fromNodeId()) {
                    p.add(id + ": twin " + twin.edgeId() + " does not reverse the endpoints");
                }
            }
        }
        if (p.isEmpty()) {
            p.addAll(checkReachability(net));
        }
        return p;
    }

    /** Required edges whose start cannot be reached from the depot or whose end cannot return to it. */
    static List<String> checkReachability(StreetNetwork net) {
        Map<Long, List<Long>> forward = new HashMap<>();
        Map<Long, List<Long>> backward = new HashMap<>();
        for (DirectedEdge e : net.edges().values()) {
            forward.computeIfAbsent(e.fromNodeId(), k -> new ArrayList<>()).add(e.toNodeId());
            backward.computeIfAbsent(e.toNodeId(), k -> new ArrayList<>()).add(e.fromNodeId());
        }
        long depot = net.depot().nodeId();
        Set<Long> fromDepot = reach(depot, forward);
        Set<Long> toDepot = reach(depot, backward);
        List<String> p = new ArrayList<>();
        for (DirectedEdge e : net.edges().values()) {
            if (!e.requiresService()) {
                continue;
            }
            if (!fromDepot.contains(e.fromNodeId())) {
                p.add("edge " + e.edgeId() + ": required but unreachable from the depot");
            } else if (!toDepot.contains(e.toNodeId())) {
                p.add("edge " + e.edgeId() + ": required but no route back to the depot");
            }
        }
        return p;
    }

    private static Set<Long> reach(long start, Map<Long, List<Long>> adjacency) {
        Set<Long> seen = new HashSet<>(List.of(start));
        Deque<Long> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            for (Long n : adjacency.getOrDefault(todo.poll(), List.of())) {
                if (seen.add(n)) {
                    todo.add(n);
                }
            }
        }
        return seen;
    }

    public static List<String> checkFleet(FleetConfig fleet, StreetNetwork net) {
        List<String> p = new ArrayList<>();
        if (fleet.plowIds() == null || fleet.plowIds().isEmpty()) {
            p.add("fleet has no plows");
        } else {
            Set<Long> seen = new HashSet<>();
            for (Long id : fleet.plowIds()) {
                if (id == null || id <= 0) {
                    p.add("plow id must be a positive number: " + id);
                } else if (!seen.add(id)) {
                    p.add("duplicate plow id " + id);
                }
            }
        }
        if (!(fleet.capacityKg() > 0)) {
            p.add("capacityKg must be positive");
        }
        if (!(fleet.travelSpeedMps() > 0)) {
            p.add("travelSpeedMps must be positive");
        }
        if (!(fleet.serviceSpeedMps() > 0)) {
            p.add("serviceSpeedMps must be positive");
        }
        if (fleet.refillSeconds() < 0) {
            p.add("refillSeconds must be nonnegative");
        }
        // Every service demand must fit one full salt load (A2 UC-R1 precondition).
        for (DirectedEdge e : net.edges().values()) {
            if (e.requiresService() && e.saltKgPerPass() > fleet.capacityKg()) {
                p.add("edge " + e.edgeId() + ": one pass needs " + e.saltKgPerPass()
                        + " kg, more than capacity " + fleet.capacityKg());
            }
        }
        return p;
    }

    public static List<String> checkScenario(StormScenario s, StreetNetwork net, FleetConfig fleet) {
        List<String> p = new ArrayList<>();
        if (s.tickSeconds() <= 0) {
            p.add("tickSeconds must be positive");
        }
        if (s.horizonTicks() <= 0) {
            p.add("horizonTicks must be positive");
        }
        int last = -1;
        Set<String> occurrences = new HashSet<>();
        Set<Long> plows = new HashSet<>(fleet.plowIds());
        for (ScenarioTick t : s.ticks()) {
            String id = "tick " + t.tick();
            if (t.tick() <= last) {
                p.add(id + ": ticks must be strictly increasing");
            }
            last = t.tick();
            if (t.tick() < 0 || t.tick() >= s.horizonTicks()) {
                p.add(id + ": outside 0.." + (s.horizonTicks() - 1));
            }
            if (!(t.snowfallCm() >= 0)) {
                p.add(id + ": negative snowfall");
            }
            if (t.forecastCm() != null && !(t.forecastCm() >= 0)) {
                p.add(id + ": negative forecast");
            }
            for (ScriptedIncident i : t.incidents()) {
                if (i.occurrenceId() == null || !occurrences.add(i.occurrenceId())) {
                    p.add(id + ": missing or duplicate occurrence id " + i.occurrenceId());
                }
                if (net.edge(i.edgeId()) == null) {
                    p.add(id + ": incident " + i.occurrenceId() + " on unknown edge " + i.edgeId());
                }
                if (i.category() == null || i.severity() == null || i.detection() == null) {
                    p.add(id + ": incident " + i.occurrenceId() + " needs category, severity and detection");
                }
            }
            for (ScriptedClearance c : t.clearances()) {
                if (!occurrences.contains(c.occurrenceId())) {
                    p.add(id + ": clearance of unknown or later occurrence " + c.occurrenceId());
                }
                if (net.edge(c.edgeId()) == null) {
                    p.add(id + ": clearance on unknown edge " + c.edgeId());
                }
            }
            for (Long plowId : t.joinPlowIds()) {
                if (plowId == null || plowId < 0 || !plows.add(plowId)) {
                    p.add(id + ": plow " + plowId + " cannot join (already in the fleet or invalid id)");
                }
            }
            for (Long plowId : t.breakdownPlowIds()) {
                if (!plows.contains(plowId)) {
                    p.add(id + ": breakdown of unknown plow " + plowId);
                }
            }
            for (Long plowId : t.leavePlowIds()) {
                if (!plows.contains(plowId)) {
                    p.add(id + ": unknown plow " + plowId + " cannot leave");
                }
            }
        }
        return p;
    }
}
