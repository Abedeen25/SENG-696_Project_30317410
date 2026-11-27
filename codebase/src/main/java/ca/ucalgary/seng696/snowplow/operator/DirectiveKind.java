package ca.ucalgary.seng696.snowplow.operator;

/**
 * What a human operator can ask an agent to do. Each kind has one addressee: the agent that owns
 * the knowledge or the decision, so an operator input never bypasses an agent's autonomy — the
 * agent receives a FIPA-REQUEST and may refuse it (for example, repairing a Plow that has not
 * failed).
 */
public enum DirectiveKind {

    // ---- Weather (WeatherProvider): the storm and the official incident feed
    SNOW_BURST(Target.WEATHER, "Snow burst", "adds extra snowfall spread over the next ticks"),
    SNOW_RATE(Target.WEATHER, "Snowfall rate", "scales the scripted snowfall (0 = stop the snow)"),
    REPORT_INCIDENT(Target.WEATHER, "Report incident", "publishes an official incident on a street"),
    HIDDEN_HAZARD(Target.WEATHER, "Hidden hazard", "places a condition that only a passing Plow can detect"),
    CLEAR_STREET(Target.WEATHER, "Clear incidents", "publishes the clearance of every incident on a street"),

    // ---- Orchestrator (EventCoordinator, HazardReviewer)
    CLOSE_STREET(Target.ORCHESTRATOR, "Close street", "blocks a street (both directions) and repairs affected routes"),
    REOPEN_STREET(Target.ORCHESTRATOR, "Reopen street", "lifts an operator closure"),
    PRIORITIZE_STREET(Target.ORCHESTRATOR, "Make priority 1", "promotes the street's unfinished passes to class 1"),
    SET_POLICY(Target.ORCHESTRATOR, "Allocation policy", "adaptive repair or the fixed-assignment baseline"),
    REPLAN_NOW(Target.ORCHESTRATOR, "Re-plan now", "requests a new plan revision for the residual work"),
    SET_REPLAN_INTERVAL(Target.ORCHESTRATOR, "Re-plan interval", "minimum ticks between routine re-plans"),
    SET_VERIFY_THRESHOLD(Target.ORCHESTRATOR, "Verification threshold", "confidence needed to verify a hazard"),

    // ---- Route planner
    SET_LOCAL_SEARCH(Target.PLANNER, "Local search", "2-opt / relocate route improvement on or off"),

    // ---- Hazard monitor
    SET_TRUST(Target.MONITOR, "Reporter trust", "weight of the official feed or of Plow sensors in eq. 5"),

    // ---- Plows (PlowOperator)
    BREAKDOWN(Target.PLOW, "Break down", "the truck breaks down where it is"),
    REPAIR(Target.PLOW, "Repair", "a failed truck is towed to the depot, refilled and returns to service"),
    LEAVE_FLEET(Target.PLOW, "End shift", "the truck leaves the fleet (FR14)"),
    STANDBY(Target.PLOW, "Standby", "on: refuse new packages (the current one is finished); off: bid again"),
    SET_SPEED(Target.PLOW, "Speed", "driving and plowing speed as a fraction of the fleet speed"),

    // ---- Platform (AMS): fleet membership
    ADD_PLOW(Target.PLATFORM, "Add plow", "starts a new Plow agent at the depot (FR14)");

    /** Who receives the directive. */
    public enum Target { WEATHER, ORCHESTRATOR, PLANNER, MONITOR, PLOW, PLATFORM }

    private final Target target;
    private final String label;
    private final String help;

    DirectiveKind(Target target, String label, String help) {
        this.target = target;
        this.label = label;
        this.help = help;
    }

    public Target target() { return target; }
    public String label() { return label; }
    public String help() { return help; }

    /** Whether the directive names a street. */
    public boolean needsEdge() {
        return switch (this) {
            case REPORT_INCIDENT, HIDDEN_HAZARD, CLEAR_STREET, CLOSE_STREET, REOPEN_STREET, PRIORITIZE_STREET -> true;
            default -> false;
        };
    }
}
