package ca.ucalgary.seng696.snowplow.hazard;

import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.SourceKind;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** T7 and A2 §7.2: classification, clustering, noisy-OR with one contribution per reporter. */
class HazardRegisterTest {

    private HazardRegister register() throws Exception {
        return new HazardRegister(PlanningFixtures.sample().network(), 10, 0.9, 0.8);
    }

    @Test
    void workedExampleOfEquationFive() throws Exception {
        HazardRegister r = register();
        HazardRegister.Result a = r.accept("obs-1", "plow-1", SourceKind.PLOW, 15, 90, "ICE", "HIGH", "");
        assertEquals(0.72, r.get(a.hazardId()).orElseThrow().confidence(), 1e-9, "one plow report, c = 0.9");
        // Independent official report with c = 0.8: 1 - (1 - 0.72)^2 = 0.9216 (A2 §7.2)
        r.accept("obs-official-1", "official-feed", SourceKind.OFFICIAL, 15, 92, "ICE", "HIGH", "");
        assertEquals(0.9216, r.get(a.hazardId()).orElseThrow().confidence(), 1e-9);
        assertEquals(2, r.get(a.hazardId()).orElseThrow().revision(), "score change → new evidence revision");
    }

    @Test
    void duplicateReportAndSameReporterDoNotRaiseConfidence() throws Exception {
        HazardRegister r = register();
        HazardRegister.Result a = r.accept("obs-1", "plow-1", SourceKind.PLOW, 15, 90, "ICE", "HIGH", "");
        assertEquals(HazardRegister.Outcome.DUPLICATE,
                r.accept("obs-1", "plow-1", SourceKind.PLOW, 15, 90, "ICE", "HIGH", "").outcome());
        HazardRegister.Result again = r.accept("obs-2", "plow-1", SourceKind.PLOW, 15, 91, "ICE", "HIGH", "");
        assertEquals(a.hazardId(), again.hazardId(), "same edge and category within the window");
        assertEquals(0.72, r.get(a.hazardId()).orElseThrow().confidence(), 1e-9, "one contribution per reporter");
        assertEquals(1, r.get(a.hazardId()).orElseThrow().revision(), "unchanged score: same revision");
    }

    @Test
    void invalidEvidenceIsRejectedWithAReason() throws Exception {
        HazardRegister r = register();
        assertEquals(HazardRegister.Outcome.REJECTED,
                r.accept("o1", "plow-1", SourceKind.PLOW, 9999, 1, "ICE", "HIGH", "").outcome());
        assertEquals(HazardRegister.Outcome.REJECTED,
                r.accept("o2", "plow-1", SourceKind.PLOW, 15, 1, "VOLCANO", "HIGH", "").outcome());
        assertEquals(HazardRegister.Outcome.REJECTED,
                r.accept("o3", "plow-1", SourceKind.PLOW, 15, 1, "ICE", "EXTREME", "").outcome());
        assertTrue(r.all().isEmpty());
    }

    @Test
    void clustersAreEdgeSpecificAndWindowed() throws Exception {
        HazardRegister r = register();
        String h1 = r.accept("o1", "plow-1", SourceKind.PLOW, 15, 10, "ICE", "HIGH", "").hazardId();
        String other = r.accept("o2", "plow-2", SourceKind.PLOW, 16, 10, "ICE", "HIGH", "").hazardId();
        assertNotEquals(h1, other, "the twin direction is a separate hazard");
        String late = r.accept("o3", "plow-2", SourceKind.PLOW, 15, 40, "ICE", "HIGH", "").hazardId();
        assertNotEquals(h1, late, "outside the window: a new occurrence");
    }

    @Test
    void evidenceForADismissedHazardCreatesALinkedReconsideration() throws Exception {
        HazardRegister r = register();
        String h = r.accept("o1", "plow-1", SourceKind.PLOW, 4, 10, "STALLED_VEHICLE", "LOW", "").hazardId();
        r.markProposed(h, 1);
        r.mirror(h, HazardStatus.DISMISSED, "decision-01", 1);
        HazardRegister.Result again = r.accept("o2", "plow-2", SourceKind.PLOW, 4, 12, "STALLED_VEHICLE", "HIGH", "");
        HazardRegister.Candidate c = r.get(again.hazardId()).orElseThrow();
        assertNotEquals(h, c.hazardId(), "the dismissed decision is not rewritten");
        assertEquals(h, c.previousCandidateId());
        assertEquals(List.of("o1", "o2"), c.evidenceIds(), "inherited evidence plus the new observation");
        assertEquals(HazardStatus.DISMISSED, r.get(h).orElseThrow().status());
        assertEquals(1, r.needingReview().size());
    }
}
