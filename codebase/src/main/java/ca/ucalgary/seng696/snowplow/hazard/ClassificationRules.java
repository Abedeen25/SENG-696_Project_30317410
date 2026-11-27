package ca.ucalgary.seng696.snowplow.hazard;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.SourceKind;

import java.util.Map;

/**
 * Typed classification rule table of the Hazard Monitor (A2 &sect;7.2). A typed observation maps
 * to a severity (the reported hint, never below the category's floor) and a rule confidence that
 * depends on the category and on how the condition was detected. Text notes are kept for audit
 * and are never parsed.
 */
public final class ClassificationRules {

    private ClassificationRules() {
    }

    /** Result of classifying one observation. */
    public record Classified(HazardCategory category, Severity severity, double ruleConfidence) {
    }

    private record Rule(Severity floor, double plowConfidence, double officialConfidence) {
    }

    private static final Map<HazardCategory, Rule> RULES = Map.of(
            // A Plow's road-surface sensor is the best ice detector; officials see vehicles.
            HazardCategory.ICE, new Rule(Severity.MODERATE, 0.9, 0.8),
            HazardCategory.COLLISION, new Rule(Severity.HIGH, 0.7, 0.9),
            HazardCategory.STALLED_VEHICLE, new Rule(Severity.MODERATE, 0.7, 0.9),
            HazardCategory.OBSTRUCTION, new Rule(Severity.MODERATE, 0.8, 0.8));

    /**
     * @throws IllegalArgumentException for an unknown category or severity (the observation is
     *                                  rejected with that reason)
     */
    public static Classified classify(String category, String severityHint, SourceKind source) {
        HazardCategory c = HazardCategory.valueOf(category);
        Severity hint = severityHint == null || severityHint.isBlank() ? Severity.LOW : Severity.valueOf(severityHint);
        Rule r = RULES.get(c);
        Severity s = hint.compareTo(r.floor()) < 0 ? r.floor() : hint;
        return new Classified(c, s, source == SourceKind.PLOW ? r.plowConfidence() : r.officialConfidence());
    }
}
