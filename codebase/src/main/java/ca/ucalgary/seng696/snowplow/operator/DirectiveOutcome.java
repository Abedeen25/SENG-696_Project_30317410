package ca.ucalgary.seng696.snowplow.operator;

/** An agent's answer to a directive: applied (INFORM) or refused (REFUSE), with a short explanation. */
public record DirectiveOutcome(boolean applied, String summary) {

    public static DirectiveOutcome applied(String summary) {
        return new DirectiveOutcome(true, summary);
    }

    public static DirectiveOutcome refused(String reason) {
        return new DirectiveOutcome(false, reason);
    }
}
