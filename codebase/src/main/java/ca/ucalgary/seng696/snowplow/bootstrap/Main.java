package ca.ucalgary.seng696.snowplow.bootstrap;

import ca.ucalgary.seng696.snowplow.agents.OperatorAgent;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.operator.Directive;
import ca.ucalgary.seng696.snowplow.operator.OperatorConsole;
import ca.ucalgary.seng696.snowplow.io.EventLogWriter;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.io.MetricsWriter;
import ca.ucalgary.seng696.snowplow.io.RouteBoardHistoryWriter;
import ca.ucalgary.seng696.snowplow.simulation.Quiescence;
import ca.ucalgary.seng696.snowplow.io.SqliteRunStore;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityBus;
import ca.ucalgary.seng696.snowplow.monitoring.ConsoleSink;
import ca.ucalgary.seng696.snowplow.monitoring.MessageCounter;
import ca.ucalgary.seng696.snowplow.simulation.ClockService;
import ca.ucalgary.seng696.snowplow.simulation.ScenarioReader;
import ca.ucalgary.seng696.snowplow.ui.MonitorFrame;
import ca.ucalgary.seng696.snowplow.ui.MonitorPanel;
import ca.ucalgary.seng696.snowplow.ui.SplashWindow;
import ca.ucalgary.seng696.snowplow.ui.StartDialog;
import ca.ucalgary.seng696.snowplow.ui.Theme;
import ca.ucalgary.seng696.snowplow.validation.InputValidationException;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Entry point. Bootstrap sequence (A2 &sect;12.4): validate inputs; build World; open outputs;
 * start the JADE container and agents; wait for DF registrations and weather subscriptions;
 * run the clock; write the outcome and close outputs before releasing the container.
 */
public final class Main {

    /** Strong reference so JADE's INFO logging stays muted. */
    private static final Logger JADE_LOG = Logger.getLogger("jade");

    private Main() {
    }

    public static void main(String[] args) {
        System.exit(run(args, true));
    }

    /**
     * Runs one simulation.
     *
     * @param exitWhenDone false in tests: never blocks on the UI
     * @return process exit code
     */
    public static int run(String[] args, boolean exitWhenDone) {
        RunConfiguration cfg;
        try {
            cfg = RunConfiguration.fromArgs(args);
        } catch (Exception e) {
            System.err.println(e.getMessage());
            System.err.println(RunConfiguration.usage());
            return 2;
        }
        if (cfg == null) {
            System.out.println(RunConfiguration.usage());
            return 0;
        }
        JADE_LOG.setLevel(Level.WARNING);
        boolean window = cfg.uiEnabled() && !GraphicsEnvironment.isHeadless() && cfg.get("ui.snapshot").isEmpty();
        SplashWindow splash = window && cfg.getBool("ui.splash", true)
                ? SplashWindow.open(Theme.parse(cfg.get("ui.theme"))) : null;
        try {
            return run(cfg, splash, exitWhenDone);
        } finally {
            if (splash != null) {
                splash.close(); // normally already closed once the agents are up
            }
        }
    }

    private static int run(RunConfiguration cfg, SplashWindow splash, boolean exitWhenDone) {
        // Start dialog: with the window and no inputs on the command line, let the user choose them.
        if (cfg.uiEnabled() && !GraphicsEnvironment.isHeadless() && cfg.getBool("ui.startDialog")
                && !cfg.inputsGiven() && cfg.get("ui.snapshot").isEmpty()) {
            step(splash, "Ready", 0.15);
            if (splash != null) {
                splash.pause();
            }
            if (!StartDialog.ask(cfg)) {
                System.out.println("Start dialog closed: no run.");
                return 0;
            }
            if (splash != null) {
                splash.resume();
            }
        }

        step(splash, "Validating the district, fleet and storm…", 0.22);
        InputBundle inputs;
        try {
            inputs = InputLoader.load(cfg.getPath("input.network"), cfg.getPath("input.fleet"),
                    cfg.getPath("input.scenario"));
        } catch (InputValidationException e) {
            return fail(splash, "Input rejected before agent start:\n" + e.getMessage());
        } catch (Exception e) {
            return fail(splash, "Cannot read inputs: " + e);
        }

        String runId = "run-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path outDir = cfg.getPath("output.dir");
        Path runDir = outDir.resolve(runId);

        ActivityBus bus = new ActivityBus(runId);
        bus.addSink(new ConsoleSink(cfg.getBool("console.showTicks"), cfg.getBool("console.showPlatform"),
                cfg.getBool("console.showWeatherUpdates")));
        MessageCounter counter = new MessageCounter();
        bus.addSink(counter);
        step(splash, "Opening the run log and database…", 0.32);
        SqliteRunStore db;
        try {
            bus.addSink(new EventLogWriter(runDir.resolve("events.csv")));
            db = new SqliteRunStore(outDir.resolve("snowplow.db"));
            db.startRun(runId, inputs.scenario().seed(), inputs.scenario().tickSeconds(),
                    inputs.scenario().horizonTicks(), inputs, cfg.snapshot());
            bus.addSink(db);
        } catch (Exception e) {
            return fail(splash, "Cannot open outputs in " + outDir + ": " + e);
        }

        World world = new World(inputs);
        ScenarioReader scenario = new ScenarioReader(inputs.scenario());
        Quiescence quiet = new Quiescence();
        ClockService clock = new ClockService(scenario, bus, quiet, cfg.getLong("clock.tickWallMillis"), cfg.maxTicks(),
                cfg.getLong("clock.phaseTimeoutMillis"));
        RunContext ctx = new RunContext(runId, cfg, inputs, world, bus, scenario, clock, quiet);
        String script = cfg.get("operator.script");
        if (script != null && !script.isBlank()) {
            try {
                int n = ctx.operator().load(Path.of(script));
                bus.lifecycle("runtime", "operator script " + script + ": " + n + " directive(s) queued");
            } catch (Exception e) {
                return fail(splash, "Cannot read operator script " + script + ": " + e.getMessage());
            }
        }
        clock.setOperatorGate(t -> ctx.operator().hasDue(t, OperatorAgent::delivered));

        String snapshot = cfg.get("ui.snapshot");
        boolean showWindow = cfg.uiEnabled() && !GraphicsEnvironment.isHeadless();
        if (cfg.uiEnabled() && !showWindow) {
            System.err.println("No display available; continuing headless.");
        }
        MonitorPanel panel = null;
        MonitorFrame ui = null;
        if (showWindow || !snapshot.isEmpty()) {
            step(splash, "Building the monitor…", 0.42);
            panel = MonitorPanel.create(ctx, runDir);
            bus.addSink(panel);
            if (showWindow) {
                ui = MonitorFrame.open(ctx, panel);
            }
        }

        bus.lifecycle("runtime", String.format("run %s: network '%s' (%d edges, %d required), %d plows, scenario '%s' (%d ticks, seed %d)",
                runId, inputs.network().name(), inputs.network().edges().size(), inputs.network().requiredEdgeCount(),
                inputs.fleet().size(), inputs.scenario().name(), clock.lastTick() + 1, inputs.scenario().seed()));

        AgentLauncher launcher = new AgentLauncher(ctx);
        int[] started = {0};
        launcher.onStart(name -> {
            started[0]++;
            step(splash, "Starting " + name + " (" + started[0] + " of " + launcher.agentCount() + ")",
                    0.55 + 0.4 * started[0] / launcher.agentCount());
        });
        String outcome;
        try {
            step(splash, "Starting the JADE platform…", 0.5);
            launcher.startAll();
            if (splash != null) {
                splash.finish("All agents registered · starting the clock");
            }
            clock.setHook((tick, entry) -> {
                // Scenario conditions a Plow sensor can detect, and their scripted clearance.
                entry.incidents().stream().filter(i -> i.detection() == DetectionSource.PLOW_SENSOR)
                        .forEach(world::placeCondition);
                entry.clearances().forEach(c -> world.clearCondition(c.occurrenceId()));
                for (Directive d : ctx.operator().takeDue(tick, x -> !OperatorAgent.delivered(x))) {
                    addPlow(ctx, launcher, d, tick); // platform action: fleet membership (FR14)
                }
                for (Long id : entry.joinPlowIds()) {
                    try {
                        launcher.startPlow(id);
                        bus.lifecycle("runtime", "plow-" + id + " joined the platform at tick " + tick);
                    } catch (Exception e) {
                        bus.error("runtime", "plow-" + id + " could not join: " + e.getMessage());
                    }
                }
            });
            bus.lifecycle("runtime", "all agents registered and subscribed → starting clock");
            clock.start(launcher.controllers());
            clock.awaitFinished();
            Thread.sleep(Math.max(500, 3 * clock.tickWallMillis())); // let agents drain the last tick
            outcome = outcome(ctx);
        } catch (Exception e) {
            bus.error("runtime", "run aborted: " + e.getMessage());
            outcome = "FAILED: " + e.getMessage();
        }

        int lastTick = Math.max(clock.currentTick(), 0);
        ctx.operator().close();
        bus.lifecycle("runtime", "run finished at tick " + lastTick + ": " + outcome);
        try {
            MetricsWriter.write(runDir.resolve("metrics.txt"), runId, outcome, lastTick, inputs, ctx.world(), ctx.stats(),
                    cfg.snapshot(), counter.snapshot(), clock.timeouts());
            RouteBoardHistoryWriter.write(runDir.resolve("route-board.csv"), ctx.world());
            if (!ctx.operator().entries().isEmpty()) {
                ctx.operator().save(runDir.resolve("operator-script.json"));
                java.nio.file.Files.writeString(runDir.resolve("metrics.txt"), String.format(
                        "# operator input (replay with --operator %s)%noperator.directives=%d%noperator.applied=%d%n"
                                + "operator.refused=%d%n", runDir.resolve("operator-script.json"),
                        ctx.operator().entries().size(), ctx.operator().count(OperatorConsole.Status.APPLIED),
                        ctx.operator().count(OperatorConsole.Status.REFUSED)),
                        java.nio.file.StandardOpenOption.APPEND);
            }
            db.finishRun(runId, outcome, lastTick);
        } catch (Exception e) {
            System.err.println("Cannot write run outcome: " + e);
        }
        launcher.stop();
        bus.lifecycle("runtime", "outputs: " + runDir.resolve("events.csv") + ", " + runDir.resolve("metrics.txt")
                + ", " + outDir.resolve("snowplow.db"));
        if (ui != null) {
            ui.runFinished(outcome);
        } else if (panel != null) {
            panel.runFinished(outcome);
        }
        bus.close();
        if (panel != null && !snapshot.isEmpty()) {
            try {
                for (Path written : panel.writeSnapshot(Path.of(snapshot), 1600, 1000)) {
                    System.out.println("Monitor snapshot written to " + written);
                }
            } catch (Exception e) {
                System.err.println("Cannot write monitor snapshot: " + e);
            }
        }

        if (ui != null && exitWhenDone) {
            ui.awaitClosed(); // keep the window open for inspection
        }
        return outcome.startsWith("FAILED") ? 1 : 0;
    }

    private static void step(SplashWindow splash, String text, double fraction) {
        if (splash != null) {
            splash.status(text, fraction);
        }
    }

    /** Reports a start-up error on the console and, with the window, in a dialog. Returns exit code 1. */
    private static int fail(SplashWindow splash, String message) {
        System.err.println(message);
        if (splash != null) {
            splash.close();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    JTextArea text = new JTextArea(message);
                    text.setEditable(false);
                    text.setLineWrap(true);
                    text.setWrapStyleWord(true);
                    JScrollPane pane = new JScrollPane(text);
                    pane.setPreferredSize(new Dimension(560, Math.min(320, 60 + 18 * message.split("\n").length)));
                    JOptionPane.showMessageDialog(null, pane, "Snow Plowing MAS — cannot start",
                            JOptionPane.ERROR_MESSAGE);
                });
            } catch (Exception ignored) {
                // the console message above is enough
            }
        }
        return 1;
    }

    /** ADD_PLOW: the platform starts a new Plow agent at the depot; it joins through the DF. */
    private static void addPlow(RunContext ctx, AgentLauncher launcher, Directive d, int tick) {
        long id = ctx.nextPlowId();
        Directive done = d.plow(id);
        ctx.bus().record("operator", "DIRECTIVE", "directiveId=" + d.directiveId() + ";tick=" + tick + ";kind="
                + d.kind() + ";target=platform;plowId=" + id);
        try {
            ctx.plowAdded(id);
            launcher.startPlow(id);
            ctx.bus().lifecycle("runtime", "operator " + d.directiveId() + ": plow-" + id + " started at the depot (tick "
                    + tick + ")");
            ctx.operator().complete(done, OperatorConsole.Status.APPLIED, "plow-" + id + " started at the depot", tick);
        } catch (Exception e) {
            ctx.bus().error("runtime", "operator " + d.directiveId() + ": plow-" + id + " could not start: " + e.getMessage());
            ctx.operator().complete(done, OperatorConsole.Status.FAILED, "could not start: " + e.getMessage(), tick);
        }
    }

    private static String outcome(RunContext ctx) {
        int total = ctx.world().ledger().size();
        if (total == 0) {
            return "NO_EVENT (forecast never reached the trigger)";
        }
        int outstanding = ctx.world().ledger().outstanding().size();
        if ("CLOSED".equals(ctx.stats().eventStatus())) {
            return "CLOSED";
        }
        String causes = ctx.stats().outstandingCauses();
        if (outstanding == 0) {
            return "INCOMPLETE (" + (causes.isEmpty() ? "event not closed" : causes) + ")";
        }
        return "INCOMPLETE (" + outstanding + " of " + total + " passes outstanding"
                + (causes.isEmpty() ? "" : ": " + causes) + ")";
    }
}
