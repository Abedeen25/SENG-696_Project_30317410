package ca.ucalgary.seng696.snowplow.hazard;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.Severity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Orchestrator's HazardReviewer policy (A2 &sect;4.1.3, &sect;7.2, UC-O3): the only place
 * review status changes. Verify a NEW hazard when its confidence reaches the threshold or its
 * severity is CRITICAL, otherwise dismiss it. Legal transitions only: NEW &rarr; VERIFIED |
 * DISMISSED, VERIFIED &rarr; RESOLVED. A repeated or stale proposal replays the existing decision
 * and has no new effect, so an accepted revision delivered twice never adds a second ice pass.
 */
public final class HazardAuthority {

    /** A PublishAssessment offer, decoded. */
    public record Assessment(String hazardId, int evidenceRevision, long edgeId, HazardCategory category,
                             Severity severity, double confidence, String suggestedEffect, List<String> evidenceIds) {
    }

    /**
     * One recorded decision. {@code changed} is true only when the status moved, which is when the
     * caller applies (or ends) the effect.
     */
    public record Decision(String decisionId, String hazardId, int evidenceRevision, HazardStatus outcome,
                           String reason, int tick, boolean changed) {
    }

    private record Known(long edgeId, HazardCategory category, HazardStatus status, int decidedRevision,
                         Decision last) {
    }

    private double verifyThreshold;
    private final Map<String, Known> hazards = new LinkedHashMap<>();
    private final List<Decision> history = new ArrayList<>();
    private int nextDecision = 1;

    public HazardAuthority(double verifyThreshold) {
        this.verifyThreshold = verifyThreshold;
    }

    /** Confidence needed to verify (operator directive SET_VERIFY_THRESHOLD). */
    public double verifyThreshold() {
        return verifyThreshold;
    }

    public void setVerifyThreshold(double t) {
        this.verifyThreshold = t;
    }

    /** Applies the review policy to an assessment. */
    public Decision review(Assessment a, int tick) {
        Known k = hazards.get(a.hazardId());
        if (k != null && k.last() != null && a.evidenceRevision() <= k.decidedRevision()) {
            return replay(k.last()); // duplicate or stale proposal: replay, no new effect
        }
        if (k != null && k.status() != HazardStatus.NEW) {
            // Already decided; newer evidence is recorded but the terminal/verified status stands.
            Decision d = record(a.hazardId(), a.evidenceRevision(), k.status(),
                    "status " + k.status() + " stands; evidence revision " + a.evidenceRevision() + " noted", tick,
                    false);
            hazards.put(a.hazardId(), new Known(k.edgeId(), k.category(), k.status(), a.evidenceRevision(), d));
            return d;
        }
        boolean verify = a.confidence() >= verifyThreshold || a.severity() == Severity.CRITICAL;
        String reason = verify
                ? (a.confidence() >= verifyThreshold
                ? String.format("confidence %.2f ≥ %.2f", a.confidence(), verifyThreshold)
                : "severity CRITICAL")
                : String.format("confidence %.2f < %.2f and severity %s", a.confidence(), verifyThreshold, a.severity());
        HazardStatus outcome = verify ? HazardStatus.VERIFIED : HazardStatus.DISMISSED;
        Decision d = record(a.hazardId(), a.evidenceRevision(), outcome, reason, tick, true);
        hazards.put(a.hazardId(), new Known(a.edgeId(), a.category(), outcome, a.evidenceRevision(), d));
        return d;
    }

    /** VERIFIED &rarr; RESOLVED once the hazard's clear/service condition holds. */
    public Decision resolve(String hazardId, String reason, int tick) {
        Known k = hazards.get(hazardId);
        if (k == null || k.status() != HazardStatus.VERIFIED) {
            return k == null ? null : replay(k.last()); // illegal transition: replay, no effect
        }
        Decision d = record(hazardId, k.decidedRevision(), HazardStatus.RESOLVED, reason, tick, true);
        hazards.put(hazardId, new Known(k.edgeId(), k.category(), HazardStatus.RESOLVED, k.decidedRevision(), d));
        return d;
    }

    private static Decision replay(Decision d) {
        return new Decision(d.decisionId(), d.hazardId(), d.evidenceRevision(), d.outcome(), d.reason(), d.tick(), false);
    }

    private Decision record(String hazardId, int revision, HazardStatus outcome, String reason, int tick,
                            boolean changed) {
        Decision d = new Decision(String.format("decision-%02d", nextDecision++), hazardId, revision, outcome, reason,
                tick, changed);
        history.add(d);
        return d;
    }

    public HazardStatus status(String hazardId) {
        Known k = hazards.get(hazardId);
        return k == null ? null : k.status();
    }

    public HazardCategory category(String hazardId) {
        Known k = hazards.get(hazardId);
        return k == null ? null : k.category();
    }

    public Long edgeId(String hazardId) {
        Known k = hazards.get(hazardId);
        return k == null ? null : k.edgeId();
    }

    /** Verified (unresolved) hazards. */
    public List<String> verified() {
        return hazards.entrySet().stream().filter(e -> e.getValue().status() == HazardStatus.VERIFIED)
                .map(Map.Entry::getKey).toList();
    }

    public List<Decision> history() {
        return List.copyOf(history);
    }
}
