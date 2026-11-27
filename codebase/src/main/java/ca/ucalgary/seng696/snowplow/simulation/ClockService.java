package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityBus;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityType;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.IntConsumer;

/**
 * Common simulation clock (A2 &sect;3.4). One logical tick = scenario tickSeconds. Each tick is
 * announced as six ordered {@link Phase phases}; after each phase the clock waits on the
 * {@link Quiescence} barrier (every agent acknowledged, no pending work, no undelivered
 * messages) before announcing the next one. Wall pacing only adds a pause between ticks, so
 * runs are repeatable whatever the speed (NFR6, T11).
 *
 * <p>Ticks reach agents as {@link TickNotice} objects through JADE O2A, so the clock adds no
 * ACL traffic. Wall-clock watchdogs remain: a phase that does not settle within
 * {@code phaseTimeoutMillis} is reported and the run continues.</p>
 */
public final class ClockService implements Runnable {

    public static final String NAME = "clock";

    /** Runtime work at a tick boundary, before the WEATHER phase (scenario conditions, joins). */
    public interface TickHook {
        void beforeTick(int tick, ScenarioTick entry);
    }

    private final ScenarioReader scenario;
    private final ActivityBus bus;
    private final Quiescence quiet;
    private final int lastTick;
    private final int tickSeconds;
    private final long phaseTimeoutMillis;
    private volatile long tickWallMillis;
    private volatile boolean paused;
    private volatile boolean stopped;
    private volatile int currentTick = -1;
    private volatile Phase currentPhase;
    private Map<String, AgentController> agents = Map.of();
    private TickHook hook = (t, e) -> { };
    private java.util.function.IntPredicate operatorDue = t -> false;
    private final List<IntConsumer> tickListeners = new CopyOnWriteArrayList<>();
    private final CountDownLatch finished = new CountDownLatch(1);
    private final Set<String> unreachable = new HashSet<>();
    private int timeouts;
    private Thread thread;

    public ClockService(ScenarioReader scenario, ActivityBus bus, Quiescence quiet, long tickWallMillis,
                        Integer maxTicks, long phaseTimeoutMillis) {
        this.scenario = scenario;
        this.bus = bus;
        this.quiet = quiet;
        this.tickWallMillis = tickWallMillis;
        this.tickSeconds = scenario.scenario().tickSeconds();
        this.phaseTimeoutMillis = phaseTimeoutMillis;
        int horizon = scenario.scenario().horizonTicks();
        this.lastTick = (maxTicks == null ? horizon : Math.min(horizon, maxTicks)) - 1;
    }

    /** @param agents live map of application agents (agents joining later are added to it) */
    public void start(Map<String, AgentController> agents) {
        this.agents = agents;
        thread = new Thread(this, "simulation-clock");
        thread.setDaemon(true);
        thread.start();
    }

    public void setHook(TickHook hook) {
        this.hook = hook;
    }

    /** Whether the OPERATOR phase runs at a tick (some operator directive is due). */
    public void setOperatorGate(java.util.function.IntPredicate due) {
        this.operatorDue = due;
    }

    @Override
    public void run() {
        try {
            for (int t = 0; t <= lastTick && !stopped; t++) {
                waitWhilePaused();
                if (stopped) {
                    break;
                }
                currentTick = t;
                bus.setCurrentTick(t);
                bus.publish(ActivityEvent.of(ActivityType.TICK, NAME, "tick " + t + " (" + clockText(t) + ")"));
                ScenarioTick entry = scenario.entryAt(t);
                hook.beforeTick(t, entry);
                for (Phase phase : Phase.values()) {
                    if (stopped) {
                        break;
                    }
                    if (phase == Phase.OPERATOR && !operatorDue.test(t)) {
                        continue; // no directive due: the tick has the six phases of A2 §3.4
                    }
                    currentPhase = phase;
                    TickNotice notice = new TickNotice(t, phase, t * tickSeconds, tickSeconds,
                            entry.breakdownPlowIds(), entry.leavePlowIds(), t == lastTick);
                    long expected = quiet.acks() + deliver(notice);
                    if (!quiet.await(expected, phaseTimeoutMillis, () -> stopped)) {
                        timeouts++;
                        bus.error(NAME, "tick " + t + " phase " + phase + " did not settle within "
                                + phaseTimeoutMillis + " ms (pending: " + quiet.busyKeys() + "); continuing");
                    }
                }
                for (IntConsumer l : tickListeners) {
                    l.accept(t);
                }
                if (tickWallMillis > 0) {
                    Thread.sleep(tickWallMillis);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            finished.countDown();
        }
    }

    /** Puts the notice in every live agent's O2A queue; returns how many acknowledgements to expect. */
    private int deliver(TickNotice notice) {
        List<Map.Entry<String, AgentController>> targets;
        synchronized (agents) {
            targets = new ArrayList<>(agents.entrySet());
        }
        int n = 0;
        for (Map.Entry<String, AgentController> e : targets) {
            if (unreachable.contains(e.getKey())) {
                continue;
            }
            try {
                e.getValue().putO2AObject(notice, AgentController.ASYNC);
                n++;
            } catch (StaleProxyException ex) {
                unreachable.add(e.getKey());
                bus.error(NAME, e.getKey() + " is gone; no further ticks delivered to it (" + ex.getMessage() + ")");
            }
        }
        return n;
    }

    private synchronized void waitWhilePaused() throws InterruptedException {
        while (paused && !stopped) {
            wait();
        }
    }

    public synchronized void setPaused(boolean p) {
        paused = p;
        notifyAll();
    }

    public boolean isPaused() {
        return paused;
    }

    public synchronized void stop() {
        stopped = true;
        notifyAll();
    }

    public void setTickWallMillis(long ms) {
        tickWallMillis = Math.max(0, ms);
    }

    public long tickWallMillis() {
        return tickWallMillis;
    }

    public void addTickListener(IntConsumer l) {
        tickListeners.add(l);
    }

    public void awaitFinished() throws InterruptedException {
        finished.await();
    }

    public int currentTick() {
        return currentTick;
    }

    public Phase currentPhase() {
        return currentPhase;
    }

    public int lastTick() {
        return lastTick;
    }

    public int tickSeconds() {
        return tickSeconds;
    }

    /** Number of phases that hit the watchdog (0 in a clean, repeatable run). */
    public int timeouts() {
        return timeouts;
    }

    /** Simulated time since storm start as H:MM. */
    public String clockText(int tick) {
        int s = Math.max(0, tick) * tickSeconds;
        return String.format("%d:%02d", s / 3600, (s % 3600) / 60);
    }
}
