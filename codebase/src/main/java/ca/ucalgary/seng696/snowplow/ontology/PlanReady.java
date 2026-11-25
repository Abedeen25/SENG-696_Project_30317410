package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/**
 * Planner result (A2 Table 9).
 * TODO(A2 &sect;11.3): carry the ordered packages/steps and the full ValidationReport as concepts.
 *
 * <p>FIPA-SL encodes predicate arguments by position, so the payload travels as a single
 * {@link PlanSummary} concept: {@code (PlanReady (PlanSummary :slot value ...))}.</p>
 */
public class PlanReady implements Predicate {

    private PlanSummary plan;

    public PlanReady() {
    }

    public PlanReady(PlanSummary plan) {
        this.plan = plan;
    }

    public PlanSummary getPlan() { return plan; }
    public void setPlan(PlanSummary plan) { this.plan = plan; }
}
