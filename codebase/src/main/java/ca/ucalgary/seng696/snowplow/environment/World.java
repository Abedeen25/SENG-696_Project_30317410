package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared in-memory simulation environment (A2 &sect;3.2, Table 3).
 *
 * <p>Agents never call each other's Java methods; they coordinate through ACL. World holds
 * the simulated physical state and enforces who may change what. Readers get immutable
 * snapshots.</p>
 *
 * <p>TODO(A2 Table 3): capability objects per role instead of public mutators; hazard register,
 * edge overrides, physical Plow positions and atomic service-receipt commit.</p>
 */
public final class World {

    private final InputBundle inputs;
    private final Map<Long, EdgeSnowState> snow = new LinkedHashMap<>();
    private final CoverageLedger ledger = new CoverageLedger();
    private final RouteBoard routeBoard = new RouteBoard();
    private final Map<String, WorldSnapshot> snapshots = new ConcurrentHashMap<>();
    private final Set<Long> blockedEdges = new HashSet<>();
    private double totalSnowfallCm;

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
