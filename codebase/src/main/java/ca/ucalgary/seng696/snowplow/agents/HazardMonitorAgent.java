package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.ServiceDiscovery;
import ca.ucalgary.seng696.snowplow.behaviours.StreamReceiver;
import ca.ucalgary.seng696.snowplow.behaviours.WeatherSubscriber;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.ontology.ClearanceReport;
import ca.ucalgary.seng696.snowplow.ontology.IncidentReport;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;

/**
 * HazardAggregator (A2 &sect;7, UC-H1/H2). Groups and scores evidence; cannot set review status.
 *
 * <p>Implemented: weather subscription, reception of official incidents/clearances and of the
 * Plow observation stream. TODO(A2 &sect;7.2): classification rules, edge/window clustering,
 * one-contribution-per-reporter noisy-OR scoring, and the ReviewHazard Propose to the
 * Orchestrator with decision mirroring.</p>
 */
public class HazardMonitorAgent extends SnowAgent {

    private int incidentsSeen;

    public HazardMonitorAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_HAZARD_MONITORING;
    }

    @Override
    protected void onSetup() {
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_WEATHER_FEED,
                found -> addBehaviour(new WeatherSubscriber(this, found.get(0), this::onWeather))));
        addBehaviour(new StreamReceiver(this, SnowVocabulary.PROTOCOL_OBSERVATION,
                m -> decision("observation from " + m.getSender().getLocalName() + " received (aggregation TODO)")));
        state("Watching · no hazards");
    }

    private void onWeather(WeatherReport w) {
        for (IncidentReport i : w.getIncidentList()) {
            incidentsSeen++;
            decision(String.format("official incident %s: %s/%s on edge %d → classification & scoring TODO",
                    i.getOccurrenceId(), i.getCategory(), i.getSeverity(), i.getEdgeId()));
        }
        for (ClearanceReport c : w.getClearanceList()) {
            decision("official clearance of " + c.getOccurrenceId() + " on edge " + c.getEdgeId()
                    + " → forward to reviewer TODO");
        }
        state("Watching · " + incidentsSeen + " official incident(s) seen");
    }
}
