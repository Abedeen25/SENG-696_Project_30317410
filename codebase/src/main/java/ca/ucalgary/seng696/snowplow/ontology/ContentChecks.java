package ca.ucalgary.seng696.snowplow.ontology;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.List;

/**
 * Receiver-side validation of decoded content (A2 &sect;11.3 "principal validation", &sect;12.1
 * codec checks): missing mandatory slots, invalid enum values and unknown references are reported
 * so the receiver answers NOT-UNDERSTOOD (or rejects) instead of mutating any state.
 */
public final class ContentChecks {

    private ContentChecks() {
    }

    public static List<String> check(PublishAssessment a, StreetNetwork net) {
        List<String> p = new ArrayList<>();
        need(p, a.getHazardId(), "hazardId");
        enumValue(p, a.getCategory(), HazardCategory.class, "category");
        enumValue(p, a.getSeverity(), Severity.class, "severity");
        if (net.edge(a.getEdgeId()) == null) {
            p.add("unknown edge " + a.getEdgeId());
        }
        if (!(a.getConfidence() >= 0 && a.getConfidence() <= 1)) {
            p.add("confidence outside [0,1]: " + a.getConfidence());
        }
        if (a.getEvidenceRevision() <= 0) {
            p.add("evidenceRevision must be positive");
        }
        String e = a.getSuggestedEffect();
        if (e == null || !(e.equals("BLOCK") || e.equals("PRIORITY_ONE") || e.equals("RESOLVE"))) {
            p.add("invalid suggestedEffect " + e);
        }
        return p;
    }

    public static List<String> check(HazardObservation o, StreetNetwork net) {
        List<String> p = new ArrayList<>();
        need(p, o.getObservationId(), "observationId");
        need(p, o.getReporterId(), "reporterId");
        enumValue(p, o.getCategory(), HazardCategory.class, "category");
        if (o.getSeverityHint() != null && !o.getSeverityHint().isBlank()) {
            enumValue(p, o.getSeverityHint(), Severity.class, "severityHint");
        }
        if (net.edge(o.getEdgeId()) == null) {
            p.add("unknown edge " + o.getEdgeId());
        }
        if (o.getObservedTick() < 0) {
            p.add("negative observedTick");
        }
        return p;
    }

    public static List<String> check(ServiceProgress s) {
        List<String> p = new ArrayList<>();
        need(p, s.getAssignmentId(), "assignmentId");
        need(p, s.getPackageId(), "packageId");
        need(p, s.getDemandId(), "demandId");
        need(p, s.getReceiptId(), "receiptId");
        if (s.getRemainingSaltKg() < 0) {
            p.add("negative remainingSaltKg");
        }
        return p;
    }

    public static List<String> check(ExecutePackage e, StreetNetwork net) {
        List<String> p = new ArrayList<>();
        need(p, e.getPackageId(), "packageId");
        if (e.getRoutePackage() == null || e.getRoutePackage().getSteps() == null
                || e.getRoutePackage().getSteps().isEmpty()) {
            p.add("missing ordered steps");
            return p;
        }
        for (StepInfo s : e.getRoutePackage().getSteps()) {
            enumValue(p, s.getMode(), StepMode.class, "mode");
            if (net.edge(s.getEdgeId()) == null) {
                p.add("unknown edge " + s.getEdgeId() + " in step " + s.getSequence());
            }
            if ("SERVICE".equals(s.getMode()) == (s.getDemandId() == null)) {
                p.add("step " + s.getSequence() + ": demandId must be set iff mode is SERVICE");
            }
        }
        return p;
    }

    private static void need(List<String> p, String v, String slot) {
        if (v == null || v.isBlank()) {
            p.add("missing slot " + slot);
        }
    }

    private static <E extends Enum<E>> void enumValue(List<String> p, String v, Class<E> type, String slot) {
        if (v == null) {
            p.add("missing slot " + slot);
            return;
        }
        try {
            Enum.valueOf(type, v);
        } catch (IllegalArgumentException e) {
            p.add("invalid " + slot + " value " + v);
        }
    }
}
