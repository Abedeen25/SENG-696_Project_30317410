package ca.ucalgary.seng696.snowplow.hazard;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.SourceKind;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The Hazard Monitor's evidence register (A2 &sect;7, UC-H1/H2): validates and classifies typed
 * observations, clusters them into edge-specific hazards and scores each hazard with the
 * noisy-OR rule of equation (5) over one contribution per distinct reporter. It writes evidence
 * and scores only; review status is a mirror of the Orchestrator's decisions.
 *
 * <p>Clustering: an observation joins a hazard on the same directed edge with the same category
 * that is still under review and was last observed within the window, or one that is verified
 * and not yet resolved (an ongoing condition). Evidence for a hazard dismissed within the window
 * creates a linked reconsideration candidate that inherits the earlier evidence; the dismissed
 * decision stays in history. Anything else starts a new hazard.</p>
 */
public final class HazardRegister {

    /** One accepted, immutable observation. */
    public record Evidence(String observationId, String reporterId, SourceKind source, long edgeId, int tick,
                           HazardCategory category, Severity severity, double ruleConfidence, String note) {
    }

    /** What happened to a submitted observation. */
    public enum Outcome { ADDED, DUPLICATE, REJECTED }

    public record Result(Outcome outcome, String hazardId, boolean changed, String reason) {
    }

    /** A hazard candidate as the Monitor knows it. */
    public static final class Candidate {
        final String hazardId;
        final long edgeId;
        final HazardCategory category;
        final String previousCandidateId;
        final int windowStart;
        int lastTick;
        int revision;
        double confidence;
        Severity severity = Severity.LOW;
        final List<Evidence> evidence = new ArrayList<>();
        final List<Evidence> inherited = new ArrayList<>();
        HazardStatus mirrored = HazardStatus.NEW;
        int proposedRevision;
        boolean reviewPending;
        String lastDecisionId;

        Candidate(String hazardId, long edgeId, HazardCategory category, String previousCandidateId, int tick) {
            this.hazardId = hazardId;
            this.edgeId = edgeId;
            this.category = category;
            this.previousCandidateId = previousCandidateId;
            this.windowStart = tick;
            this.lastTick = tick;
        }

        public String hazardId() { return hazardId; }
        public long edgeId() { return edgeId; }
        public HazardCategory category() { return category; }
        public String previousCandidateId() { return previousCandidateId; }
        public int windowStart() { return windowStart; }
        public int revision() { return revision; }
        public double confidence() { return confidence; }
        public Severity severity() { return severity; }
        public HazardStatus status() { return mirrored; }
        public String lastDecisionId() { return lastDecisionId; }
        public List<Evidence> evidence() { return List.copyOf(evidence); }

        /** Own plus inherited evidence ids. */
        public List<String> evidenceIds() {
            List<String> ids = new ArrayList<>();
            inherited.forEach(e -> ids.add(e.observationId()));
            evidence.forEach(e -> ids.add(e.observationId()));
            return ids;
        }

        /** OBSTRUCTION, COLLISION and STALLED_VEHICLE block the edge; ICE adds a class-1 pass. */
        public String suggestedEffect() {
            return category.blocksEdge() ? "BLOCK" : "PRIORITY_ONE";
        }
    }

    private final StreetNetwork network;
    private final int windowTicks;
    private double weightOfficial;
    private double weightPlow;
    private final Map<String, Candidate> hazards = new LinkedHashMap<>();
    private final Set<String> seenObservations = new HashSet<>();
    private int nextHazard = 1;

    public HazardRegister(StreetNetwork network, int windowTicks, double weightOfficial, double weightPlow) {
        this.network = network;
        this.windowTicks = windowTicks;
        this.weightOfficial = weightOfficial;
        this.weightPlow = weightPlow;
    }

    /** Reporter weights of equation (5) (operator directive SET_TRUST). New scores use them. */
    public void setWeights(double official, double plow) {
        this.weightOfficial = official;
        this.weightPlow = plow;
    }

    public double weightOfficial() { return weightOfficial; }
    public double weightPlow() { return weightPlow; }

    /** UC-H1: validate, classify, cluster and rescore one observation. */
    public Result accept(String observationId, String reporterId, SourceKind source, long edgeId, int tick,
                         String category, String severityHint, String note) {
        if (observationId == null || observationId.isBlank() || reporterId == null || reporterId.isBlank()) {
            return new Result(Outcome.REJECTED, null, false, "missing observation or reporter id");
        }
        if (!seenObservations.add(observationId)) {
            return new Result(Outcome.DUPLICATE, null, false, "duplicate observation " + observationId);
        }
        if (network.edge(edgeId) == null) {
            return new Result(Outcome.REJECTED, null, false, "unknown edge " + edgeId);
        }
        if (tick < 0) {
            return new Result(Outcome.REJECTED, null, false, "invalid tick " + tick);
        }
        ClassificationRules.Classified c;
        try {
            c = ClassificationRules.classify(category, severityHint, source);
        } catch (IllegalArgumentException | NullPointerException e) {
            return new Result(Outcome.REJECTED, null, false, "invalid category/severity " + category + "/" + severityHint);
        }
        Evidence ev = new Evidence(observationId, reporterId, source, edgeId, tick, c.category(), c.severity(),
                c.ruleConfidence(), note);

        Candidate h = find(edgeId, c.category(), tick);
        if (h == null) {
            Candidate dismissed = findDismissed(edgeId, c.category(), tick);
            h = new Candidate(String.format("hazard-%02d", nextHazard++), edgeId, c.category(),
                    dismissed == null ? null : dismissed.hazardId, tick);
            if (dismissed != null) {
                h.inherited.addAll(dismissed.inherited);
                h.inherited.addAll(dismissed.evidence);
            }
            hazards.put(h.hazardId, h);
        }
        h.evidence.add(ev);
        h.lastTick = Math.max(h.lastTick, tick);
        double before = h.confidence;
        Severity sevBefore = h.severity;
        rescore(h);
        boolean changed = h.revision == 0 || Math.abs(before - h.confidence) > 1e-12 || sevBefore != h.severity;
        if (changed) {
            h.revision++;
        }
        return new Result(Outcome.ADDED, h.hazardId, changed, null);
    }

    private Candidate find(long edgeId, HazardCategory category, int tick) {
        for (Candidate h : hazards.values()) {
            if (h.edgeId != edgeId || h.category != category) {
                continue;
            }
            if (h.mirrored == HazardStatus.VERIFIED) {
                return h;
            }
            if (h.mirrored == HazardStatus.NEW && tick - h.lastTick <= windowTicks) {
                return h;
            }
        }
        return null;
    }

    private Candidate findDismissed(long edgeId, HazardCategory category, int tick) {
        Candidate latest = null;
        for (Candidate h : hazards.values()) {
            if (h.edgeId == edgeId && h.category == category && h.mirrored == HazardStatus.DISMISSED
                    && tick - h.lastTick <= windowTicks) {
                latest = h;
            }
        }
        return latest;
    }

    /** Equation (5): noisy-OR over the strongest eligible observation of each distinct reporter. */
    private void rescore(Candidate h) {
        List<Evidence> all = new ArrayList<>(h.inherited);
        all.addAll(h.evidence);
        Map<String, Evidence> best = new HashMap<>();
        for (Evidence e : all) {
            best.merge(e.reporterId(), e, (a, b) -> {
                int c = Double.compare(b.ruleConfidence(), a.ruleConfidence());
                if (c != 0) {
                    return c > 0 ? b : a;
                }
                return a.observationId().compareTo(b.observationId()) <= 0 ? a : b; // ties: observation id
            });
        }
        h.confidence = noisyOr(best.values().stream()
                .map(e -> (e.source() == SourceKind.OFFICIAL ? weightOfficial : weightPlow) * e.ruleConfidence())
                .toList());
        h.severity = all.stream().map(Evidence::severity).max(Comparator.naturalOrder()).orElse(Severity.LOW);
    }

    /** C = 1 - prod(1 - w_i c_i). */
    public static double noisyOr(List<Double> weightedConfidences) {
        double miss = 1.0;
        for (double wc : weightedConfidences) {
            miss *= (1.0 - Math.max(0, Math.min(1, wc)));
        }
        return 1.0 - miss;
    }

    // ---- UC-H2: review bookkeeping ---------------------------------------------------------------

    /** Hazards under review whose current evidence revision has not been proposed yet. */
    public List<Candidate> needingReview() {
        return hazards.values().stream()
                .filter(h -> h.mirrored == HazardStatus.NEW && !h.reviewPending && h.revision > h.proposedRevision)
                .toList();
    }

    public void markProposed(String hazardId, int revision) {
        Candidate h = hazards.get(hazardId);
        h.proposedRevision = revision;
        h.reviewPending = true;
    }

    /** Review timed out: keep the candidate unresolved and propose again at the next review phase. */
    public void reviewMissing(String hazardId) {
        Candidate h = hazards.get(hazardId);
        if (h != null) {
            h.reviewPending = false;
            h.proposedRevision = 0;
        }
    }

    /**
     * Mirrors the reviewer's decision. A decision for an older revision than one already mirrored
     * is kept only as history (never overwrites a newer decision).
     */
    public boolean mirror(String hazardId, HazardStatus status, String decisionId, int evidenceRevision) {
        Candidate h = hazards.get(hazardId);
        if (h == null) {
            return false;
        }
        h.reviewPending = false;
        if (evidenceRevision < h.proposedRevision && h.mirrored != HazardStatus.NEW) {
            return false;
        }
        h.mirrored = status;
        h.lastDecisionId = decisionId;
        return true;
    }

    /** Verified blocking hazards on the edge a scripted clearance names. */
    public List<Candidate> forClearance(long edgeId) {
        return hazards.values().stream()
                .filter(h -> h.edgeId == edgeId && h.category.blocksEdge() && h.mirrored == HazardStatus.VERIFIED)
                .toList();
    }

    public Optional<Candidate> get(String hazardId) {
        return Optional.ofNullable(hazards.get(hazardId));
    }

    public List<Candidate> all() {
        return List.copyOf(hazards.values());
    }
}
