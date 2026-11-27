package ca.ucalgary.seng696.snowplow.ontology;

import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A2 §12.1 codec checks at the receiver: invalid enums, missing slots and unknown references. */
class ContentChecksTest {

    private final StreetNetwork net = PlanningFixtures.sample().network();

    ContentChecksTest() throws Exception {
    }

    private PublishAssessment assessment() {
        PublishAssessment a = new PublishAssessment();
        a.setHazardId("hazard-01");
        a.setEvidenceRevision(1);
        a.setEdgeId(15);
        a.setCategory("ICE");
        a.setSeverity("HIGH");
        a.setConfidence(0.72);
        a.setSuggestedEffect("PRIORITY_ONE");
        return a;
    }

    @Test
    void validAssessmentPasses() {
        assertTrue(ContentChecks.check(assessment(), net).isEmpty());
    }

    @Test
    void invalidEnumsMissingSlotsAndUnknownReferencesAreReported() {
        PublishAssessment a = assessment();
        a.setCategory("VOLCANO");
        a.setSeverity(null);
        a.setHazardId(" ");
        a.setEdgeId(9999);
        a.setConfidence(1.5);
        a.setSuggestedEffect("DEMOLISH");
        List<String> p = ContentChecks.check(a, net);
        assertTrue(p.contains("invalid category value VOLCANO"), p::toString);
        assertTrue(p.contains("missing slot severity"), p::toString);
        assertTrue(p.contains("missing slot hazardId"), p::toString);
        assertTrue(p.contains("unknown edge 9999"), p::toString);
        assertTrue(p.stream().anyMatch(s -> s.startsWith("confidence outside")), p::toString);
        assertTrue(p.contains("invalid suggestedEffect DEMOLISH"), p::toString);
    }

    @Test
    void observationAndProgressAndPackageChecks() {
        HazardObservation o = new HazardObservation();
        o.setObservationId("obs-1");
        o.setReporterId("plow-1");
        o.setEdgeId(15);
        o.setCategory("ICY");
        assertTrue(ContentChecks.check(o, net).contains("invalid category value ICY"));
        ServiceProgress sp = new ServiceProgress();
        sp.setRemainingSaltKg(-1);
        List<String> p = ContentChecks.check(sp);
        assertTrue(p.contains("missing slot receiptId") && p.contains("negative remainingSaltKg"), p::toString);
        ExecutePackage ep = new ExecutePackage();
        ep.setPackageId("pkg");
        PackageInfo info = new PackageInfo();
        StepInfo s = new StepInfo();
        s.setEdgeId(15);
        s.setMode("SERVICE");
        info.setSteps(List.of(s));
        ep.setRoutePackage(info);
        assertTrue(ContentChecks.check(ep, net).stream().anyMatch(x -> x.contains("demandId must be set")));
    }
}
