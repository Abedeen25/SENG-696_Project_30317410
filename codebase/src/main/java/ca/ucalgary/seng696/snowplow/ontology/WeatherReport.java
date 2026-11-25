package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Concept;

import java.util.ArrayList;
import java.util.List;

/**
 * Weather replay for one tick: snowfall, forecast, official incidents and clearances.
 * Carried inside the {@link WeatherAvailable} predicate; concepts encode slots by name, so
 * optional and empty-list slots are allowed.
 */
public class WeatherReport extends SnowContent implements Concept {

    private double snowfallCm;
    private double forecastAccumulationCm;
    private List<IncidentReport> incidentList = new ArrayList<>();
    private List<ClearanceReport> clearanceList = new ArrayList<>();
    private boolean scenarioEnded;

    public double getSnowfallCm() { return snowfallCm; }
    public void setSnowfallCm(double snowfallCm) { this.snowfallCm = snowfallCm; }
    public double getForecastAccumulationCm() { return forecastAccumulationCm; }
    public void setForecastAccumulationCm(double v) { this.forecastAccumulationCm = v; }
    public List<IncidentReport> getIncidentList() { return incidentList; }
    public void setIncidentList(List<IncidentReport> incidentList) { this.incidentList = incidentList; }
    public List<ClearanceReport> getClearanceList() { return clearanceList; }
    public void setClearanceList(List<ClearanceReport> clearanceList) { this.clearanceList = clearanceList; }
    public boolean isScenarioEnded() { return scenarioEnded; }
    public void setScenarioEnded(boolean scenarioEnded) { this.scenarioEnded = scenarioEnded; }
}
