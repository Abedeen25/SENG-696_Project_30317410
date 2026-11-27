package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.ContentElement;
import jade.content.ContentManager;
import jade.content.lang.sl.SLCodec;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Round-trips SnowOntology-v1 content through JADE's SLCodec (A2 &sect;12.1 codec checks). */
class SnowOntologyCodecTest {

    private final ContentManager cm = new ContentManager();

    SnowOntologyCodecTest() {
        cm.registerLanguage(new SLCodec(), FIPANames.ContentLanguage.FIPA_SL);
        cm.registerOntology(SnowOntology.getInstance());
    }

    private ContentElement roundTrip(ContentElement ce) throws Exception {
        ACLMessage m = new ACLMessage(ACLMessage.INFORM);
        m.setLanguage(FIPANames.ContentLanguage.FIPA_SL);
        m.setOntology(SnowVocabulary.ONTOLOGY_NAME);
        cm.fillContent(m, ce);
        return cm.extractContent(m);
    }

    @Test
    void weatherAvailableWithIncidentsRoundTrips() throws Exception {
        WeatherReport w = new WeatherReport();
        w.header("run-01", null, 7, 3, 0);
        w.setSnowfallCm(0.4);
        w.setForecastAccumulationCm(2.4);
        IncidentReport i = new IncidentReport();
        i.setOccurrenceId("occ-1");
        i.setEdgeId(4);
        i.setCategory("STALLED_VEHICLE");
        i.setSeverity("HIGH");
        i.setNote("stalled bus");
        w.setIncidentList(List.of(i));

        // incidentList filled, clearanceList empty: must survive SL encoding
        WeatherReport back = assertInstanceOf(WeatherAvailable.class, roundTrip(new WeatherAvailable(w))).getReport();
        assertEquals("run-01", back.getRunId());
        assertEquals(SnowContent.NO_EVENT, back.getEventId());
        assertEquals(7, back.getTick());
        assertEquals(2.4, back.getForecastAccumulationCm(), 1e-9);
        assertEquals(1, back.getIncidentList().size());
        assertEquals("occ-1", back.getIncidentList().get(0).getOccurrenceId());
        assertTrue(back.getClearanceList().isEmpty());
    }

    @Test
    void weatherAvailableWithOnlyClearancesRoundTrips() throws Exception {
        WeatherReport w = new WeatherReport();
        w.header("run-01", "event-01", 240, 9, 1);
        ClearanceReport c = new ClearanceReport();
        c.setOccurrenceId("occ-1");
        c.setEdgeId(4);
        w.setClearanceList(List.of(c));
        w.setScenarioEnded(true);

        WeatherReport back = assertInstanceOf(WeatherAvailable.class, roundTrip(new WeatherAvailable(w))).getReport();
        assertTrue(back.getIncidentList() == null || back.getIncidentList().isEmpty());
        assertEquals("occ-1", back.getClearanceList().get(0).getOccurrenceId());
        assertTrue(back.isScenarioEnded());
    }

    @Test
    void fullSamplePlanRoundTrips() throws Exception {
        var in = ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.sample();
        var snapshot = ca.ucalgary.seng696.snowplow.planning.PlanningFixtures.sampleSnapshot(in);
        var result = new ca.ucalgary.seng696.snowplow.planning.GreedyPackageBuilder(in.network())
                .build(snapshot, new ca.ucalgary.seng696.snowplow.planning.PlanningDeadline(5));
        PlanSummary p = new PlanSummary();
        p.header("run-01", "event-01", 21, 5, 1);
        p.setRequestId("plan-01");
        p.setPlanId(result.planId());
        p.setPackages(result.packages().stream().map(PlanConversions::toInfo).toList());
        p.setValidationStatus("PASS");

        PlanSummary back = assertInstanceOf(PlanReady.class, roundTrip(new PlanReady(p))).getPlan();
        assertEquals(result.packages(), back.getPackages().stream()
                .map(x -> PlanConversions.toDomain(x, result.planId())).toList());
    }

    @Test
    void computePlanActionRoundTrips() throws Exception {
        ComputePlan cp = new ComputePlan();
        cp.header("run-01", "event-01", 22, 3, 2);
        cp.setRequestId("plan-02");
        cp.setSnapshotRevision(2);
        cp.setSnapshotId("snapshot-02");
        cp.setTimeLimitSeconds(5);
        cp.setSeed(17);
        AID planner = new AID("planner@calgary", AID.ISGUID);

        Action back = assertInstanceOf(Action.class, roundTrip(new Action(planner, cp)));
        ComputePlan got = assertInstanceOf(ComputePlan.class, back.getAction());
        assertEquals("plan-02", got.getRequestId());
        assertEquals("snapshot-02", got.getSnapshotId());
        assertEquals(17, got.getSeed());
    }

    @Test
    void planReadyRoundTrips() throws Exception {
        PlanSummary p = new PlanSummary();
        p.header("run-01", "event-01", 23, 4, 2);
        p.setRequestId("plan-02");
        p.setSnapshotRevision(2);
        p.setValidationStatus("PASS"); // deferredDemandIds left empty on purpose

        PlanSummary back = assertInstanceOf(PlanReady.class, roundTrip(new PlanReady(p))).getPlan();
        assertTrue(back.getPackages() == null || back.getPackages().isEmpty());
        assertEquals("PASS", back.getValidationStatus());
    }

    @Test
    void contractNetContentRoundTrips() throws Exception {
        // CFP / accept-proposal: the action carries the whole package
        StepInfo st = new StepInfo();
        st.setSequence(1);
        st.setEdgeId(13);
        st.setDemandId("demand-13");
        st.setMode("SERVICE");
        PackageInfo info = new PackageInfo();
        info.setPackageId("plan-01-pkg-01");
        info.setPriority(1);
        info.setSaltRequiredKg(24);
        info.setDistanceM(900);
        info.setSteps(List.of(st));
        ExecutePackage ep = new ExecutePackage();
        ep.header("run-01", "event-01", 24, 9, 1);
        ep.setPackageId("plan-01-pkg-01");
        ep.setPlanRevision(1);
        ep.setAssignmentId("asg-001");
        ep.setRoutePackage(info);
        AID plow = new AID("plow-1@calgary", AID.ISGUID);
        ExecutePackage back = assertInstanceOf(ExecutePackage.class,
                assertInstanceOf(Action.class, roundTrip(new Action(plow, ep))).getAction());
        assertEquals("asg-001", back.getAssignmentId());
        assertEquals(1, back.getRoutePackage().getSteps().size());
        assertEquals("demand-13", back.getRoutePackage().getSteps().get(0).getDemandId());

        // PROPOSE: the bid
        Bid bid = new Bid();
        bid.setPlowId(2);
        bid.setPackageId("plan-01-pkg-01");
        bid.setPlanRevision(1);
        bid.setCostM(2800);
        bid.setRequiresRefill(true);
        bid.setFeasible(true);
        Bid b = assertInstanceOf(BidOffered.class, roundTrip(new BidOffered(bid))).getBid();
        assertEquals(2, b.getPlowId());
        assertEquals(2800, b.getCostM(), 1e-9);
        assertTrue(b.isRequiresRefill());

        // final result: (done (action …))
        assertInstanceOf(jade.content.onto.basic.Done.class,
                roundTrip(new jade.content.onto.basic.Done(new Action(plow, ep))));
    }

    @Test
    void progressWithBothPositionKindsRoundTrips() throws Exception {
        for (Position pos : List.of(new AtNode(5), new OnEdge(15, 123.5))) {
            ServiceProgress sp = new ServiceProgress();
            sp.header("run-01", "event-01", 23, 44, 2);
            sp.setAssignmentId("asg-007");
            sp.setPackageId("plan-02-pkg-01");
            sp.setStepSequence(4);
            sp.setDemandId("demand-80");
            sp.setReceiptId("receipt-80");
            sp.setCompletedTick(23);
            sp.setCompletionOrdinal(1);
            sp.setRemainingSaltKg(74.0);
            sp.setPosition(pos);
            ServiceProgress back = assertInstanceOf(ProgressRecorded.class, roundTrip(new ProgressRecorded(sp))).getProgress();
            assertEquals("receipt-80", back.getReceiptId());
            assertEquals(pos.getClass(), back.getPosition().getClass());
            if (back.getPosition() instanceof OnEdge e) {
                assertEquals(15, e.getEdgeId());
                assertEquals(123.5, e.getOffsetM(), 1e-9);
            } else {
                assertEquals(5, ((AtNode) back.getPosition()).getNodeId());
            }
        }
    }

    @Test
    void failureIsTheActionReasonPair() throws Exception {
        ExecutePackage ep = new ExecutePackage();
        ep.header("run-01", "event-01", 24, 9, 1);
        ep.setPackageId("plan-01-pkg-02");
        ep.setAssignmentId("asg-002");
        FailureDetail d = new FailureDetail();
        d.setCode("BREAKDOWN");
        d.setReason("breakdown at tick 200");
        d.setAssignmentId("asg-002");
        d.setLastCompletedStep(7);
        d.setUnfinishedDemandIds(List.of("demand-50", "demand-51"));
        d.setPosition(new OnEdge(33, 40.0));
        d.setRemainingSaltKg(112.0);
        jade.content.ContentElementList pair = new jade.content.ContentElementList();
        pair.add(new Action(new AID("plow-2@calgary", AID.ISGUID), ep));
        pair.add(new FailureReported(d));
        jade.content.ContentElementList back = assertInstanceOf(jade.content.ContentElementList.class, roundTrip(pair));
        assertEquals(2, back.size());
        FailureDetail got = assertInstanceOf(FailureReported.class, back.get(1)).getDetail();
        assertEquals("BREAKDOWN", got.getCode());
        assertEquals(List.of("demand-50", "demand-51"), got.getUnfinishedDemandIds());
        assertInstanceOf(OnEdge.class, got.getPosition());
    }

    @Test
    void hazardConversationContentRoundTrips() throws Exception {
        HazardObservation o = new HazardObservation();
        o.header("run-01", "event-01", 143, 3, 0);
        o.setObservationId("obs-plow-1-1");
        o.setReporterId("plow-1");
        o.setEdgeId(15);
        o.setObservedTick(143);
        o.setCategory("ICE");
        o.setSeverityHint("HIGH");
        o.setNote("black ice");
        assertEquals("obs-plow-1-1", assertInstanceOf(ObservationRecorded.class,
                roundTrip(new ObservationRecorded(o))).getObservation().getObservationId());

        PublishAssessment pa = new PublishAssessment();
        pa.header("run-01", "event-01", 144, 4, 1);
        pa.setHazardId("hazard-01");
        pa.setEvidenceRevision(1);
        pa.setEdgeId(15);
        pa.setCategory("ICE");
        pa.setSeverity("HIGH");
        pa.setConfidence(0.72);
        pa.setSuggestedEffect("PRIORITY_ONE");
        pa.setEvidenceIds(List.of("obs-plow-1-1"));
        Action act = assertInstanceOf(Action.class, roundTrip(new Action(new AID("hazard-monitor@calgary", AID.ISGUID), pa)));
        PublishAssessment back = assertInstanceOf(PublishAssessment.class, act.getAction());
        assertEquals(0.72, back.getConfidence(), 1e-9);
        assertEquals(List.of("obs-plow-1-1"), back.getEvidenceIds());

        HazardDecision hd = new HazardDecision();
        hd.header("run-01", "event-01", 144, 50, 1);
        hd.setDecisionId("decision-01");
        hd.setHazardId("hazard-01");
        hd.setEvidenceRevision(1);
        hd.setStatus("VERIFIED");
        hd.setReason("confidence 0.72 ≥ 0.50");
        hd.setDecisionTick(144);
        hd.setEffectIds(List.of("ovr-decision-01-p1", "demand-183"));
        HazardDecision hb = assertInstanceOf(HazardDecisionRecorded.class, roundTrip(new HazardDecisionRecorded(hd))).getDecision();
        assertEquals("VERIFIED", hb.getStatus());
        assertEquals(2, hb.getEffectIds().size());
    }

    @Test
    void planReadyCarriesTheValidationReport() throws Exception {
        PlanSummary p = new PlanSummary();
        p.header("run-01", "event-01", 23, 4, 2);
        p.setRequestId("plan-02");
        p.setValidationStatus("PASS");
        ValidationInfo vi = new ValidationInfo();
        vi.setStatus("PASS");
        vi.setPackagesChecked(5);
        vi.setDemandsCovered(72);
        p.setValidationReport(vi);
        PlanSummary back = assertInstanceOf(PlanReady.class, roundTrip(new PlanReady(p))).getPlan();
        assertEquals(72, back.getValidationReport().getDemandsCovered());
        assertTrue(back.getValidationReport().getViolations() == null || back.getValidationReport().getViolations().isEmpty());
    }

    @Test
    void operatorDirectiveAndItsAnswersRoundTrip() throws Exception {
        OperatorDirective d = new OperatorDirective();
        d.header("run-01", "event-01", 42, 9, 0);
        d.setDirectiveId("dir-007");
        d.setKind("REPORT_INCIDENT");
        d.setEdgeId(19);
        d.setCategory("COLLISION");
        d.setSeverity("HIGH");
        jade.core.AID weather = new jade.core.AID("weather@calgary", jade.core.AID.ISGUID);
        OperatorDirective back = assertInstanceOf(OperatorDirective.class,
                assertInstanceOf(Action.class, roundTrip(new Action(weather, d))).getAction());
        assertEquals("dir-007", back.getDirectiveId());
        assertEquals("REPORT_INCIDENT", back.getKind());
        assertEquals(19, back.getEdgeId());
        assertEquals("", back.getValue()); // empty slots survive positional SL encoding
        assertEquals("HIGH", back.getSeverity());
        assertEquals(42, back.getTick());

        DirectiveResult ok = assertInstanceOf(DirectiveResult.class,
                roundTrip(new DirectiveResult("dir-007", true, "COLLISION (HIGH) on edge 19 is published")));
        assertTrue(ok.isApplied());
        assertEquals("COLLISION (HIGH) on edge 19 is published", ok.getSummary());

        jade.content.ContentElementList refuse = new jade.content.ContentElementList();
        refuse.add(new Action(weather, d));
        refuse.add(new DirectiveResult("dir-007", false, "no edge 19"));
        jade.content.ContentElementList r = assertInstanceOf(jade.content.ContentElementList.class, roundTrip(refuse));
        assertEquals("no edge 19", assertInstanceOf(DirectiveResult.class, r.get(1)).getSummary());
    }
}
