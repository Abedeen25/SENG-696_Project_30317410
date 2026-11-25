package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/** WeatherUpdate notification (A2 Table 9). Identical for every subscriber in a tick.
 *
 * <p>FIPA-SL encodes predicate arguments by position, so the payload travels as a single
 * {@link WeatherReport} concept: {@code (WeatherAvailable (WeatherReport :slot value ...))}.</p>
 */
public class WeatherAvailable implements Predicate {

    private WeatherReport report;

    public WeatherAvailable() {
    }

    public WeatherAvailable(WeatherReport report) {
        this.report = report;
    }

    public WeatherReport getReport() { return report; }
    public void setReport(WeatherReport report) { this.report = report; }
}
