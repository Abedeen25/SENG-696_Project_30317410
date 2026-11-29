package ca.ucalgary.seng696.snowplow.bootstrap;

import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityBus;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.operator.OperatorConsole;
import ca.ucalgary.seng696.snowplow.simulation.ClockService;
import ca.ucalgary.seng696.snowplow.monitoring.RunStats;
import ca.ucalgary.seng696.snowplow.simulation.Quiescence;
import ca.ucalgary.seng696.snowplow.simulation.ScenarioReader;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything an agent is given at startup: run identity, frozen inputs, the shared World,
 * the activity bus and the clock. Also tracks startup readiness
 * (A2 &sect;12.4: wait for mandatory DF registrations and weather subscriptions).
 */
public final class RunContext {

    private final String runId;
    private final RunConfiguration config;
    private final InputBundle inputs;
    private final World world;
    private final ActivityBus bus;
    private final ScenarioReader scenario;
    private final ClockService clock;
    private final Quiescence quiet;
    private final RunStats stats = new RunStats();
    private final OperatorConsole operator;
    private final ca.ucalgary.seng696.snowplow.monitoring.AgentProperties properties =
            new ca.ucalgary.seng696.snowplow.monitoring.AgentProperties();
    private final List<Long> addedPlows = new java.util.concurrent.CopyOnWriteArrayList<>();

    private final Set<String> registered = ConcurrentHashMap.newKeySet();
    private final Set<String> subscribers = ConcurrentHashMap.newKeySet();

    public RunContext(String runId, RunConfiguration config, InputBundle inputs, World world, ActivityBus bus,
                      ScenarioReader scenario, ClockService clock, Quiescence quiet) {
        this.quiet = quiet;
        this.runId = runId;
        this.config = config;
        this.inputs = inputs;
        this.world = world;
        this.bus = bus;
        this.scenario = scenario;
        this.clock = clock;
        this.operator = new OperatorConsole(clock::currentTick);
    }

    public String runId() { return runId; }
    public RunConfiguration config() { return config; }
    public InputBundle inputs() { return inputs; }
    public World world() { return world; }
    public ActivityBus bus() { return bus; }
    public ScenarioReader scenario() { return scenario; }
    public ClockService clock() { return clock; }
    /** Phase barrier: agents acknowledge notices and mark pending work here. */
    public Quiescence quiet() { return quiet; }
    /** Evaluation bookkeeping (written by the Orchestrator, read by the metrics writer). */
    public RunStats stats() { return stats; }

    /** Operator directives (GUI or script) waiting for, or delivered by, the Operator agent. */
    public OperatorConsole operator() { return operator; }

    /** What every agent publishes about its own parameters and state (read by the GUI). */
    public ca.ucalgary.seng696.snowplow.monitoring.AgentProperties properties() { return properties; }

    /** All application agents of this run, in display order. */
    public List<String> agentNames() {
        List<String> names = new ArrayList<>(List.of(SnowVocabulary.AGENT_OPERATOR, SnowVocabulary.AGENT_ORCHESTRATOR,
                SnowVocabulary.AGENT_PLANNER, SnowVocabulary.AGENT_HAZARD_MONITOR, SnowVocabulary.AGENT_WEATHER));
        allPlowIds().forEach(id -> names.add(SnowVocabulary.plowName(id)));
        return names;
    }

    /** Every Plow id of the run so far: fleet, scripted joins and Plows the operator added. */
    public List<Long> allPlowIds() {
        java.util.TreeSet<Long> ids = new java.util.TreeSet<>(inputs.fleet().plowIds());
        ids.addAll(scenario.joiningPlowIds());
        ids.addAll(addedPlows);
        return List.copyOf(ids);
    }

    /** A Plow started on the operator's request (ADD_PLOW); returns its id. */
    public long nextPlowId() {
        return allPlowIds().stream().mapToLong(Long::longValue).max().orElse(0) + 1;
    }

    public void plowAdded(long id) {
        addedPlows.add(id);
    }

    // ---- readiness ----------------------------------------------------------------------

    public void markRegistered(String agent) {
        registered.add(agent);
        synchronized (this) {
            notifyAll();
        }
    }

    public void markSubscribed(String subscriber) {
        subscribers.add(subscriber);
        synchronized (this) {
            notifyAll();
        }
    }

    /** A named startup step is complete (e.g. the Orchestrator's plow directory is filled). */
    public void markReady(String step) {
        registered.add("ready:" + step);
        synchronized (this) {
            notifyAll();
        }
    }

    public boolean isReady(String step) {
        return registered.contains("ready:" + step);
    }

    public boolean isRegistered(String agent) {
        return registered.contains(agent);
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    /** Waits until {@code condition} holds or the timeout expires; returns whether it holds. */
    public synchronized boolean await(java.util.function.BooleanSupplier condition, long timeoutMillis)
            throws InterruptedException {
        long end = System.currentTimeMillis() + timeoutMillis;
        while (!condition.getAsBoolean()) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) {
                return false;
            }
            wait(Math.min(left, 100));
        }
        return true;
    }
}
