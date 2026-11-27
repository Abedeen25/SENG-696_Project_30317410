package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.onto.BeanOntology;
import jade.content.onto.BeanOntologyException;
import jade.content.onto.Ontology;

/**
 * SnowOntology-v1 (A2 &sect;3.3, &sect;11.1): concepts, agent actions and predicates encoded
 * with FIPA-SL by every agent.
 */
public final class SnowOntology extends BeanOntology {

    private static final Ontology INSTANCE = new SnowOntology();

    public static Ontology getInstance() {
        return INSTANCE;
    }

    private SnowOntology() {
        super(SnowVocabulary.ONTOLOGY_NAME);
        try {
            // Concepts
            add(IncidentReport.class, false);
            add(ClearanceReport.class, false);
            add(Bid.class, false);
            add(WeatherReport.class, false);
            add(StepInfo.class, false);
            add(PackageInfo.class, false);
            add(PlanSummary.class, false);
            add(ServiceProgress.class, false);
            add(HazardObservation.class, false);
            add(HazardDecision.class, false);
            add(Position.class, false);
            add(AtNode.class, true);
            add(OnEdge.class, true);
            add(FailureDetail.class, false);
            add(ValidationInfo.class, false);
            // Agent actions
            add(ComputePlan.class, false);
            add(ExecutePackage.class, false);
            add(PublishAssessment.class, false);
            add(OperatorDirective.class, false);
            // Predicates
            add(WeatherAvailable.class, false);
            add(PlanReady.class, false);
            add(BidOffered.class, false);
            add(ProgressRecorded.class, false);
            add(ObservationRecorded.class, false);
            add(HazardDecisionRecorded.class, false);
            add(FailureReported.class, false);
            add(DirectiveResult.class, false);
        } catch (BeanOntologyException e) {
            throw new IllegalStateException("Cannot build " + SnowVocabulary.ONTOLOGY_NAME, e);
        }
    }
}
