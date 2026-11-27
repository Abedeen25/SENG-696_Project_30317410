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
 * <p>Holds the full event demand set D: initial base passes, later snow generations, and one
 * extra pass per verified ice occurrence (unique by causeHazardId). A priority override promotes
 * every unfinished demand on its edge to class 1; the change is recorded in the promotion history
 * so class completion can be read against the priority history (A2 &sect;12.3). Completed demand
 * is never removed.</p>
 */
public final class CoverageLedger {

    /** One priority change of one demand. */
    public record Promotion(String demandId, int tick, int fromPriority, int toPriority, String cause) {
    }

    private final Map<String, ServiceDemand> demands = new LinkedHashMap<>();
    private final Map<String, ServiceReceipt> receiptsByDemand = new LinkedHashMap<>();
    private final Map<String, String> iceDemandByHazard = new LinkedHashMap<>();
    private final Map<String, Integer> createdTick = new LinkedHashMap<>();
    private final List<Promotion> promotions = new ArrayList<>();
    private String eventId;
    private boolean open;
    private int nextDemand = 1;

    /** Adds base-pass obligations for every required edge (UC-O1 main flow). */
    public synchronized List<ServiceDemand> createInitialDemand(String eventId, StreetNetwork net) {
        return createInitialDemand(eventId, net, 0);
    }

    public synchronized List<ServiceDemand> createInitialDemand(String eventId, StreetNetwork net, int tick) {
        this.eventId = eventId;
        this.open = true;
        List<ServiceDemand> created = new ArrayList<>();
        for (DirectedEdge e : net.edges().values()) {
            created.addAll(addPasses(e, 1, e.basePriority(), tick));
        }
        return created;
    }

    /** A new snow generation on one edge (A2 &sect;10.5): its base passes, at {@code priority}. */
    public synchronized List<ServiceDemand> createGeneration(DirectedEdge e, int generation, int priority, int tick) {
        if (!open) {
            return List.of();
        }
        return addPasses(e, generation, priority, tick);
    }

    private List<ServiceDemand> addPasses(DirectedEdge e, int generation, int priority, int tick) {
        List<ServiceDemand> created = new ArrayList<>();
        for (int pass = 1; pass <= e.basePasses(); pass++) {
            ServiceDemand d = new ServiceDemand("demand-" + (nextDemand++), eventId, e.edgeId(), generation, pass,
                    priority, null);
            demands.put(d.demandId(), d);
            createdTick.put(d.demandId(), tick);
            created.add(d);
        }
        return created;
    }

    /** The extra class-1 pass of a verified ice occurrence; null if it already exists (idempotent). */
    public synchronized ServiceDemand createIceDemand(long edgeId, String causeHazardId, int generation, int tick) {
        if (!open || iceDemandByHazard.containsKey(causeHazardId)) {
            return null;
        }
        ServiceDemand d = new ServiceDemand("demand-" + (nextDemand++), eventId, edgeId, generation, 0, 1,
                causeHazardId);
        demands.put(d.demandId(), d);
        createdTick.put(d.demandId(), tick);
        iceDemandByHazard.put(causeHazardId, d.demandId());
        return d;
    }

    /** PRIORITY_ONE override: every unfinished demand on the edge becomes class 1. Returns changed ids. */
    public synchronized List<String> promote(long edgeId, int tick, String cause) {
        List<String> changed = new ArrayList<>();
        for (ServiceDemand d : List.copyOf(demands.values())) {
            if (d.edgeId() == edgeId && d.effectivePriority() != 1 && !receiptsByDemand.containsKey(d.demandId())) {
                demands.put(d.demandId(), new ServiceDemand(d.demandId(), d.eventId(), d.edgeId(), d.generation(),
                        d.passNo(), 1, d.causeHazardId()));
                promotions.add(new Promotion(d.demandId(), tick, d.effectivePriority(), 1, cause));
                changed.add(d.demandId());
            }
        }
        return changed;
    }

    /**
     * Records the physical completion of one demand (UC-P2). Returns false, with no change, when
     * the demand is unknown or already has a receipt: each demand is credited once.
     */
    public synchronized boolean commit(ServiceReceipt receipt) {
        if (!demands.containsKey(receipt.demandId()) || receiptsByDemand.containsKey(receipt.demandId())) {
            return false;
        }
        receiptsByDemand.put(receipt.demandId(), receipt);
        return true;
    }

    public synchronized String eventId() {
        return eventId;
    }

    /** True while the event accepts new demand (between opening and closure). */
    public synchronized boolean isOpen() {
        return open;
    }

    /** Closure or horizon: no further demand is added to this event. */
    public synchronized void close() {
        open = false;
    }

    public synchronized ServiceDemand demand(String demandId) {
        return demands.get(demandId);
    }

    public synchronized ServiceReceipt receipt(String demandId) {
        return receiptsByDemand.get(demandId);
    }

    public synchronized boolean isDone(String demandId) {
        return receiptsByDemand.containsKey(demandId);
    }

    public synchronized String iceDemandOf(String hazardId) {
        return iceDemandByHazard.get(hazardId);
    }

    public synchronized int createdTick(String demandId) {
        return createdTick.getOrDefault(demandId, 0);
    }

    /** Completed demands of one priority class, and the class total: {done, total}. */
    public synchronized int[] classProgress(int priority) {
        int total = 0;
        int done = 0;
        for (ServiceDemand d : demands.values()) {
            if (d.effectivePriority() == priority) {
                total++;
                if (receiptsByDemand.containsKey(d.demandId())) {
                    done++;
                }
            }
        }
        return new int[]{done, total};
    }

    /** Unfinished demands on one edge. */
    public synchronized List<ServiceDemand> outstandingOn(long edgeId) {
        return demands.values().stream()
                .filter(d -> d.edgeId() == edgeId && !receiptsByDemand.containsKey(d.demandId())).toList();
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

    public synchronized List<Promotion> promotions() {
        return List.copyOf(promotions);
    }
}
