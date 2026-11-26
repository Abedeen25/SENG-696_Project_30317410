package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared in-memory simulation environment (A2 &sect;3.2, Table 3).
 *
 * <p>Agents never call each other's Java methods; they coordinate through ACL. World holds
 * the simulated physical state and enforces who may change what. Readers get immutable
 * snapshots.</p>
 *
 * <p>TODO(A2 Table 3): capability objects per role instead of public mutators; hazard register
 * and edge overrides.</p>
 */
public final class World {

    private final InputBundle inputs;
    private final Map<Long, EdgeSnowState> snow = new LinkedHashMap<>();
    private final CoverageLedger ledger = new CoverageLedger();
    private final RouteBoard routeBoard = new RouteBoard();
    private final Map<String, WorldSnapshot> snapshots = new ConcurrentHashMap<>();
    private final Set<Long> blockedEdges = new HashSet<>();
    private final Map<Long, PlowState> plows = new TreeMap<>();
    private double totalSnowfallCm;
    private int completionOrdinal;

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

    // ---- Weather permission: add scripted snow -------------------------------------------

    /** Adds nonnegative snowfall uniformly to every edge (WeatherProvider only). */
    public synchronized void addSnow(double cm) {
        if (cm <= 0) {
            return;
        }
        totalSnowfallCm += cm;
        snow.values().forEach(s -> s.addSnow(cm));
    }

    public synchronized double totalSnowfallCm() {
        return totalSnowfallCm;
    }

    public synchronized double depthCm(long edgeId) {
        return snow.get(edgeId).depthCm();
    }

    // ---- Plow permission: publish its own physical state ----------------------------------

    /** Called only by the Plow agent that owns {@code state.plowId()} (A2 Table 3). */
    public synchronized void reportPlow(PlowState state) {
        plows.put(state.plowId(), state);
    }

    /**
     * Atomic service-receipt commit for a completed SERVICE traversal (A2 Table 3, UC-P2): the
     * receipt is unique per demand and the edge's snow is cleared in the same step. Returns the
     * receipt, or null when the demand was already credited (duplicate completion).
     */
    public synchronized ServiceReceipt commitService(String assignmentId, String packageId, int stepSequence,
                                                     String demandId, int tick) {
        ServiceDemand d = ledger.demand(demandId);
        if (d == null) {
            return null;
        }
        ServiceReceipt r = new ServiceReceipt("receipt-" + demandId.replace("demand-", ""), assignmentId,
                demandId, packageId, stepSequence, tick, ++completionOrdinal);
        if (!ledger.commit(r)) {
            completionOrdinal--;
            return null;
        }
        snow.get(d.edgeId()).clear();
        return r;
    }

    /** Snapshot of every Plow's last published physical state, by plow id. */
    public synchronized Map<Long, PlowState> plowStates() {
        return Map.copyOf(plows);
    }

    /** Currently blocked edges (empty until hazard review applies BLOCK overrides). */
    public synchronized Set<Long> blockedEdges() {
        return Set.copyOf(blockedEdges);
    }

    // ---- Orchestrator permission: freeze planning snapshots --------------------------------

    public synchronized WorldSnapshot freezeSnapshot(int revision, int tick) {
        String id = "snapshot-" + String.format("%02d", revision);
        WorldSnapshot s = new WorldSnapshot(id, revision, tick, ledger.outstanding(), Set.of(),
                Collections.unmodifiableSet(new HashSet<>(blockedEdges)), inputs.fleet().size(),
                inputs.fleet().capacityKg());
        snapshots.put(id, s);
        return s;
    }

    /** Planner read access; null if the snapshot is unknown. */
    public WorldSnapshot snapshot(String snapshotId) {
        return snapshots.get(snapshotId);
    }
}
