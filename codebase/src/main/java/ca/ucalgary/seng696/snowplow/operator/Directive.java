package ca.ucalgary.seng696.snowplow.operator;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import java.util.Locale;

/**
 * One operator input, delivered at the start of tick {@code tick} (the OPERATOR phase), so a run
 * with directives stays repeatable: replaying the same directives at the same ticks gives the
 * same run.
 *
 * @param id       sequence number assigned by the console (0 for a draft)
 * @param tick     tick at whose start it is delivered (-1 for a draft: the next tick)
 * @param edgeId   street, for street directives (0 = none)
 * @param plowId   Plow, for Plow directives (0 = none; for ADD_PLOW the id it was given)
 * @param amount   cm, rate, weight, threshold or speed factor, depending on the kind
 * @param ticks    duration in ticks (SNOW_BURST) or interval (SET_REPLAN_INTERVAL)
 * @param value    on/off, adaptive/fixed, official/plow, depending on the kind
 * @param category hazard category (REPORT_INCIDENT, HIDDEN_HAZARD)
 * @param severity hazard severity (REPORT_INCIDENT, HIDDEN_HAZARD)
 */
public record Directive(int id, int tick, DirectiveKind kind, long edgeId, long plowId, double amount, int ticks,
                        String value, String category, String severity) {

    public Directive {
        value = value == null ? "" : value;
        category = category == null ? "" : category;
        severity = severity == null ? "" : severity;
    }

    /** A draft of {@code kind}, to be completed with the {@code with…} methods and submitted. */
    public static Directive of(DirectiveKind kind) {
        return new Directive(0, -1, kind, 0, 0, 0, 0, "", "", "");
    }

    public Directive edge(long e) { return new Directive(id, tick, kind, e, plowId, amount, ticks, value, category, severity); }
    public Directive plow(long p) { return new Directive(id, tick, kind, edgeId, p, amount, ticks, value, category, severity); }
    public Directive amount(double a) { return new Directive(id, tick, kind, edgeId, plowId, a, ticks, value, category, severity); }
    public Directive ticks(int n) { return new Directive(id, tick, kind, edgeId, plowId, amount, n, value, category, severity); }
    public Directive value(String v) { return new Directive(id, tick, kind, edgeId, plowId, amount, ticks, v, category, severity); }
    public Directive hazard(String c, String s) { return new Directive(id, tick, kind, edgeId, plowId, amount, ticks, value, c, s); }
    public Directive at(int t) { return new Directive(id, t, kind, edgeId, plowId, amount, ticks, value, category, severity); }
    Directive numbered(int n) { return new Directive(n, tick, kind, edgeId, plowId, amount, ticks, value, category, severity); }

    public String directiveId() {
        return String.format(Locale.ROOT, "dir-%03d", id);
    }

    /** Local name of the agent that receives it ("platform" for fleet membership). */
    public String target() {
        return switch (kind.target()) {
            case WEATHER -> SnowVocabulary.AGENT_WEATHER;
            case ORCHESTRATOR -> SnowVocabulary.AGENT_ORCHESTRATOR;
            case PLANNER -> SnowVocabulary.AGENT_PLANNER;
            case MONITOR -> SnowVocabulary.AGENT_HAZARD_MONITOR;
            case PLOW -> SnowVocabulary.plowName(plowId);
            case PLATFORM -> "platform";
        };
    }

    /** Human-readable request, e.g. "close street 19" or "snow burst 3.0 cm over 10 ticks". */
    public String describe() {
        return switch (kind) {
            case SNOW_BURST -> String.format(Locale.ROOT, "snow burst %.1f cm over %d tick(s)", amount, Math.max(1, ticks));
            case SNOW_RATE -> String.format(Locale.ROOT, "snowfall rate ×%.2f", amount);
            case REPORT_INCIDENT -> "report " + lower(category) + " (" + lower(severity) + ") on edge " + edgeId;
            case HIDDEN_HAZARD -> "hidden " + lower(category) + " (" + lower(severity) + ") on edge " + edgeId;
            case CLEAR_STREET -> "clear incidents on edge " + edgeId;
            case CLOSE_STREET -> "close edge " + edgeId;
            case REOPEN_STREET -> "reopen edge " + edgeId;
            case PRIORITIZE_STREET -> "make edge " + edgeId + " priority 1";
            case SET_POLICY -> "allocation policy " + value;
            case REPLAN_NOW -> "re-plan now";
            case SET_REPLAN_INTERVAL -> "re-plan interval " + ticks + " tick(s)";
            case SET_VERIFY_THRESHOLD -> String.format(Locale.ROOT, "verification threshold %.2f", amount);
            case SET_LOCAL_SEARCH -> "local search " + value;
            case SET_TRUST -> String.format(Locale.ROOT, "trust in %s reports %.2f", value, amount);
            case BREAKDOWN -> "break down";
            case REPAIR -> "repair";
            case LEAVE_FLEET -> "end shift (leave the fleet)";
            case STANDBY -> "standby " + value;
            case SET_SPEED -> String.format(Locale.ROOT, "speed ×%.2f", amount);
            case ADD_PLOW -> plowId > 0 ? "add plow-" + plowId : "add a plow";
        };
    }

    private static String lower(String s) {
        return s.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
