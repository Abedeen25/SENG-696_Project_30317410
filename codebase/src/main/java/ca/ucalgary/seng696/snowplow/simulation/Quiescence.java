package ca.ucalgary.seng696.snowplow.simulation;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * Phase-completion barrier (A2 &sect;3.4): the clock advances only when every agent has
 * acknowledged the phase notice, no agent reports pending work, no freshly delivered message is
 * waiting in a mailbox, and message deliveries have stopped.
 *
 * <p>Agents mark work that continues after their behaviour returns (a plan being computed, an
 * auction collecting bids, a review awaiting its reply, a Plow with unspent movement) with
 * {@link #busy(String, boolean)}. Every agent thread must be parked (no behaviour running). A
 * delivered message holds the clock until the receiving agent's
 * behaviours have looked at it (so a starved agent thread cannot be overtaken by the next
 * phase); one that stays unconsumed after that (no behaviour wants it) does not.</p>
 */
public final class Quiescence {

    /** Messages older than this are treated as stray, not as pending work. */
    public static final long STALE_NANOS = 400_000_000L;
    private static final long CHECK_NANOS = 400_000L;
    private static final int STABLE_CHECKS = 3;

    /** Mailbox view used by the barrier. */
    public interface Mailbox {
        /** True if a message delivered less than {@code staleNanos} ago is still waiting. */
        boolean hasFreshMessage(long staleNanos);
    }

    private final AtomicLong deliveries = new AtomicLong();
    private final AtomicLong acks = new AtomicLong();
    private final Set<Mailbox> mailboxes = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> busy = new ConcurrentHashMap<>();
    private final Map<String, Thread> agentThreads = new ConcurrentHashMap<>();

    /**
     * Registers an agent's own thread. The barrier also waits until every agent thread is parked
     * (all its behaviours blocked): a thread that is runnable may still be handling a message it
     * has already taken from its mailbox.
     */
    public void registerThread(String agent, Thread t) {
        agentThreads.put(agent, t);
    }

    private boolean threadsParked() {
        for (Thread t : agentThreads.values()) {
            Thread.State s = t.getState();
            if (s == Thread.State.RUNNABLE || s == Thread.State.BLOCKED) {
                return false;
            }
        }
        return true;
    }

    public void register(Mailbox m) {
        mailboxes.add(m);
    }

    public void unregister(Mailbox m) {
        mailboxes.remove(m);
    }

    public void delivered() {
        deliveries.incrementAndGet();
    }

    /** One phase notice fully handled by one agent. */
    public void ack() {
        acks.incrementAndGet();
    }

    public long acks() {
        return acks.get();
    }

    /** Marks or clears a named piece of pending work (keys are per agent and purpose). */
    public void busy(String key, boolean on) {
        if (on) {
            busy.merge(key, 1, (a, b) -> 1);
        } else {
            busy.remove(key);
        }
    }

    public Set<String> busyKeys() {
        return new TreeSet<>(busy.keySet());
    }

    /**
     * Waits until the platform is quiet for this phase. Returns false if {@code timeoutMillis}
     * passed first (the run continues; the caller reports the watchdog timeout).
     */
    public boolean await(long expectedAcks, long timeoutMillis, Supplier<Boolean> stop) {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        long last = -1;
        int stable = 0;
        while (System.nanoTime() < deadline) {
            if (stop.get()) {
                return true;
            }
            long d = deliveries.get();
            boolean quiet = acks.get() >= expectedAcks && busy.isEmpty()
                    && mailboxes.stream().noneMatch(m -> m.hasFreshMessage(STALE_NANOS)) && threadsParked();
            if (quiet && d == last) {
                if (++stable >= STABLE_CHECKS) {
                    return true;
                }
            } else {
                stable = 0;
            }
            last = d;
            LockSupport.parkNanos(CHECK_NANOS);
        }
        return false;
    }
}
