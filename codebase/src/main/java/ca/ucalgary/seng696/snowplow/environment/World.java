package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.EdgeOverride;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.OverrideKind;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.io.InputBundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared in-memory simulation environment (A2 &sect;3.2, Table 3).
 *
 * <p>Agents never call each other's Java methods; they coordinate through ACL. World holds the
 * simulated physical state and the records each role is permitted to write:</p>
 * <ul>
 *   <li>Weather: snowfall and new snow generations ({@link #addSnow}, {@link #startGeneration});</li>
 *   <li>Plow: its own {@link PlowState} and atomic service receipts ({@link #commitService});</li>
 *   <li>Orchestrator: event demand, overrides, route board, hazard status, planning snapshots;</li>
 *   <li>Hazard Monitor: hazard evidence on the {@link HazardBoard};</li>
 *   <li>runtime (scenario script): sensor conditions placed on edges for Plow sensors.</li>
 * </ul>
 * <p>Readers get immutable copies.</p>
 */
public final class World {

    private final InputBundle inputs;
    private final Map<Long, EdgeSnowState> snow = new LinkedHashMap<>();
    private final CoverageLedger ledger = new CoverageLedger();
    private final RouteBoard routeBoard = new RouteBoard();
    private final HazardBoard hazards = new HazardBoard();
    private final Map<String, WorldSnapshot> snapshots = new ConcurrentHashMap<>();
    private final Map<String, EdgeOverride> overrides = new LinkedHashMap<>();
    private final Map<String, ScriptedIncident> conditions = new LinkedHashMap<>();
    private final Map<Long, PlowState> plows = new TreeMap<>();
    private final Map<Long, Integer> receiptsPerPlow = new TreeMap<>();
    private double totalSnowfallCm;
    private int lastSnowTick = -1;

    public World(InputBundle inputs) {
        this.inputs = inputs;
        for (DirectedEdge e : inputs.network().edges().values()) {
            snow.put(e.edgeId(), new EdgeSnowState());
        }
    }

    public StreetNetwork network() {
        return inputs.network();
    }

    public InputBundle inputs() {
        return inputs;
    }

    public CoverageLedger ledger() {
        return ledger;
    }

    public RouteBoard routeBoard() {
        return routeBoard;
    }

    public HazardBoard hazards() {
        return hazards;
    }

    // ---- Weather permission: snowfall and snow generations ---------------------------------

    /**
     * Adds nonnegative snowfall uniformly to every edge. Returns the required edges whose depth
     * crossed {@code thresholdCm} while their detector was armed (A2 &sect;10.5).
     */
    public synchronized List<Long> addSnow(double cm, double thresholdCm, int tick) {
        if (cm <= 0) {
            return List.of();
        }
        totalSnowfallCm += cm;
        lastSnowTick = tick;
        List<Long> crossed = new ArrayList<>();
        for (Map.Entry<Long, EdgeSnowState> e : snow.entrySet()) {
            boolean c = e.getValue().addSnow(cm, thresholdCm);
            if (c && network().edge(e.getKey()).requiresService()) {
                crossed.add(e.getKey());
            }
        }
        return crossed;
    }

    /** Old signature kept for tests: snow without generation detection. */
    public synchronized void addSnow(double cm) {
        addSnow(cm, Double.POSITIVE_INFINITY, lastSnowTick);
    }

    /**
     * Starts a new snow generation on {@code edgeId} and adds its pass obligations to the open
     * event, at class 1 while a PRIORITY_ONE override is active. No-op without an open event.
     */
    public synchronized List<ServiceDemand> startGeneration(long edgeId, int tick) {
        if (!ledger.isOpen()) {
            return List.of();
        }
        EdgeSnowState s = snow.get(edgeId);
        DirectedEdge e = network().edge(edgeId);
        int generation = s.startGeneration();
        int priority = priorityOneEdges().contains(edgeId) ? 1 : e.basePriority();
        return ledger.createGeneration(e, generation, priority, tick);
    }

    /** Event opening: generation 1 covers the snow already on every required edge. */
    public synchronized List<ServiceDemand> openEvent(String eventId, int tick) {
        List<ServiceDemand> created = ledger.createInitialDemand(eventId, network(), tick);
        for (DirectedEdge e : network().edges().values()) {
            if (e.requiresService()) {
                snow.get(e.edgeId()).startGeneration();
            }
        }
        return created;
    }

    public synchronized double totalSnowfallCm() {
        return totalSnowfallCm;
    }

    /** Last tick with snowfall, or -1. */
    public synchronized int lastSnowTick() {
        return lastSnowTick;
    }

    public synchronized double depthCm(long edgeId) {
        return snow.get(edgeId).depthCm();
    }

    public synchronized int generation(long edgeId) {
        return snow.get(edgeId).generation();
    }

    // ---- Plow permission: own physical state and service receipts ---------------------------

    /** Called only by the Plow agent that owns {@code state.plowId()} (A2 Table 3). */
    public synchronized void reportPlow(PlowState state) {
        plows.put(state.plowId(), state);
    }

    /** Snapshot of every Plow's last published physical state, by plow id. */
    public synchronized Map<Long, PlowState> plowStates() {
        return Map.copyOf(plows);
    }

    /**
     * Atomic service-receipt commit for a completed SERVICE traversal (A2 Table 3, UC-P2): the
     * receipt is unique per demand, the edge's snow shrinks by the pass's share (bare and re-armed
     * after the last outstanding pass), and a treated ice condition disappears. Returns the
     * receipt, or null when the demand is unknown or was already credited.
     */
    public synchronized ServiceReceipt commitService(long plowId, String assignmentId, String packageId,
                                                     int stepSequence, String demandId, int tick) {
        ServiceDemand d = ledger.demand(demandId);
        if (d == null || ledger.isDone(demandId)) {
            return null;
        }
        int outstandingBefore = ledger.outstandingOn(d.edgeId()).size();
        int ordinal = receiptsPerPlow.merge(plowId, 1, Integer::sum);
        ServiceReceipt r = new ServiceReceipt("receipt-" + demandId.replace("demand-", ""), assignmentId,
                demandId, packageId, stepSequence, tick, ordinal);
        if (!ledger.commit(r)) {
            receiptsPerPlow.merge(plowId, -1, Integer::sum);
            return null;
        }
        snow.get(d.edgeId()).passCompleted(outstandingBefore);
        if (d.causeHazardId() != null) {
            conditions.values().removeIf(c -> c.edgeId() == d.edgeId() && c.category() == HazardCategory.ICE);
        }
        return r;
    }

    /** Kept for tests: receipt by an unnamed plow (id 0). */
    public ServiceReceipt commitService(String assignmentId, String packageId, int stepSequence, String demandId,
                                        int tick) {
        return commitService(0, assignmentId, packageId, stepSequence, demandId, tick);
    }

    // ---- runtime permission: scripted sensor conditions -----------------------------------------

    /** Places a Plow-detectable condition on its edge (from the storm script). */
    public synchronized void placeCondition(ScriptedIncident incident) {
        conditions.put(incident.occurrenceId(), incident);
    }

    /** Scripted clear condition for an occurrence. */
    public synchronized void clearCondition(String occurrenceId) {
        conditions.remove(occurrenceId);
    }

    /** Conditions a Plow on this edge can sense. */
    public synchronized List<ScriptedIncident> conditionsOn(long edgeId) {
        return conditions.values().stream().filter(c -> c.edgeId() == edgeId).toList();
    }

    public synchronized List<ScriptedIncident> conditions() {
        return List.copyOf(conditions.values());
    }

    // ---- Orchestrator permission: overrides --------------------------------------------------

    /** Applies an override once (keyed by override id); returns false for a repeated application. */
    public synchronized boolean applyOverride(EdgeOverride o) {
        return overrides.putIfAbsent(o.overrideId(), o) == null;
    }

    /** Ends an active override; returns false if it was unknown or already ended. */
    public synchronized boolean endOverride(String overrideId, int tick) {
        EdgeOverride o = overrides.get(overrideId);
        if (o == null || !o.active()) {
            return false;
        }
        overrides.put(overrideId, o.ended(tick));
        return true;
    }

    public synchronized List<EdgeOverride> overrides() {
        return List.copyOf(overrides.values());
    }

    /** Effective block: the union of all active BLOCK overrides (A2 &sect;7.2). */
    public synchronized Set<Long> blockedEdges() {
        Set<Long> s = new TreeSet<>();
        overrides.values().stream().filter(o -> o.active() && o.kind() == OverrideKind.BLOCK)
                .forEach(o -> s.add(o.edgeId()));
        return Collections.unmodifiableSet(s);
    }

    public synchronized Set<Long> priorityOneEdges() {
        Set<Long> s = new TreeSet<>();
        overrides.values().stream().filter(o -> o.active() && o.kind() == OverrideKind.PRIORITY_ONE)
                .forEach(o -> s.add(o.edgeId()));
        return s;
    }

    // ---- Orchestrator permission: freeze planning snapshots --------------------------------

    /**
     * Freezes the residual planning input of equation (6): outstanding demand minus the reserved
     * set (unfinished work of unaffected active assignments and edges already entered); blocked
     * demand is deferred by the planner.
     */
    public synchronized WorldSnapshot freezeSnapshot(int revision, int tick, Set<String> reserved, int fleetCount) {
        String id = "snapshot-" + String.format("%02d", revision);
        WorldSnapshot s = new WorldSnapshot(id, revision, tick, ledger.outstanding(),
                Collections.unmodifiableSet(new HashSet<>(reserved)), blockedEdges(), fleetCount,
                inputs.fleet().capacityKg());
        snapshots.put(id, s);
        return s;
    }

    public synchronized WorldSnapshot freezeSnapshot(int revision, int tick) {
        return freezeSnapshot(revision, tick, Set.of(), inputs.fleet().size());
    }

    /** Planner read access; null if the snapshot is unknown. */
    public WorldSnapshot snapshot(String snapshotId) {
        return snapshots.get(snapshotId);
    }
}
