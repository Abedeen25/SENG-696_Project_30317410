package ca.ucalgary.seng696.snowplow.agents;

import java.util.Locale;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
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
    /** Official incidents published and not yet cleared: occurrenceId → edge. */
    private final java.util.Map<String, Long> openIncidents = new java.util.TreeMap<>();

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
        publishProperties(0, 0.0);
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
            openIncidents.put(i.occurrenceId(), i.edgeId());
        });
        entry.clearances().forEach(c -> {
            openIncidents.remove(c.occurrenceId());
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
        publishProperties(t.tick() + 1, entry.forecastCm());
        if (t.last()) {
            decision("scenario ended at tick " + t.tick() + "; signalled scenarioEnded to subscribers");
            state("Scenario ended");
        }
    }

    private double lastForecast;

    /** Parameters and figures shown in the GUI's agent inspector. */
    private void publishProperties(int nextTick, Double forecast) {
        if (forecast != null) {
            lastForecast = forecast;
        }
        property("Snowfall rate", String.format(Locale.ROOT, "×%.2f of the storm script", replay.rate()));
        property("Extra snow scheduled", String.format(Locale.ROOT, "%.1f cm", replay.scheduledExtra(nextTick)));
        property("Snow fallen", String.format(Locale.ROOT, "%.1f cm", ctx.world().totalSnowfallCm()));
        property("Forecast accumulation", String.format(Locale.ROOT, "%.1f cm", lastForecast));
        property("Open official incidents", openIncidents.isEmpty() ? "none" : openIncidents.entrySet().stream()
                .map(e -> e.getKey() + " on edge " + e.getValue()).collect(Collectors.joining(", ")));
        property("Subscribers", ctx.subscriberCount());
    }

    // ---- operator directives ---------------------------------------------------------------------

    @Override
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        DirectiveKind kind;
        try {
            kind = DirectiveKind.valueOf(d.getKind());
        } catch (IllegalArgumentException e) {
            return DirectiveOutcome.refused("unknown directive " + d.getKind());
        }
        int tick = tick(); // the OPERATOR phase precedes this tick's WEATHER phase
        String occ = "op-" + d.getDirectiveId();
        try {
            return weatherDirective(kind, d, tick, occ);
        } finally {
            publishProperties(tick, null);
        }
    }

    private DirectiveOutcome weatherDirective(DirectiveKind kind, OperatorDirective d, int tick, String occ) {
        return switch (kind) {
            case SNOW_BURST -> {
                if (d.getAmount() <= 0 || d.getAmount() > 50) {
                    yield DirectiveOutcome.refused("a burst must be between 0 and 50 cm");
                }
                int n = Math.max(1, d.getTicks());
                replay.addBurst(tick, d.getAmount(), n);
                yield DirectiveOutcome.applied(String.format(Locale.ROOT,
                        "%.1f cm of extra snow over ticks %d–%d (%.2f cm per tick)", d.getAmount(), tick, tick + n - 1,
                        d.getAmount() / n));
            }
            case SNOW_RATE -> {
                if (d.getAmount() < 0 || d.getAmount() > 5) {
                    yield DirectiveOutcome.refused("the rate must be between 0 and 5");
                }
                double before = replay.rate();
                replay.setRate(d.getAmount());
                yield DirectiveOutcome.applied(String.format(Locale.ROOT, "scripted snowfall ×%.2f from tick %d (was ×%.2f)%s",
                        d.getAmount(), tick, before, d.getAmount() == 0 ? ": the snow stops" : ""));
            }
            case REPORT_INCIDENT, HIDDEN_HAZARD -> {
                ScriptedIncident inc;
                try {
                    inc = incident(d, occ, kind == DirectiveKind.REPORT_INCIDENT);
                } catch (IllegalArgumentException e) {
                    yield DirectiveOutcome.refused(e.getMessage());
                }
                if (kind == DirectiveKind.REPORT_INCIDENT) {
                    replay.addIncident(tick, inc);
                    yield DirectiveOutcome.applied(String.format("%s (%s) on edge %d is published as %s in this tick's "
                            + "weather report", inc.category(), inc.severity(), inc.edgeId(), occ));
                }
                ctx.world().placeCondition(inc);
                yield DirectiveOutcome.applied(String.format("%s (%s) placed on edge %d as %s: only a Plow driving "
                        + "it can detect it", inc.category(), inc.severity(), inc.edgeId(), occ));
            }
            case CLEAR_STREET -> {
                long edge = d.getEdgeId();
                java.util.Set<String> ids = new java.util.TreeSet<>();
                openIncidents.forEach((o, e) -> {
                    if (e == edge) {
                        ids.add(o);
                    }
                });
                ctx.world().conditionsOn(edge).forEach(c -> ids.add(c.occurrenceId()));
                if (ids.isEmpty()) {
                    yield DirectiveOutcome.refused("no open incident on edge " + edge);
                }
                for (String o : ids) {
                    replay.addClearance(tick, new ScriptedClearance(o, edge));
                    ctx.world().clearCondition(o);
                }
                yield DirectiveOutcome.applied("clearance of " + ids + " on edge " + edge
                        + " is published in this tick's weather report");
            }
            default -> super.onDirective(d);
        };
    }

    private ScriptedIncident incident(OperatorDirective d, String occ, boolean official) {
        if (ctx.world().network().edge(d.getEdgeId()) == null) {
            throw new IllegalArgumentException("no edge " + d.getEdgeId());
        }
        HazardCategory c;
        Severity sev;
        try {
            c = HazardCategory.valueOf(d.getCategory());
            sev = Severity.valueOf(d.getSeverity());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown category or severity " + d.getCategory() + "/" + d.getSeverity());
        }
        return new ScriptedIncident(occ, d.getEdgeId(), c, sev,
                official ? DetectionSource.OFFICIAL_FEED : DetectionSource.PLOW_SENSOR,
                official ? "reported by the operator" : "placed by the operator");
    }
}
