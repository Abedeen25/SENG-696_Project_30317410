package ca.ucalgary.seng696.snowplow.bootstrap;

import ca.ucalgary.seng696.snowplow.agents.HazardMonitorAgent;
import ca.ucalgary.seng696.snowplow.agents.OperatorAgent;
import ca.ucalgary.seng696.snowplow.agents.OrchestratorAgent;
import ca.ucalgary.seng696.snowplow.agents.PlowAgent;
import ca.ucalgary.seng696.snowplow.agents.RoutePlannerAgent;
import ca.ucalgary.seng696.snowplow.agents.WeatherAgent;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import jade.core.Agent;
import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentController;
import jade.wrapper.ContainerController;
import jade.wrapper.StaleProxyException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Creates the single JADE main container and starts the application agents
 * (A2 &sect;12.4 bootstrap sequence).
 *
 * <p>Agents are constructed here and handed to JADE with {@code acceptNewAgent}, so each one
 * receives its {@link RunContext} (its environment permissions) through the constructor.
 * Start order: Weather, then Planner/Monitor/Plows, then the Orchestrator, waiting for DF
 * registrations at each step; finally both weather subscriptions must be in place.</p>
 */
public final class AgentLauncher {

    private static final long STEP_TIMEOUT_MS = 15_000;

    private final RunContext ctx;
    private final Map<String, AgentController> controllers = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    private ContainerController main;
    private java.util.function.Consumer<String> onStart = name -> { };

    public AgentLauncher(RunContext ctx) {
        this.ctx = ctx;
    }

    /** Called with each agent's local name just before it starts (start-up progress on the splash). */
    public void onStart(java.util.function.Consumer<String> listener) {
        this.onStart = listener;
    }

    /** Agents {@link #startAll()} starts: Weather, Planner, Monitor, the Plows, Orchestrator, Operator. */
    public int agentCount() {
        return 5 + ctx.inputs().fleet().plowIds().size();
    }

    public void startAll() throws Exception {
        Runtime rt = Runtime.instance();
        rt.setCloseVM(false);
        Profile p = new ProfileImpl();
        p.setParameter(Profile.PLATFORM_ID, SnowVocabulary.PLATFORM_ID);
        p.setParameter(Profile.LOCAL_PORT, ctx.config().get("jade.localPort"));
        p.setParameter(Profile.GUI, Boolean.toString(ctx.config().getBool("jade.rma")));
        p.setParameter(Profile.NO_MTP, "true"); // single host: no HTTP MTP needed
        main = rt.createMainContainer(p);
        if (main == null) {
            throw new IllegalStateException("JADE main container could not start (is port "
                    + ctx.config().get("jade.localPort") + " in use? try --port)");
        }
        ctx.bus().lifecycle("runtime", "JADE main container started (platform '" + SnowVocabulary.PLATFORM_ID
                + "', port " + ctx.config().get("jade.localPort") + ")");

        start(SnowVocabulary.AGENT_WEATHER, new WeatherAgent(ctx));
        awaitRegistered(SnowVocabulary.AGENT_WEATHER);

        start(SnowVocabulary.AGENT_PLANNER, new RoutePlannerAgent(ctx));
        start(SnowVocabulary.AGENT_HAZARD_MONITOR, new HazardMonitorAgent(ctx));
        for (Long id : ctx.inputs().fleet().plowIds()) {
            start(SnowVocabulary.plowName(id), new PlowAgent(ctx, id));
        }
        for (String name : List.copyOf(controllers.keySet())) {
            awaitRegistered(name);
        }

        start(SnowVocabulary.AGENT_ORCHESTRATOR, new OrchestratorAgent(ctx));
        awaitRegistered(SnowVocabulary.AGENT_ORCHESTRATOR);
        start(SnowVocabulary.AGENT_OPERATOR, new OperatorAgent(ctx));
        awaitRegistered(SnowVocabulary.AGENT_OPERATOR);

        if (!ctx.await(() -> ctx.subscriberCount() >= 2, STEP_TIMEOUT_MS)) {
            throw new IllegalStateException("weather subscriptions incomplete (" + ctx.subscriberCount() + "/2)");
        }
        if (!ctx.await(() -> ctx.isReady("plow-directory"), STEP_TIMEOUT_MS)) {
            throw new IllegalStateException("the orchestrator did not receive the plow directory from the DF");
        }

        if (ctx.config().getBool("jade.sniffer")) {
            String targets = String.join(";", controllers.keySet());
            main.createNewAgent("sniffer", "jade.tools.sniffer.Sniffer", new Object[]{targets}).start();
        }
    }

    /** FR14: starts a Plow that joins the fleet at a tick boundary and waits for its DF registration. */
    public void startPlow(long plowId) throws Exception {
        String name = SnowVocabulary.plowName(plowId);
        if (controllers.containsKey(name)) {
            return;
        }
        start(name, new PlowAgent(ctx, plowId));
        awaitRegistered(name);
    }

    private void start(String name, Agent agent) throws StaleProxyException {
        onStart.accept(name);
        AgentController c = main.acceptNewAgent(name, agent);
        controllers.put(name, c);
        c.start();
    }

    private void awaitRegistered(String name) throws InterruptedException {
        if (!ctx.await(() -> ctx.isRegistered(name), STEP_TIMEOUT_MS)) {
            throw new IllegalStateException(name + " did not register with the DF within " + STEP_TIMEOUT_MS + " ms");
        }
    }

    /** Application agents by local name, in start order. */
    public Map<String, AgentController> controllers() {
        return controllers;
    }

    public void stop() {
        if (main != null) {
            try {
                main.kill();
            } catch (StaleProxyException ignored) {
                // already gone
            }
            main = null;
        }
    }
}
