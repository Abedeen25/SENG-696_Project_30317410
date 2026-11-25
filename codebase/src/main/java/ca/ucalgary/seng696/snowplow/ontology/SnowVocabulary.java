package ca.ucalgary.seng696.snowplow.ontology;

/** Names shared by every agent: ontology, language, protocols and DF service types (A2 &sect;3.1, &sect;11). */
public final class SnowVocabulary {

    private SnowVocabulary() {
    }

    public static final String ONTOLOGY_NAME = "SnowOntology-v1";

    // ---- DF service types (A2 &sect;3.1) -------------------------------------------------
    public static final String SERVICE_COORDINATION = "snow-coordination";
    public static final String SERVICE_ROUTE_PLANNING = "route-planning";
    public static final String SERVICE_PLOWING = "plowing";
    public static final String SERVICE_HAZARD_MONITORING = "hazard-monitoring";
    public static final String SERVICE_WEATHER_FEED = "weather-feed";

    // ---- Domain protocols (A2 Table 8) ----------------------------------------------------
    // Request, Contract Net, Propose and Subscribe use the FIPA protocol names that JADE's
    // behaviours set (fipa-request, fipa-contract-net, fipa-propose, fipa-subscribe).
    // The two application streams have their own protocol names.
    public static final String PROTOCOL_PROGRESS = "snow-progress-v1";
    public static final String PROTOCOL_OBSERVATION = "snow-observation-v1";

    /** Gaia conversation names, used as conversation-id prefixes and in the UI. */
    public static final String CONV_WEATHER_UPDATE = "WeatherUpdate";
    public static final String CONV_REQUEST_PLAN = "RequestPlan";
    public static final String CONV_ALLOCATE_ROUTES = "AllocateRoutes";
    public static final String CONV_REPORT_PROGRESS = "ReportProgress";
    public static final String CONV_REPORT_HAZARD = "ReportHazard";
    public static final String CONV_REVIEW_HAZARD = "ReviewHazard";

    // ---- Agent local names (A2 &sect;11.4 examples) --------------------------------------
    public static final String PLATFORM_ID = "calgary";
    public static final String AGENT_ORCHESTRATOR = "orchestrator";
    public static final String AGENT_PLANNER = "planner";
    public static final String AGENT_HAZARD_MONITOR = "hazard-monitor";
    public static final String AGENT_WEATHER = "weather";
    public static final String PLOW_PREFIX = "plow-";

    public static String plowName(long plowId) {
        return PLOW_PREFIX + plowId;
    }

    /** Gaia roles played by each agent type (A2 Figure 2, Table 4). */
    public static String gaiaRoles(String agentLocalName) {
        if (agentLocalName.startsWith(PLOW_PREFIX)) {
            return "PlowOperator";
        }
        return switch (agentLocalName) {
            case AGENT_ORCHESTRATOR -> "EventCoordinator, HazardReviewer";
            case AGENT_PLANNER -> "RoutePlanner";
            case AGENT_HAZARD_MONITOR -> "HazardAggregator";
            case AGENT_WEATHER -> "WeatherProvider";
            default -> "";
        };
    }
}
