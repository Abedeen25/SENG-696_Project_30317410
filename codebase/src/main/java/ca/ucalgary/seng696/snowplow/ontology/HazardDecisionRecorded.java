package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/** Orchestrator's authoritative review decision (A2 Table 9).
 *
 * <p>FIPA-SL encodes predicate arguments by position, so the payload travels as a single
 * {@link HazardDecision} concept: {@code (HazardDecisionRecorded (HazardDecision :slot value ...))}.</p>
 */
public class HazardDecisionRecorded implements Predicate {

    private HazardDecision decision;

    public HazardDecisionRecorded() {
    }

    public HazardDecisionRecorded(HazardDecision decision) {
        this.decision = decision;
    }

    public HazardDecision getDecision() { return decision; }
    public void setDecision(HazardDecision decision) { this.decision = decision; }
}
