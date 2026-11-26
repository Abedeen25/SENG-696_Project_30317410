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
}
