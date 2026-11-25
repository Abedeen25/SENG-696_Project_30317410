package ca.ucalgary.seng696.snowplow.simulation;

import ca.ucalgary.seng696.snowplow.monitoring.ActivityBus;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityType;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntConsumer;

/**
 * Common simulation clock (A2 &sect;3.4). One logical tick = scenario tickSeconds; wall pacing
 * is configurable. Ticks are delivered to agents as {@link TickNotice} objects via JADE O2A.
 *
 * <p>TODO(A2 &sect;3.4): the six ordered phases per tick with phase-completion acknowledgements
 * before advancing, so runs are repeatable independent of wall pacing (NFR6, T11).</p>
 */
public final class ClockService implements Runnable {

    public static final String NAME = "clock";

    private final ScenarioReader scenario;
    private final ActivityBus bus;
    private final int lastTick;
    private final int tickSeconds;
    private volatile long tickWallMillis;
    private volatile boolean paused;
    private volatile boolean stopped;
    private volatile int currentTick = -1;
    private Map<String, AgentController> agents = Map.of();
    private final List<IntConsumer> tickListeners = new CopyOnWriteArrayList<>();
    private final CountDownLatch finished = new CountDownLatch(1);
    private final java.util.Set<String> unreachable = new java.util.HashSet<>();
    private Thread thread;

    public ClockService(ScenarioReader scenario, ActivityBus bus, long tickWallMillis, Integer maxTicks) {
        this.scenario = scenario;
        this.bus = bus;
        this.tickWallMillis = tickWallMillis;
        this.tickSeconds = scenario.scenario().tickSeconds();
        int horizon = scenario.scenario().horizonTicks();
        this.lastTick = (maxTicks == null ? horizon : Math.min(horizon, maxTicks)) - 1;
    }

    public void start(Map<String, AgentController> agents) {
        this.agents = agents;
        thread = new Thread(this, "simulation-clock");
        thread.setDaemon(true);
        thread.start();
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
                TickNotice notice = new TickNotice(t, t * tickSeconds, scenario.entryAt(t).breakdownPlowIds(),
                        scenario.sensedIncidentsAt(t), t == lastTick);
                for (Map.Entry<String, AgentController> e : agents.entrySet()) {
                    if (unreachable.contains(e.getKey())) {
                        continue;
                    }
                    try {
                        e.getValue().putO2AObject(notice, AgentController.ASYNC);
                    } catch (StaleProxyException ex) {
                        unreachable.add(e.getKey());
                        bus.error(NAME, e.getKey() + " is gone; no further ticks delivered to it (" + ex.getMessage() + ")");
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

    public int lastTick() {
        return lastTick;
    }

    public int tickSeconds() {
        return tickSeconds;
    }

    /** Simulated time since storm start as H:MM. */
    public String clockText(int tick) {
        int s = Math.max(0, tick) * tickSeconds;
        return String.format("%d:%02d", s / 3600, (s % 3600) / 60);
    }
}
