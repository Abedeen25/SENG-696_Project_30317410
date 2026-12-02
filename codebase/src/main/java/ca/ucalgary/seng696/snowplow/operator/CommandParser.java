package ca.ucalgary.seng696.snowplow.operator;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Typed input to one agent, e.g. "speed 150%" to a Plow or "close 19" to the Orchestrator,
 * turned into the same {@link Directive} the console buttons create. Street commands take an
 * edge id, or use the street selected on the map when the id is left out.
 */
public final class CommandParser {

    /** A parsed directive, or the reason the text is not a command for that agent. */
    public record Result(Directive directive, String error) {
        static Result ok(Directive d) {
            return new Result(d, null);
        }

        static Result fail(String why) {
            return new Result(null, why);
        }
    }

    private CommandParser() {
    }

    /** Commands an agent understands, for the help line under the command box. */
    public static List<String> help(String agent) {
        if (agent.startsWith(SnowVocabulary.PLOW_PREFIX)) {
            return List.of("breakdown", "repair", "standby on|off", "speed 150%", "leave");
        }
        return switch (agent) {
            case SnowVocabulary.AGENT_WEATHER -> List.of("burst 3 10", "rate 1.5", "stop", "normal",
                    "incident [street] collision high", "hide [street] ice", "clear [street]");
            case SnowVocabulary.AGENT_ORCHESTRATOR -> List.of("close [street]", "reopen [street]", "priority [street]",
                    "policy adaptive|fixed", "replan", "interval 5", "threshold 0.6");
            case SnowVocabulary.AGENT_PLANNER -> List.of("localsearch on|off");
            case SnowVocabulary.AGENT_HAZARD_MONITOR -> List.of("trust official 0.9", "trust plow 0.8");
            case SnowVocabulary.AGENT_OPERATOR -> List.of("add plow");
            default -> List.of();
        };
    }

    /**
     * @param agent        the addressee (local name)
     * @param text         what the user typed
     * @param selectedEdge street selected on the map, used when a street command gives no edge
     */
    public static Result parse(String agent, String text, Long selectedEdge) {
        return parse(agent, text, selectedEdge, null);
    }

    /**
     * As {@link #parse(String, String, Long)}, with street names: "close 17 Ave at 8 St",
     * "incident 8 St between 13 Ave and 12 Ave collision high". An optional prefix
     * "@150" (or "at tick 150") schedules the directive for that tick instead of the next one.
     */
    public static Result parse(String agent, String text, Long selectedEdge, StreetNames names) {
        STREETS.set(names);
        try {
            return parseScheduled(agent, text, selectedEdge);
        } finally {
            STREETS.remove();
        }
    }

    private static final ThreadLocal<StreetNames> STREETS = new ThreadLocal<>();

    private static Result parseScheduled(String agent, String text, Long selectedEdge) {
        String t = text.trim();
        Integer tick = null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(?:@\\s*|at\\s+tick\\s+)(\\d+)\\s*:?\\s+(.*)$",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(t);
        if (m.matches()) {
            tick = Integer.parseInt(m.group(1));
            t = m.group(2);
        }
        Result r = parseNow(agent, t, selectedEdge);
        return tick == null || r.directive() == null ? r : Result.ok(r.directive().at(tick));
    }

    private static Result parseNow(String agent, String text, Long selectedEdge) {
        List<String> t = new ArrayList<>(Arrays.asList(text.trim().toLowerCase(Locale.ROOT).split("\\s+")));
        t.removeIf(String::isEmpty);
        if (t.isEmpty()) {
            return Result.fail("type a command");
        }
        String verb = t.remove(0);
        try {
            if (agent.startsWith(SnowVocabulary.PLOW_PREFIX)) {
                return plow(Long.parseLong(agent.substring(SnowVocabulary.PLOW_PREFIX.length())), verb, t);
            }
            return switch (agent) {
                case SnowVocabulary.AGENT_WEATHER -> weather(verb, t, selectedEdge);
                case SnowVocabulary.AGENT_ORCHESTRATOR -> orchestrator(verb, t, selectedEdge);
                case SnowVocabulary.AGENT_PLANNER -> verb.startsWith("local")
                        ? Result.ok(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value(onOff(t)))
                        : unknown(agent, verb);
                case SnowVocabulary.AGENT_HAZARD_MONITOR -> verb.equals("trust") && t.size() >= 2
                        && (t.get(0).equals("official") || t.get(0).equals("plow"))
                        ? Result.ok(Directive.of(DirectiveKind.SET_TRUST).value(t.get(0)).amount(number(t.get(1))))
                        : unknown(agent, verb);
                case SnowVocabulary.AGENT_OPERATOR -> verb.equals("add")
                        ? Result.ok(Directive.of(DirectiveKind.ADD_PLOW)) : unknown(agent, verb);
                default -> Result.fail(agent + " takes no commands");
            };
        } catch (IllegalArgumentException e) {
            return Result.fail(e.getMessage());
        }
    }

    private static Result plow(long id, String verb, List<String> t) {
        return switch (verb) {
            case "breakdown", "break" -> Result.ok(Directive.of(DirectiveKind.BREAKDOWN).plow(id));
            case "repair", "fix" -> Result.ok(Directive.of(DirectiveKind.REPAIR).plow(id));
            case "leave", "end", "endshift" -> Result.ok(Directive.of(DirectiveKind.LEAVE_FLEET).plow(id));
            case "standby" -> Result.ok(Directive.of(DirectiveKind.STANDBY).plow(id).value(onOff(t)));
            case "resume" -> Result.ok(Directive.of(DirectiveKind.STANDBY).plow(id).value("off"));
            case "speed" -> Result.ok(Directive.of(DirectiveKind.SET_SPEED).plow(id).amount(number(first(t, "a speed"))));
            default -> unknown(SnowVocabulary.plowName(id), verb);
        };
    }

    private static Result weather(String verb, List<String> t, Long selected) {
        return switch (verb) {
            case "burst", "snow" -> {
                List<String> n = t.stream().filter(x -> !x.equals("over") && !x.equals("cm") && !x.startsWith("tick")).toList();
                double cm = number(first(n, "an amount in cm"));
                int ticks = n.size() > 1 ? (int) number(n.get(1)) : 10;
                yield Result.ok(Directive.of(DirectiveKind.SNOW_BURST).amount(cm).ticks(ticks));
            }
            case "rate" -> Result.ok(Directive.of(DirectiveKind.SNOW_RATE).amount(number(first(t, "a rate"))));
            case "stop" -> Result.ok(Directive.of(DirectiveKind.SNOW_RATE).amount(0));
            case "normal" -> Result.ok(Directive.of(DirectiveKind.SNOW_RATE).amount(1));
            case "incident", "report", "hide" -> {
                long edge = edge(t, selected);
                String category = category(first(t, "a category (ice, collision, stall, obstruction)"));
                String severity = t.size() > 1 ? severity(t.get(1)) : "HIGH";
                DirectiveKind k = verb.equals("hide") ? DirectiveKind.HIDDEN_HAZARD : DirectiveKind.REPORT_INCIDENT;
                yield Result.ok(Directive.of(k).edge(edge).hazard(category, severity));
            }
            case "clear" -> Result.ok(Directive.of(DirectiveKind.CLEAR_STREET).edge(edge(t, selected)));
            default -> unknown(SnowVocabulary.AGENT_WEATHER, verb);
        };
    }

    private static Result orchestrator(String verb, List<String> t, Long selected) {
        return switch (verb) {
            case "close" -> Result.ok(Directive.of(DirectiveKind.CLOSE_STREET).edge(edge(t, selected)));
            case "reopen", "open" -> Result.ok(Directive.of(DirectiveKind.REOPEN_STREET).edge(edge(t, selected)));
            case "priority", "prioritize" -> Result.ok(Directive.of(DirectiveKind.PRIORITIZE_STREET).edge(edge(t, selected)));
            case "policy" -> {
                String v = first(t, "adaptive or fixed");
                if (!v.equals("adaptive") && !v.equals("fixed")) {
                    throw new IllegalArgumentException("policy is adaptive or fixed");
                }
                yield Result.ok(Directive.of(DirectiveKind.SET_POLICY).value(v));
            }
            case "replan", "re-plan" -> Result.ok(Directive.of(DirectiveKind.REPLAN_NOW));
            case "interval" -> Result.ok(Directive.of(DirectiveKind.SET_REPLAN_INTERVAL)
                    .ticks((int) number(first(t, "a number of ticks"))));
            case "threshold" -> Result.ok(Directive.of(DirectiveKind.SET_VERIFY_THRESHOLD)
                    .amount(number(first(t, "a confidence"))));
            default -> unknown(SnowVocabulary.AGENT_ORCHESTRATOR, verb);
        };
    }

    // ---- arguments ------------------------------------------------------------------------------

    /** Leading edge id, a street phrase, or the selected street. Consumes what it used from {@code t}. */
    private static long edge(List<String> t, Long selected) {
        StreetNames names = STREETS.get();
        if (names != null && (t.contains("at") || t.contains("between"))) { // "17 ave at 8 st": a street, not edge 17
            StreetNames.Match match = names.resolve(t);
            if (match != null) {
                t.subList(0, match.consumed()).clear();
                return match.edgeId();
            }
        }
        if (!t.isEmpty() && t.get(0).matches("(edge|e)?\\d+")) {
            return Long.parseLong(t.remove(0).replaceAll("\\D", ""));
        }
        if (!t.isEmpty() && t.get(0).equals("edge") && t.size() > 1) {
            t.remove(0);
            return Long.parseLong(t.remove(0));
        }
        if (selected == null) {
            throw new IllegalArgumentException("give an edge id, a street such as '17 ave at 8 st', or select a street on the map");
        }
        return selected;
    }

    private static String first(List<String> t, String what) {
        if (t.isEmpty()) {
            throw new IllegalArgumentException("missing " + what);
        }
        return t.get(0);
    }

    /** "1.5", "150%", "x1.5". */
    private static double number(String s) {
        String v = s.replace("×", "").replace("x", "");
        boolean pct = v.endsWith("%");
        try {
            double d = Double.parseDouble(pct ? v.substring(0, v.length() - 1) : v);
            return pct ? d / 100.0 : d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + s + "' is not a number");
        }
    }

    private static String onOff(List<String> t) {
        String v = first(t, "on or off");
        return switch (v) {
            case "on", "true", "yes" -> "on";
            case "off", "false", "no" -> "off";
            default -> throw new IllegalArgumentException("expected on or off, not " + v);
        };
    }

    private static String category(String s) {
        return switch (s) {
            case "ice", "icy" -> "ICE";
            case "collision", "crash", "accident" -> "COLLISION";
            case "stall", "stalled", "stalled_vehicle", "bus" -> "STALLED_VEHICLE";
            case "obstruction", "debris", "tree" -> "OBSTRUCTION";
            default -> throw new IllegalArgumentException("unknown category " + s
                    + " (ice, collision, stall, obstruction)");
        };
    }

    private static String severity(String s) {
        return switch (s) {
            case "low" -> "LOW";
            case "moderate", "medium" -> "MODERATE";
            case "high" -> "HIGH";
            case "critical" -> "CRITICAL";
            default -> throw new IllegalArgumentException("unknown severity " + s + " (low, moderate, high, critical)");
        };
    }

    private static Result unknown(String agent, String verb) {
        return Result.fail("'" + verb + "' is not a command for " + agent + "; try: " + String.join(", ", help(agent)));
    }
}
