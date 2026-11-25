package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Event demand ledger (A2 &sect;10.5): one record per required pass; receipts unique per demand.
 *
 * <p>Implemented: initial base-pass demand creation. TODO(A2 &sect;10.5, UC-P2, UC-O3): later snow
 * generations, ice demand by causeHazardId, receipt commit, reserved/blocked subsets and the
 * residual set D_plan of equation (6).</p>
 */
public final class CoverageLedger {

    private final Map<String, ServiceDemand> demands = new LinkedHashMap<>();
    private final Map<String, ServiceReceipt> receiptsByDemand = new LinkedHashMap<>();
    private int nextDemand = 1;

    /** Adds base-pass obligations for every required edge (UC-O1 main flow). */
    public synchronized List<ServiceDemand> createInitialDemand(String eventId, StreetNetwork net) {
        List<ServiceDemand> created = new ArrayList<>();
        for (DirectedEdge e : net.edges().values()) {
            for (int pass = 1; pass <= e.basePasses(); pass++) {
                ServiceDemand d = new ServiceDemand("demand-" + (nextDemand++), eventId, e.edgeId(), 1, pass,
                        e.basePriority(), null);
                demands.put(d.demandId(), d);
                created.add(d);
            }
        }
        return created;
    }

    public synchronized List<ServiceDemand> all() {
        return List.copyOf(demands.values());
    }

    public synchronized List<ServiceDemand> outstanding() {
        return demands.values().stream().filter(d -> !receiptsByDemand.containsKey(d.demandId())).toList();
    }

    public synchronized int size() {
        return demands.size();
    }

    public synchronized int completedCount() {
        return receiptsByDemand.size();
    }

    public synchronized Map<String, ServiceReceipt> receipts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(receiptsByDemand));
    }
}
