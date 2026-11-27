package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.Predicate;

/** Content of the INFORM (applied) or REFUSE (refused) answer to an {@link OperatorDirective}. */
public class DirectiveResult implements Predicate {

    private String directiveId = "";
    private boolean applied;
    private String summary = "";

    public DirectiveResult() {
    }

    public DirectiveResult(String directiveId, boolean applied, String summary) {
        this.directiveId = directiveId;
        this.applied = applied;
        this.summary = summary;
    }

    public String getDirectiveId() { return directiveId; }
    public void setDirectiveId(String directiveId) { this.directiveId = directiveId; }
    public boolean isApplied() { return applied; }
    public void setApplied(boolean applied) { this.applied = applied; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
}
