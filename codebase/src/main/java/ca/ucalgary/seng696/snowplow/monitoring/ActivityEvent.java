package ca.ucalgary.seng696.snowplow.monitoring;

import java.time.Instant;

/**
 * One append-only log record (A2 &sect;10.4, LogRecord: PK (runId, logSequence)).
 *
 * @param runId          run identifier
 * @param logSequence    monotonically increasing per run, assigned by {@link ActivityBus}
 * @param tick           logical simulation tick (-1 before the clock starts)
 * @param wallTime       wall-clock time the record was created (excluded from semantic replay)
 * @param type           record type
 * @param agent          local name of the agent the record is about (sender for messages)
 * @param counterpart    receiver of a message, or null
 * @param performative   ACL performative for messages, else null
 * @param protocol       ACL protocol for messages, else null
 * @param conversationId ACL conversation id for messages, else null
 * @param platform       true for JADE platform traffic (DF/AMS), false for domain traffic
 * @param summary        short human-readable description
 * @param detail         full payload (e.g. SL content), may be null
 */
public record ActivityEvent(
        String runId,
        long logSequence,
        int tick,
        Instant wallTime,
        ActivityType type,
        String agent,
        String counterpart,
        String performative,
        String protocol,
        String conversationId,
        boolean platform,
        String summary,
        String detail) {

    /** Builder-style factory used by publishers; sequence and run id are filled in by the bus. */
    public static ActivityEvent of(ActivityType type, String agent, String summary) {
        return new ActivityEvent(null, 0, -1, Instant.now(), type, agent, null, null, null, null, false, summary, null);
    }

    ActivityEvent stamped(String run, long seq, int currentTick) {
        int t = tick >= 0 ? tick : currentTick;
        return new ActivityEvent(run, seq, t, wallTime, type, agent, counterpart, performative, protocol,
                conversationId, platform, summary, detail);
    }
}
