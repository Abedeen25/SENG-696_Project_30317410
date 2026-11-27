package ca.ucalgary.seng696.snowplow.monitoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Evaluation bookkeeping written by the Orchestrator and read by the metrics writer
 * (A2 &sect;12.3): event outcome, re-planning, revocations, planner timings and, for every
 * disruption j, the ticks needed for R_j.
 */
public final class RunStats {

    /** One disruption and its recovery (equation 10). */
    public static final class Disruption {
        public final String id;
        public final String kind;
        public final int tick;
        public final Set<String> affectedDemandIds = new TreeSet<>();
        public Integer firstReplacementAwardTick;
        public Integer lastReplacementAwardTick;

        public Disruption(String id, String kind, int tick) {
            this.id = id;
            this.kind = kind;
            this.tick = tick;
        }

        /** R_j, or null when the affected work was not fully re-awarded (censored at the horizon). */
        public Integer recoveryTicks() {
            return lastReplacementAwardTick == null ? null : lastReplacementAwardTick - tick;
        }

        public Integer firstAwardTicks() {
            return firstReplacementAwardTick == null ? null : firstReplacementAwardTick - tick;
        }
    }

    /** Planner timing of one request: computation (planner-side) and end-to-end response. */
    public record PlannerTiming(String requestId, long computeMillis, long responseMillis, String cause) {
    }

    private String policy = "adaptive";
    private String eventStatus = "MONITORING";
    private String eventId;
    private Integer openedTick;
    private Integer closedTick;
    private String outstandingCauses = "";
    private int awards;
    private int revocations;
    private int awardOrderViolations;
    private int completionsBeforeHigherClass;
    private final List<Disruption> disruptions = new ArrayList<>();
    private final List<PlannerTiming> plannerTimings = new ArrayList<>();
    private final Map<Integer, Integer> classCompleteFirstTick = new LinkedHashMap<>();

    public synchronized void policy(String p) { policy = p; }
    public synchronized String policy() { return policy; }

    public synchronized void event(String id, String status) {
        eventId = id;
        eventStatus = status;
    }

    public synchronized String eventStatus() { return eventStatus; }
    public synchronized String eventId() { return eventId; }
    public synchronized void opened(int tick) { openedTick = tick; }
    public synchronized Integer openedTick() { return openedTick; }
    public synchronized void closed(int tick) { closedTick = tick; }
    public synchronized Integer closedTick() { return closedTick; }
    public synchronized void outstandingCauses(String s) { outstandingCauses = s; }
    public synchronized String outstandingCauses() { return outstandingCauses; }
    public synchronized void awarded() { awards++; }
    public synchronized int awards() { return awards; }
    /** An award of class k while a higher-priority package was still unawarded (should stay 0: FR6 gate). */
    public synchronized void awardOrderViolation() { awardOrderViolations++; }
    public synchronized int awardOrderViolations() { return awardOrderViolations; }
    /** A lower-class package finished while a higher-class package was still being driven (allowed, reported). */
    public synchronized void completedBeforeHigherClass() { completionsBeforeHigherClass++; }
    public synchronized int completionsBeforeHigherClass() { return completionsBeforeHigherClass; }
    public synchronized void revoked() { revocations++; }
    public synchronized int revocations() { return revocations; }

    public synchronized Disruption disruption(String id, String kind, int tick) {
        Disruption d = new Disruption(id, kind, tick);
        disruptions.add(d);
        return d;
    }

    public synchronized List<Disruption> disruptions() { return List.copyOf(disruptions); }

    public synchronized void plannerTiming(PlannerTiming t) { plannerTimings.add(t); }
    public synchronized List<PlannerTiming> plannerTimings() { return List.copyOf(plannerTimings); }

    public synchronized void classComplete(int k, int tick) { classCompleteFirstTick.putIfAbsent(k, tick); }
    public synchronized Map<Integer, Integer> classCompleteFirstTick() { return Map.copyOf(classCompleteFirstTick); }
}
