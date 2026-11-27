package ca.ucalgary.seng696.snowplow.environment;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.Severity;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared hazard register view (A2 Table 3, &sect;10.3). Two writers with separate permissions:
 * the Hazard Monitor writes evidence (category, severity, confidence, revision) and the
 * Orchestrator alone writes the review status. Read by the monitor UI and the metrics.
 */
public final class HazardBoard {

    /** One hazard as currently known. */
    public record Entry(String hazardId, long edgeId, HazardCategory category, Severity severity, double confidence,
                        int revision, HazardStatus status, String previousCandidateId, int observations,
                        int firstTick, String lastDecision) {
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    /** Monitor permission: evidence only; a new hazard starts as NEW, an existing status is kept. */
    public synchronized void writeEvidence(String hazardId, long edgeId, HazardCategory category, Severity severity,
                                           double confidence, int revision, String previousCandidateId,
                                           int observations, int tick) {
        Entry old = entries.get(hazardId);
        entries.put(hazardId, new Entry(hazardId, edgeId, category, severity, confidence, revision,
                old == null ? HazardStatus.NEW : old.status(), previousCandidateId, observations,
                old == null ? tick : old.firstTick(), old == null ? null : old.lastDecision()));
    }

    /** Orchestrator permission: authoritative status and the decision that set it. */
    public synchronized void writeStatus(String hazardId, HazardStatus status, String decision) {
        Entry e = entries.get(hazardId);
        if (e != null) {
            entries.put(hazardId, new Entry(e.hazardId(), e.edgeId(), e.category(), e.severity(), e.confidence(),
                    e.revision(), status, e.previousCandidateId(), e.observations(), e.firstTick(), decision));
        }
    }

    public synchronized List<Entry> all() {
        return List.copyOf(entries.values());
    }

    public synchronized Entry get(String hazardId) {
        return entries.get(hazardId);
    }
}
