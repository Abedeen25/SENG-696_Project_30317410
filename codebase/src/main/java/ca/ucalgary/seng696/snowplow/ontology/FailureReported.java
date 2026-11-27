package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/**
 * Proposition of a FAILURE reply. The FAILURE content is the FIPA pair
 * {@code ((action …) (FailureReported (FailureDetail …)))}.
 */
public class FailureReported implements Predicate {

    private FailureDetail detail;

    public FailureReported() {
    }

    public FailureReported(FailureDetail detail) {
        this.detail = detail;
    }

    public FailureDetail getDetail() { return detail; }
    public void setDetail(FailureDetail detail) { this.detail = detail; }
}
