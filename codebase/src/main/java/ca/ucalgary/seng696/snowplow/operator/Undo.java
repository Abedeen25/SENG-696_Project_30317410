package ca.ucalgary.seng696.snowplow.operator;

import java.util.List;
import java.util.Map;

/**
 * Undo for operator input. A directive that is still queued is simply cancelled
 * ({@link OperatorConsole#cancel}); one that was applied is undone by a new directive with the
 * opposite effect, sent like any other (the agent may still refuse it). Settings go back to the
 * value they had before: the previous applied directive of the same kind for the same agent, or
 * the run's configured default.
 */
public final class Undo {

    /** The inverse directive, or why there is none. */
    public record Plan(Directive inverse, String reason) {
        public boolean possible() {
            return inverse != null;
        }
    }

    private Undo() {
    }

    /**
     * @param e        the entry to undo
     * @param history  all entries of the console, in submission order
     * @param defaults configured values: speed, snowRate, trustOfficial, trustPlow, verify,
     *                 interval (numbers) and policy (0 adaptive, 1 fixed), localSearch (1 on)
     */
    public static Plan of(OperatorConsole.Entry e, List<OperatorConsole.Entry> history, Map<String, Double> defaults) {
        Directive d = e.directive();
        if (e.status() == OperatorConsole.Status.QUEUED) {
            return new Plan(null, "not delivered yet: cancel it instead");
        }
        if (e.status() != OperatorConsole.Status.APPLIED) {
            return new Plan(null, "it was not applied (" + e.status().name().toLowerCase() + "), so there is nothing to undo");
        }
        Directive prev = previous(d, history);
        Directive inv = switch (d.kind()) {
            case CLOSE_STREET -> Directive.of(DirectiveKind.REOPEN_STREET).edge(d.edgeId());
            case REOPEN_STREET -> Directive.of(DirectiveKind.CLOSE_STREET).edge(d.edgeId());
            case REPORT_INCIDENT, HIDDEN_HAZARD -> Directive.of(DirectiveKind.CLEAR_STREET).edge(d.edgeId());
            case STANDBY -> Directive.of(DirectiveKind.STANDBY).plow(d.plowId()).value("on".equals(d.value()) ? "off" : "on");
            case SET_LOCAL_SEARCH -> Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value("on".equals(d.value()) ? "off" : "on");
            case SET_POLICY -> Directive.of(DirectiveKind.SET_POLICY).value("fixed".equals(d.value()) ? "adaptive" : "fixed");
            case BREAKDOWN -> Directive.of(DirectiveKind.REPAIR).plow(d.plowId());
            case SET_SPEED -> Directive.of(DirectiveKind.SET_SPEED).plow(d.plowId())
                    .amount(prev != null ? prev.amount() : defaults.getOrDefault("speed", 1.0));
            case SNOW_RATE -> Directive.of(DirectiveKind.SNOW_RATE)
                    .amount(prev != null ? prev.amount() : defaults.getOrDefault("snowRate", 1.0));
            case SET_TRUST -> Directive.of(DirectiveKind.SET_TRUST).value(d.value()).amount(prev != null ? prev.amount()
                    : defaults.getOrDefault("official".equals(d.value()) ? "trustOfficial" : "trustPlow", 0.8));
            case SET_VERIFY_THRESHOLD -> Directive.of(DirectiveKind.SET_VERIFY_THRESHOLD)
                    .amount(prev != null ? prev.amount() : defaults.getOrDefault("verify", 0.5));
            case SET_REPLAN_INTERVAL -> Directive.of(DirectiveKind.SET_REPLAN_INTERVAL)
                    .ticks(prev != null ? prev.ticks() : (int) Math.round(defaults.getOrDefault("interval", 5.0)));
            default -> null;
        };
        if (inv == null) {
            return new Plan(null, switch (d.kind()) {
                case SNOW_BURST -> "snow that has fallen cannot be taken back (set the snowfall rate instead)";
                case PRIORITIZE_STREET -> "promoted passes stay class 1 for the event";
                case REPLAN_NOW -> "a plan revision cannot be withdrawn; it is superseded by the next one";
                case ADD_PLOW, LEAVE_FLEET -> "fleet membership cannot be reversed (add a plow instead)";
                case CLEAR_STREET -> "a cleared incident is gone; report it again if needed";
                case REPAIR -> "a repaired plow is not broken again by undo";
                default -> "this directive has no inverse";
            });
        }
        return new Plan(inv, null);
    }

    /** The last applied directive before {@code d} that set the same thing on the same agent. */
    private static Directive previous(Directive d, List<OperatorConsole.Entry> history) {
        Directive found = null;
        for (OperatorConsole.Entry h : history) {
            Directive x = h.directive();
            if (x.id() >= d.id()) {
                break;
            }
            if (h.status() == OperatorConsole.Status.APPLIED && x.kind() == d.kind() && x.target().equals(d.target())
                    && (d.kind() != DirectiveKind.SET_TRUST || x.value().equals(d.value()))) {
                found = x;
            }
        }
        return found;
    }
}
