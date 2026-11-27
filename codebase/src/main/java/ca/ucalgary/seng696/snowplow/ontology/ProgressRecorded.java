package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/**
 * ReportProgress stream item (A2 Table 9, Listing 2).
 * The progress carries the Plow position as an {@link AtNode} or {@link OnEdge} concept (A2 &sect;11.4).
 *
 * <p>FIPA-SL encodes predicate arguments by position, so the payload travels as a single
 * {@link ServiceProgress} concept: {@code (ProgressRecorded (ServiceProgress :slot value ...))}.</p>
 */
public class ProgressRecorded implements Predicate {

    private ServiceProgress progress;

    public ProgressRecorded() {
    }

    public ProgressRecorded(ServiceProgress progress) {
        this.progress = progress;
    }

    public ServiceProgress getProgress() { return progress; }
    public void setProgress(ServiceProgress progress) { this.progress = progress; }
}
