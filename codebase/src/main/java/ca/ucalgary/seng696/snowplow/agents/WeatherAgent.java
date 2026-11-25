package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.WeatherPublisher;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.ontology.ClearanceReport;
import ca.ucalgary.seng696.snowplow.ontology.IncidentReport;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherAvailable;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;

/**
 * WeatherProvider (A2 &sect;8, UC-W1). Replays the storm script: adds snowfall to World once per
 * tick and publishes the same WeatherAvailable report to every subscriber. No prediction or
 * discretionary review.
 *
 * <p>Implemented: subscription handling, per-tick replay, duplicate-tick guard, official
 * incidents and clearances in the report.
 * TODO(A2 &sect;10.5): snow-service threshold crossing creating new demand generations.</p>
 */
public class WeatherAgent extends SnowAgent {

    private WeatherPublisher publisher;
    private int lastPublishedTick = -1;

    public WeatherAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_WEATHER_FEED;
    }

    @Override
    protected void onSetup() {
        publisher = new WeatherPublisher(this);
        addBehaviour(publisher);
        state("Waiting for subscribers");
    }

    @Override
    protected void onTick(TickNotice t) {
        if (t.tick() <= lastPublishedTick) {
            return; // duplicate tick: no repeated accumulation or publication (T2)
        }
        lastPublishedTick = t.tick();
        ScenarioTick entry = ctx.scenario().entryAt(t.tick());
        ctx.world().addSnow(entry.snowfallCm());

        WeatherReport report = stamp(new WeatherReport(), null, 0);
        report.setSnowfallCm(entry.snowfallCm());
        report.setForecastAccumulationCm(entry.forecastCm());
        report.setScenarioEnded(t.last());
        entry.incidents().stream().filter(i -> i.detection() == DetectionSource.OFFICIAL_FEED).forEach(i -> {
            IncidentReport r = new IncidentReport();
            r.setOccurrenceId(i.occurrenceId());
            r.setEdgeId(i.edgeId());
            r.setCategory(i.category().name());
            r.setSeverity(i.severity().name());
            r.setNote(i.note());
            report.getIncidentList().add(r);
        });
        entry.clearances().forEach(c -> {
            ClearanceReport r = new ClearanceReport();
            r.setOccurrenceId(c.occurrenceId());
            r.setEdgeId(c.edgeId());
            report.getClearanceList().add(r);
        });

        int n = publisher.publish(new WeatherAvailable(report));
        if (!report.getIncidentList().isEmpty() || !report.getClearanceList().isEmpty()) {
            decision(String.format("tick %d: published %d official incident(s), %d clearance(s) to %d subscriber(s)",
                    t.tick(), report.getIncidentList().size(), report.getClearanceList().size(), n));
        }
        state(String.format("Publishing · forecast %.1f cm · fallen %.1f cm",
                entry.forecastCm(), ctx.world().totalSnowfallCm()));
        if (t.last()) {
            decision("scenario ended at tick " + t.tick() + "; signalled scenarioEnded to subscribers");
            state("Scenario ended");
        }
    }
}
