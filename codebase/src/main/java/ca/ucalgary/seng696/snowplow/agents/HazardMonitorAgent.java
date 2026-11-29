package ca.ucalgary.seng696.snowplow.agents;

import ca.ucalgary.seng696.snowplow.operator.DirectiveOutcome;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.ontology.OperatorDirective;
import ca.ucalgary.seng696.snowplow.behaviours.ServiceDiscovery;
import ca.ucalgary.seng696.snowplow.behaviours.StreamReceiver;
import ca.ucalgary.seng696.snowplow.behaviours.WeatherSubscriber;
import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.SourceKind;
import ca.ucalgary.seng696.snowplow.hazard.HazardRegister;
import ca.ucalgary.seng696.snowplow.ontology.ClearanceReport;
import ca.ucalgary.seng696.snowplow.ontology.HazardDecision;
import ca.ucalgary.seng696.snowplow.ontology.HazardDecisionRecorded;
import ca.ucalgary.seng696.snowplow.ontology.HazardObservation;
import ca.ucalgary.seng696.snowplow.ontology.IncidentReport;
import ca.ucalgary.seng696.snowplow.ontology.ObservationRecorded;
import ca.ucalgary.seng696.snowplow.ontology.PublishAssessment;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.ontology.WeatherReport;
import ca.ucalgary.seng696.snowplow.simulation.Phase;
import ca.ucalgary.seng696.snowplow.simulation.TickNotice;
import jade.content.ContentElement;
import jade.content.onto.basic.Action;
import jade.core.AID;
import jade.domain.FIPANames;
import jade.lang.acl.ACLMessage;
import jade.proto.ProposeInitiator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Vector;

/**
 * HazardAggregator (A2 &sect;7, UC-H1/H2). Groups and scores evidence; cannot set review status.
 *
 * <p>Evidence arrives during the tick (Plow observations on {@code snow-observation-v1} while
 * they move; official incidents and clearances inside the weather feed) and is held in an inbox.
 * In the REVIEW phase the inbox is processed in a stable order (reporter, observation id), so
 * "observations first sensed during movement are reviewed before movement in the next tick"
 * (A2 &sect;3.4). Each new or materially changed candidate is offered to the Orchestrator as a
 * {@code PublishAssessment} (FIPA Propose); the decision in the reply is mirrored. A scripted
 * clearance of a verified blocking hazard is offered for resolution the same way.</p>
 */
public class HazardMonitorAgent extends SnowAgent {

    /** Official feed: one stable reporter identity (A2 &sect;8.1.1). */
    public static final String OFFICIAL_REPORTER = "official-feed";

    private record Pending(String observationId, String reporterId, SourceKind source, long edgeId, int tick,
                           String category, String severityHint, String note) {
    }

    private HazardRegister register;
    private final List<Pending> inbox = new ArrayList<>();
    private final List<ClearanceReport> clearances = new ArrayList<>();
    private AID reviewer;
    private int proposals;
    private int awaiting;

    public HazardMonitorAgent(RunContext ctx) {
        super(ctx);
    }

    @Override
    protected String serviceType() {
        return SnowVocabulary.SERVICE_HAZARD_MONITORING;
    }

    @Override
    protected void onSetup() {
        register = new HazardRegister(ctx.world().network(), ctx.config().getInt("hazard.aggregationWindowTicks"),
                ctx.config().getDouble("hazard.weightOfficial"), ctx.config().getDouble("hazard.weightPlow"));
        addBehaviour(new ServiceDiscovery(this, SnowVocabulary.SERVICE_WEATHER_FEED,
                found -> addBehaviour(new WeatherSubscriber(this, found.get(0), this::onWeather))));
        addBehaviour(new StreamReceiver(this, SnowVocabulary.PROTOCOL_OBSERVATION, this::onObservation));
        showState();
    }

    @Override
    protected DirectiveOutcome onDirective(OperatorDirective d) {
        if (!DirectiveKind.SET_TRUST.name().equals(d.getKind())) {
            return super.onDirective(d);
        }
        double w = d.getAmount();
        if (w < 0 || w > 1) {
            return DirectiveOutcome.refused("a reporter weight must be in [0, 1]");
        }
        double official = register.weightOfficial();
        double plow = register.weightPlow();
        switch (d.getValue().toLowerCase(java.util.Locale.ROOT)) {
            case "official" -> register.setWeights(w, plow);
            case "plow" -> register.setWeights(official, w);
            default -> {
                return DirectiveOutcome.refused("reporter must be official or plow, not " + d.getValue());
            }
        }
        showState();
        return DirectiveOutcome.applied(String.format(java.util.Locale.ROOT,
                "reporter weights now official %.2f, plow %.2f (were %.2f, %.2f); new evidence is scored with them",
                register.weightOfficial(), register.weightPlow(), official, plow));
    }

    // ---- evidence intake ------------------------------------------------------------------------

    private void onWeather(WeatherReport w) {
        for (IncidentReport i : w.getIncidentList()) {
            inbox.add(new Pending("obs-official-" + i.getOccurrenceId(), OFFICIAL_REPORTER, SourceKind.OFFICIAL,
                    i.getEdgeId(), w.getTick(), i.getCategory(), i.getSeverity(), i.getNote()));
        }
        clearances.addAll(w.getClearanceList());
    }

    private void onObservation(ACLMessage m) {
        try {
            ContentElement ce = extract(m);
            if (ce instanceof ObservationRecorded r && r.getObservation() != null) {
                HazardObservation o = r.getObservation();
                if (!m.getSender().getLocalName().equals(o.getReporterId())) {
                    notUnderstood(m, "reporter " + o.getReporterId() + " does not match the sender");
                    return;
                }
                inbox.add(new Pending(o.getObservationId(), o.getReporterId(), SourceKind.PLOW, o.getEdgeId(),
                        o.getObservedTick(), o.getCategory(), o.getSeverityHint(), o.getNote()));
                return;
            }
            notUnderstood(m, "expected (ObservationRecorded (HazardObservation …))");
        } catch (Exception e) {
            notUnderstood(m, "malformed observation: " + e.getMessage());
        }
    }

    private void notUnderstood(ACLMessage m, String why) {
        ACLMessage nu = m.createReply();
        nu.setPerformative(ACLMessage.NOT_UNDERSTOOD);
        nu.setContent(why);
        send(nu);
        decision("rejected observation from " + m.getSender().getLocalName() + ": " + why);
    }

    // ---- REVIEW phase -----------------------------------------------------------------------------

    @Override
    protected void onTick(TickNotice t) {
        if (!t.is(Phase.REVIEW)) {
            return;
        }
        List<Pending> batch = new ArrayList<>(inbox);
        inbox.clear();
        batch.sort(Comparator.comparing(Pending::reporterId).thenComparing(Pending::observationId));
        for (Pending p : batch) {
            HazardRegister.Result r = register.accept(p.observationId(), p.reporterId(), p.source(), p.edgeId(),
                    p.tick(), p.category(), p.severityHint(), p.note());
            switch (r.outcome()) {
                case DUPLICATE -> decision("duplicate observation " + p.observationId() + " ignored");
                case REJECTED -> {
                    decision("rejected observation " + p.observationId() + ": " + r.reason());
                    record("OBSERVATION_REJECTED", "observationId=" + p.observationId() + ";reason=" + r.reason());
                }
                case ADDED -> {
                    HazardRegister.Candidate h = register.get(r.hazardId()).orElseThrow();
                    ctx.world().hazards().writeEvidence(h.hazardId(), h.edgeId(), h.category(), h.severity(),
                            h.confidence(), h.revision(), h.previousCandidateId(), h.evidenceIds().size(), t.tick());
                    record("OBSERVATION", "observationId=" + p.observationId() + ";hazardId=" + h.hazardId()
                            + ";reporterId=" + p.reporterId() + ";edgeId=" + p.edgeId());
                    decision(String.format("%s from %s on edge %d → %s %s rev %d: confidence %.2f, %s%s",
                            p.category(), p.reporterId(), p.edgeId(), h.hazardId(),
                            h.previousCandidateId() != null && h.evidence().size() == 1
                                    ? "(reconsideration of " + h.previousCandidateId() + ")" : "",
                            h.revision(), h.confidence(), h.severity(),
                            r.changed() ? "" : " (same reporter: score unchanged)"));
                }
            }
        }
        for (HazardRegister.Candidate h : register.needingReview()) {
            propose(h, h.suggestedEffect());
        }
        for (ClearanceReport c : clearances) {
            List<HazardRegister.Candidate> targets = register.forClearance(c.getEdgeId());
            if (targets.isEmpty()) {
                decision("clearance of " + c.getOccurrenceId() + " on edge " + c.getEdgeId()
                        + ": no verified blocking hazard there");
            }
            for (HazardRegister.Candidate h : targets) {
                decision("official clearance of " + c.getOccurrenceId() + " → asking to resolve " + h.hazardId());
                propose(h, "RESOLVE");
            }
        }
        clearances.clear();
        showState();
    }

    private void propose(HazardRegister.Candidate h, String effect) {
        if (reviewer == null) {
            List<AID> found = search(SnowVocabulary.SERVICE_COORDINATION);
            if (found.isEmpty()) {
                error("no reviewer registered; " + h.hazardId() + " stays unresolved");
                return;
            }
            reviewer = found.get(0);
        }
        String eventId = ctx.world().ledger().eventId();
        PublishAssessment pa = stamp(new PublishAssessment(), eventId, h.revision());
        pa.setHazardId(h.hazardId());
        pa.setEvidenceRevision(h.revision());
        pa.setEdgeId(h.edgeId());
        pa.setCategory(h.category().name());
        pa.setSeverity(h.severity().name());
        pa.setConfidence(Math.round(h.confidence() * 10000) / 10000.0);
        pa.setSuggestedEffect(effect);
        pa.setPreviousCandidateId(h.previousCandidateId());
        pa.setEvidenceIds(h.evidenceIds());
        ACLMessage m = newMessage(ACLMessage.PROPOSE, FIPANames.InteractionProtocol.FIPA_PROPOSE,
                conversationId(eventId, SnowVocabulary.CONV_REVIEW_HAZARD + "/" + h.hazardId() + "/" + effect.toLowerCase()
                        + "/rev-" + h.revision() + "/" + (++proposals)), reviewer);
        m.setReplyByDate(replyBy(ctx.config().getLong("protocol.reviewDeadlineMillis")));
        fill(m, new Action(getAID(), pa));
        if (!"RESOLVE".equals(effect)) {
            register.markProposed(h.hazardId(), h.revision());
        }
        awaiting++;
        busy("review", true);
        addBehaviour(new Review(m, h.hazardId(), effect));
        decision(String.format("propose PublishAssessment(%s rev %d, %s on edge %d, confidence %.2f, effect %s)",
                h.hazardId(), h.revision(), h.category(), h.edgeId(), h.confidence(), effect));
    }

    /** ReviewHazard, Monitor side: one Propose per assessment; the decision is mirrored. */
    private final class Review extends ProposeInitiator {
        private final String hazardId;
        private final String effect;

        Review(ACLMessage propose, String hazardId, String effect) {
            super(HazardMonitorAgent.this, propose);
            this.hazardId = hazardId;
            this.effect = effect;
        }

        @Override
        protected void handleAcceptProposal(ACLMessage accept) {
            mirror(accept);
        }

        @Override
        protected void handleRejectProposal(ACLMessage reject) {
            mirror(reject);
        }

        @Override
        @SuppressWarnings("rawtypes")
        protected void handleAllResponses(Vector responses) {
            if (responses.isEmpty()) {
                register.reviewMissing(hazardId);
                decision("no review decision for " + hazardId + " before the deadline → candidate kept "
                        + "unresolved, no effect applied; proposed again at the next review");
            }
            if (--awaiting <= 0) {
                awaiting = 0;
                busy("review", false);
            }
        }

        private void mirror(ACLMessage reply) {
            try {
                ContentElement ce = extract(reply);
                if (ce instanceof HazardDecisionRecorded r && r.getDecision() != null) {
                    HazardDecision d = r.getDecision();
                    HazardStatus s = HazardStatus.valueOf(d.getStatus());
                    boolean applied = register.mirror(d.getHazardId(), s, d.getDecisionId(), d.getEvidenceRevision());
                    decision(String.format("mirrored %s: %s is %s (%s)%s", d.getDecisionId(), d.getHazardId(), s,
                            d.getReason(), applied ? "" : " — stale reply kept as history only"));
                    showState();
                    return;
                }
            } catch (Exception e) {
                error("cannot decode review decision for " + hazardId + ": " + e.getMessage());
                return;
            }
            error("review reply for " + hazardId + " (" + effect + ") carries no HazardDecisionRecorded");
        }
    }

    private void showState() {
        long open = register.all().stream().filter(h -> h.status() == HazardStatus.NEW).count();
        long verified = register.all().stream().filter(h -> h.status() == HazardStatus.VERIFIED).count();
        int total = register.all().size();
        state(total == 0 ? "Watching · no hazards"
                : String.format("Watching · %d hazard(s): %d under review, %d verified", total, open, verified));
        property("Trust: official feed", String.format(java.util.Locale.ROOT, "%.2f", register.weightOfficial()));
        property("Trust: plow sensors", String.format(java.util.Locale.ROOT, "%.2f", register.weightPlow()));
        property("Clustering window", ctx.config().getInt("hazard.aggregationWindowTicks") + " ticks");
        property("Hazards", total == 0 ? "none" : total + " (" + open + " under review, " + verified + " verified)");
    }
}
