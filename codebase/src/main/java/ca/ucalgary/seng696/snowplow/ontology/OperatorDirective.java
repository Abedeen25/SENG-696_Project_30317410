package ca.ucalgary.seng696.snowplow.ontology;

import jade.content.AgentAction;

/**
 * Operator request to an agent (FIPA-REQUEST from the Operator agent). {@code kind} names a
 * {@link ca.ucalgary.seng696.snowplow.operator.DirectiveKind}; the other slots are its
 * parameters. Slots are never null, because FIPA-SL encodes arguments by position.
 */
public class OperatorDirective extends SnowContent implements AgentAction {

    private String directiveId = "";
    private String kind = "";
    private long edgeId;
    private long plowId;
    private double amount;
    private int ticks;
    private String value = "";
    private String category = "";
    private String severity = "";

    public String getDirectiveId() { return directiveId; }
    public void setDirectiveId(String directiveId) { this.directiveId = directiveId; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public long getEdgeId() { return edgeId; }
    public void setEdgeId(long edgeId) { this.edgeId = edgeId; }
    public long getPlowId() { return plowId; }
    public void setPlowId(long plowId) { this.plowId = plowId; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public int getTicks() { return ticks; }
    public void setTicks(int ticks) { this.ticks = ticks; }
    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
}
