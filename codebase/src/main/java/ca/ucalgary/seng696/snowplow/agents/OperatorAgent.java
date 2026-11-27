package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.ontology.DirectiveResult;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.operator.Directive;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.operator.OperatorConsole;
import ca.ucalgary.seng696.snowplow.simulation.Phase;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.ContentElementList;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.proto.AchieveREInitiator;

import java.util.List;
import java.util.Vector;

/**
 * Operator (human interface role). It stands for the person at the GUI or the operator script:
 * in the OPERATOR phase of a tick it takes the directives due from the {@link OperatorConsole}
 * and sends each one as a FIPA-REQUEST ({@link OperatorDirective}) to the agent that owns the
 * decision. That agent applies the directive to its own state (INFORM) or refuses it (REFUSE);
 * the answer goes back to the console and the GUI. The clock waits for every answer before the
 * WEATHER phase, so the effect of a directive is part of the tick's deterministic history.
 *
 * <p>Fleet membership (ADD_PLOW) is a platform action handled by the runtime at the tick
 * boundary, not by this agent.</p>
 */
public class OperatorAgent extends SnowAgent {

    private static final long REPLY_MILLIS = 10_000;

    public OperatorAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_OPERATOR;
    }

    @Override
    protected void onSetup() {
        ctx.operator().addListener(this::showQueue);
        showQueue();
    }

    /** Directives the Operator agent delivers (everything except platform actions). */
    public static boolean delivered(Directive d) {
        return d.kind().target() != DirectiveKind.Target.PLATFORM;
    }

    @Override
    protected void onTick(TickNotice t) {
        if (!t.is(Phase.OPERATOR)) {
            return;
        }
        List<Directive> due = ctx.operator().takeDue(t.tick(), OperatorAgent::delivered);
        for (Directive d : due) {
            send(d, t.tick());
        }
    }

    private void send(Directive d, int tick) {
        OperatorDirective od = stamp(new OperatorDirective(), ctx.world().ledger().eventId(), 0);
        od.setDirectiveId(d.directiveId());
        od.setKind(d.kind().name());
        od.setEdgeId(d.edgeId());
        od.setPlowId(d.plowId());
        od.setAmount(d.amount());
        od.setTicks(d.ticks());
        od.setValue(d.value());
        od.setCategory(d.category());
        od.setSeverity(d.severity());
        AID to = new AID(d.target(), AID.ISLOCALNAME);
        ACLMessage req = newMessage(ACLMessage.REQUEST, FIPANames.InteractionProtocol.FIPA_REQUEST,
                SnowVocabulary.directiveConversation(ctx.runId(), d.directiveId()), to);
        req.setReplyByDate(replyBy(REPLY_MILLIS));
        fill(req, new Action(to, od));
        record("DIRECTIVE", "directiveId=" + d.directiveId() + ";tick=" + tick + ";kind=" + d.kind() + ";target="
                + d.target() + ";edgeId=" + d.edgeId() + ";plowId=" + d.plowId() + ";amount=" + d.amount() + ";ticks="
                + d.ticks() + ";value=" + d.value() + ";category=" + d.category() + ";severity=" + d.severity());
        decision("→ " + d.target() + ": " + d.describe() + " (" + d.directiveId() + ")");
        String key = "directive-" + d.directiveId();
        busy(key, true);
        addBehaviour(new AchieveREInitiator(this, req) {
            private boolean answered;

            @Override
            protected void handleInform(ACLMessage inform) {
                answered = true;
                ctx.operator().complete(d, OperatorConsole.Status.APPLIED, summary(inform), tick);
            }

            @Override
            protected void handleRefuse(ACLMessage refuse) {
                answered = true;
                ctx.operator().complete(d, OperatorConsole.Status.REFUSED, summary(refuse), tick);
            }

            @Override
            protected void handleNotUnderstood(ACLMessage nu) {
                answered = true;
                ctx.operator().complete(d, OperatorConsole.Status.FAILED, "not understood: " + nu.getContent(), tick);
            }

            @Override
            protected void handleFailure(ACLMessage failure) {
                answered = true;
                String why = failure.getSender() != null && failure.getSender().getLocalName().equals("ams")
                        ? d.target() + " is not on the platform" : failure.getContent();
                ctx.operator().complete(d, OperatorConsole.Status.FAILED, why, tick);
            }

            @Override
            protected void handleAllResultNotifications(Vector notifications) {
                if (!answered) {
                    ctx.operator().complete(d, OperatorConsole.Status.FAILED, "no answer from " + d.target(), tick);
                }
                busy(key, false);
            }
        });
    }

    private String summary(ACLMessage m) {
        try {
            ContentElement ce = extract(m);
            if (ce instanceof ContentElementList list) {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i) instanceof DirectiveResult r) {
                        return r.getSummary();
                    }
                }
            } else if (ce instanceof DirectiveResult r) {
                return r.getSummary();
            }
        } catch (Exception e) {
            return m.getContent();
        }
        return m.getContent();
    }

    private void showQueue() {
        long queued = ctx.operator().count(OperatorConsole.Status.QUEUED);
        long applied = ctx.operator().count(OperatorConsole.Status.APPLIED);
        long refused = ctx.operator().count(OperatorConsole.Status.REFUSED);
        state(queued == 0 && applied == 0 && refused == 0 ? "Idle · no directives"
                : String.format("Directing · %d queued · %d applied · %d refused", queued, applied, refused));
    }
}
