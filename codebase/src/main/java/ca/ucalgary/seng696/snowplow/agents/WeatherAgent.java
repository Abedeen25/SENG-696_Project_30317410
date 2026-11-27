package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.WeatherPublisher;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.ontology.ClearanceReport;
import ca.ucalgary.seng696.snowplow.ontology.IncidentReport;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherAvailable;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import ca.ucalgary.seng696.snowplow.simulation.Phase;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import ca.ucalgary.seng696.snowplow.simulation.WeatherReplay;

import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * WeatherProvider (A2 &sect;8, UC-W1). In the WEATHER phase of each tick it replays the storm
 * script ({@link WeatherReplay}): snowfall is added to World once, a new snow generation is
 * created where accumulated snow crosses the service threshold, and the same WeatherAvailable
 * report (forecast, official incidents and clearances, end-of-scenario flag) goes to every
 * subscriber. No prediction or discretionary review.
 */
public class WeatherAgent extends SnowAgent {

    private WeatherPublisher publisher;
    private WeatherReplay replay;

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
        replay = new WeatherReplay(ctx.scenario(), ctx.world(), ctx.config().getDouble("snow.serviceThresholdCm"));
        addBehaviour(publisher);
        state("Waiting for subscribers");
    }

    @Override
    protected void onTick(TickNotice t) {
        if (!t.is(Phase.WEATHER)) {
            return;
        }
        WeatherReplay.Step step = replay.replay(t.tick());
        if (step == null) {
            return; // duplicate tick (T2)
        }
        ScenarioTick entry = step.entry();
        if (!step.newDemand().isEmpty()) {
            for (ServiceDemand d : step.newDemand()) {
                record("DEMAND", "demandId=" + d.demandId() + ";edgeId=" + d.edgeId() + ";generation="
                        + d.generation() + ";priority=" + d.effectivePriority() + ";cause=snow");
            }
            TreeMap<Integer, Long> byClass = step.newDemand().stream().collect(Collectors.groupingBy(
                    ServiceDemand::effectivePriority, TreeMap::new, Collectors.counting()));
            decision(String.format("snow on %d edge(s) crossed %.1f cm → new generation: %d pass(es) %s",
                    step.crossedEdges().size(), ctx.config().getDouble("snow.serviceThresholdCm"),
                    step.newDemand().size(), byClass.entrySet().stream()
                            .map(e -> "class " + e.getKey() + ": " + e.getValue())
                            .collect(Collectors.joining(", ", "(", ")"))));
        }

        WeatherReport report = stamp(new WeatherReport(), ctx.world().ledger().eventId(), 0);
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
        state(String.format("Publishing · forecast %.1f cm · fallen %.1f cm", entry.forecastCm(),
                ctx.world().totalSnowfallCm()));
        if (t.last()) {
            decision("scenario ended at tick " + t.tick() + "; signalled scenarioEnded to subscribers");
            state("Scenario ended");
        }
    }
}
