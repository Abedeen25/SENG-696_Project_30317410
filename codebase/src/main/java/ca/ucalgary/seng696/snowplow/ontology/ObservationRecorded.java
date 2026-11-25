package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/** ReportHazard stream item from a Plow (A2 Table 9).
 *
 * <p>FIPA-SL encodes predicate arguments by position, so the payload travels as a single
 * {@link HazardObservation} concept: {@code (ObservationRecorded (HazardObservation :slot value ...))}.</p>
 */
public class ObservationRecorded implements Predicate {

    private HazardObservation observation;

    public ObservationRecorded() {
    }

    public ObservationRecorded(HazardObservation observation) {
        this.observation = observation;
    }

    public HazardObservation getObservation() { return observation; }
    public void setObservation(HazardObservation observation) { this.observation = observation; }
}
