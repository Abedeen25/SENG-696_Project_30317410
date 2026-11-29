package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.behaviours.TickDispatcher;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.monitoring.ObservedMessageQueue;
import ca.ucalgary.seng696.snowplow.ontology.SnowContent;
import ca.ucalgary.seng696.snowplow.ontology.SnowOntology;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.lang.Codec;
import jade.content.lang.sl.SLCodec;
import jade.content.onto.OntologyException;
import jade.core.AID;
import jade.core.Agent;
import jade.core.MessageQueue;
import jade.domain.DFService;
import jade.domain.FIPAAgentManagement.DFAgentDescription;
import jade.domain.FIPAAgentManagement.ServiceDescription;
import jade.domain.FIPAException;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;

import ca.ucalgary.seng696.snowplow.behaviours.DirectiveReceiver;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/**
 * Common agent pipeline (A2 Figure 3): SL codec + SnowOntology-v1, DF registration, clock
 * ticks via O2A, and publication of state/decisions to the activity stream that drives the
 * console, logs and monitor UI.
 */
public abstract class SnowAgent extends Agent {

    protected final RunContext ctx;
    private final Codec codec = new SLCodec();
    private long senderSequence;
    private String lastState;

    protected SnowAgent(RunContext ctx) {
        this.ctx = ctx;
    }

    /** DF service type registered by this agent (A2 &sect;3.1). */
    protected abstract String serviceType();

    /** Agent-specific setup: install protocol behaviours. Called before DF registration. */
    protected abstract void onSetup();

    /** Clock tick delivered by the runtime. Default: nothing. */
    protected void onTick(TickNotice tick) {
    }

    /**
     * Operator directive addressed to this agent (FIPA-REQUEST from the Operator agent, delivered
     * in the OPERATOR phase). The agent decides: apply it to its own state or refuse it.
     * Default: refuse.
     */
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        return DirectiveOutcome.refused(getLocalName() + " takes no " + d.getKind() + " directive");
    }

    private DirectiveOutcome directive(OperatorDirective d) {
        DirectiveOutcome out = onDirective(d);
        record("DIRECTIVE_RESULT", "directiveId=" + d.getDirectiveId() + ";kind=" + d.getKind() + ";applied="
                + out.applied() + ";tick=" + tick());
        decision((out.applied() ? "operator " : "refused operator ") + d.getDirectiveId() + ": " + out.summary());
        return out;
    }

    /** Extra DF service properties (e.g. plowId). */
    protected void describeService(ServiceDescription sd) {
    }

    @Override
    protected MessageQueue createMessageQueue() {
        return new ObservedMessageQueue(getLocalName(), ctx.bus(), ctx.quiet());
    }

    @Override
    protected final void setup() {
        getContentManager().registerLanguage(codec, FIPANames.ContentLanguage.FIPA_SL);
        getContentManager().registerOntology(SnowOntology.getInstance());
        setEnabledO2ACommunication(true, 0);
        ctx.quiet().registerThread(getLocalName(), Thread.currentThread()); // setup runs on the agent's thread
        addBehaviour(new TickDispatcher(this, this::onTick, () -> ctx.quiet().ack()));
        addBehaviour(new DirectiveReceiver(this, this::directive));
        onSetup();
        registerWithDf();
    }

    private void registerWithDf() {
        DFAgentDescription dfd = new DFAgentDescription();
        dfd.setName(getAID());
        ServiceDescription sd = new ServiceDescription();
        sd.setType(serviceType());
        sd.setName(getLocalName());
        sd.addOntologies(SnowVocabulary.ONTOLOGY_NAME);
        sd.addLanguages(FIPANames.ContentLanguage.FIPA_SL);
        describeService(sd);
        dfd.addServices(sd);
        try {
            DFService.register(this, dfd);
            ctx.bus().lifecycle(getLocalName(), "registered '" + serviceType() + "' with the DF as "
                    + SnowVocabulary.gaiaRoles(getLocalName()));
            ctx.markRegistered(getLocalName());
        } catch (FIPAException e) {
            ctx.bus().error(getLocalName(), "DF registration failed: " + e.getMessage());
        }
    }

    @Override
    protected void takeDown() {
        try {
            DFService.deregister(this);
        } catch (FIPAException ignored) {
            // platform is shutting down
        }
        // No state change here: the last published state stays visible after the run.
    }

    // ---- activity stream helpers ---------------------------------------------------------

    /** Publishes a state change (only when the text changes). */
    protected void state(String text) {
        if (!Objects.equals(text, lastState)) {
            lastState = text;
            ctx.bus().state(getLocalName(), text);
        }
    }

    /** Publishes one of this agent's properties (parameters or state figures) for the GUI. */
    protected void property(String label, Object value) {
        ctx.properties().set(getLocalName(), label, value);
    }

    /** Marks work that continues after the current behaviour returns, so the clock waits for it. */
    public void busy(String purpose, boolean on) {
        ctx.quiet().busy(getLocalName() + ":" + purpose, on);
    }

    /** Structured log record (A2 &sect;10.4) read back by the log replay; kind plus key=value payload. */
    public void record(String kind, String payload) {
        ctx.bus().record(getLocalName(), kind, payload);
    }

    protected void decision(String text) {
        ctx.bus().decision(getLocalName(), text);
    }

    protected void error(String text) {
        ctx.bus().error(getLocalName(), text);
    }

    protected int tick() {
        return Math.max(0, ctx.bus().currentTick());
    }

    // ---- messaging helpers ---------------------------------------------------------------

    /** New ACL message with the common envelope of A2 &sect;11.1. */
    public ACLMessage newMessage(int performative, String protocol, String conversationId, AID... receivers) {
        ACLMessage m = new ACLMessage(performative);
        for (AID r : receivers) {
            m.addReceiver(r);
        }
        m.setLanguage(FIPANames.ContentLanguage.FIPA_SL);
        m.setOntology(SnowVocabulary.ONTOLOGY_NAME);
        m.setProtocol(protocol);
        m.setConversationId(conversationId);
        m.setReplyWith(getLocalName() + "-seq-" + (senderSequence + 1));
        return m;
    }

    /** Sets the application header (run, event, tick, sender sequence, revision). */
    public <T extends SnowContent> T stamp(T content, String eventId, int modelRevision) {
        content.header(ctx.runId(), eventId, tick(), ++senderSequence, modelRevision);
        return content;
    }

    public void fill(ACLMessage msg, ContentElement element) {
        try {
            getContentManager().fillContent(msg, element);
        } catch (Codec.CodecException | OntologyException e) {
            throw new IllegalStateException("cannot encode " + element.getClass().getSimpleName(), e);
        }
    }

    public ContentElement extract(ACLMessage msg) throws Codec.CodecException, OntologyException {
        return getContentManager().extractContent(msg);
    }

    public Date replyBy(long millisFromNow) {
        return new Date(System.currentTimeMillis() + millisFromNow);
    }

    /** DF lookup for a service type (A2 &sect;3.1). Empty if none registered. */
    public List<AID> search(String serviceType) {
        DFAgentDescription template = new DFAgentDescription();
        ServiceDescription sd = new ServiceDescription();
        sd.setType(serviceType);
        template.addServices(sd);
        List<AID> result = new ArrayList<>();
        try {
            for (DFAgentDescription d : DFService.search(this, template)) {
                result.add(d.getName());
            }
        } catch (FIPAException e) {
            error("DF search for '" + serviceType + "' failed: " + e.getMessage());
        }
        result.sort((a, b) -> a.getLocalName().compareTo(b.getLocalName()));
        return result;
    }

    public RunContext context() {
        return ctx;
    }

    public String conversationId(String eventId, String suffix) {
        return ctx.runId() + "/" + (eventId == null ? "no-event" : eventId) + "/" + suffix;
    }
}
