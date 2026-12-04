package ca.ucalgary.seng696.snowplow.bootstrap;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Launch parameters (A2 &sect;1.2, NFR9): config/run.properties plus command-line overrides.
 * The resolved values are recorded with every run so results can be reproduced.
 */
public final class RunConfiguration {

    public static final Path DEFAULT_FILE = Path.of("config", "run.properties");

    private final Properties props;
    private Integer maxTicks;
    private boolean inputsGiven;

    private RunConfiguration(Properties props) {
        this.props = props;
    }

    public static RunConfiguration load(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return new RunConfiguration(p);
    }

    /** Parses CLI arguments; returns null when --help was requested. */
    public static RunConfiguration fromArgs(String[] args) throws IOException {
        Path file = DEFAULT_FILE;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--config") && i + 1 < args.length) {
                file = Path.of(args[i + 1]);
            }
        }
        RunConfiguration cfg = load(file);
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (List.of("--plows", "--network", "--fleet", "--scenario", "--operator", "--config").contains(a)) {
                cfg.inputsGiven = true;
            }
            switch (a) {
                case "--help", "-h" -> { return null; }
                case "--config" -> i++;
                case "--headless" -> cfg.set("ui.enabled", "false");
                case "--no-dialog" -> cfg.set("ui.startDialog", "false");
                case "--no-splash" -> cfg.set("ui.splash", "false");
                case "--rma" -> cfg.set("jade.rma", "true");
                case "--sniffer" -> cfg.set("jade.sniffer", "true");
                case "--verbose" -> {
                    cfg.set("console.showTicks", "true");
                    cfg.set("console.showPlatform", "true");
                    cfg.set("console.showWeatherUpdates", "true");
                }
                case "--plows" -> cfg.set("input.fleet", "data/sample/fleet-" + need(args, ++i, a) + ".json");
                case "--network" -> cfg.set("input.network", need(args, ++i, a));
                case "--fleet" -> cfg.set("input.fleet", need(args, ++i, a));
                case "--scenario" -> cfg.set("input.scenario", need(args, ++i, a));
                case "--operator" -> cfg.set("operator.script", need(args, ++i, a));
                case "--tick-ms" -> cfg.set("clock.tickWallMillis", need(args, ++i, a));
                case "--port" -> cfg.set("jade.localPort", need(args, ++i, a));
                case "--out" -> cfg.set("output.dir", need(args, ++i, a));
                case "--snapshot" -> cfg.set("ui.snapshot", need(args, ++i, a));
                case "--dark" -> cfg.set("ui.theme", "dark");
                case "--contrast" -> cfg.set("ui.theme", "contrast");
                case "--inspect" -> cfg.set("ui.inspect", need(args, ++i, a));
                case "--ticks" -> cfg.maxTicks = Integer.parseInt(need(args, ++i, a));
                case "--set" -> {
                    String kv = need(args, ++i, a);
                    int eq = kv.indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("--set expects key=value, got " + kv);
                    }
                    cfg.set(kv.substring(0, eq), kv.substring(eq + 1));
                    cfg.inputsGiven |= kv.startsWith("input.") || kv.startsWith("operator.");
                }
                default -> throw new IllegalArgumentException("Unknown option: " + a + " (try --help)");
            }
        }
        return cfg;
    }

    private static String need(String[] args, int i, String opt) {
        if (i >= args.length) {
            throw new IllegalArgumentException(opt + " needs a value");
        }
        return args[i];
    }

    public static String usage() {
        return """
                Usage: scripts/run.sh [options]
                  --headless            no Swing monitor (console + CSV/SQLite only)
                  --no-dialog           start at once with the configured inputs (no start dialog)
                  --no-splash           no splash screen at launch
                  --plows 3|6           use data/sample/fleet-<n>.json
                  --network FILE        district network JSON
                  --fleet FILE          fleet configuration JSON
                  --scenario FILE       storm scenario JSON
                  --operator FILE       operator script: directives to replay (e.g. a run's
                                        output/<runId>/operator-script.json)
                  --ticks N             stop after N ticks (default: scenario horizon)
                  --tick-ms N           wall-clock milliseconds per tick (default 1000; 0 = full speed)
                  --rma                 also open the JADE RMA GUI
                  --sniffer             also open the JADE Sniffer on all application agents
                  --port N              JADE main-container port (default 1099)
                  --out DIR             output directory (default output)
                  --snapshot FILE.png   render the GUI to PNGs when the run ends (works headless)
                  --dark                start the GUI in dark mode (the theme button cycles light, dark, contrast)
                  --contrast            start the GUI in high contrast (print, projectors, low vision)
                  --inspect AGENT       open AGENT's property panel at start (e.g. plow-2, weather)
                  --verbose             also print ticks, weather updates and DF/AMS messages
                  --config FILE         properties file (default config/run.properties)
                  --set key=value       override any property, e.g.
                                        --set allocation.policy=fixed   (A2 §12.2 baseline)
                                        --set planning.localSearch=false
                Default inputs: Calgary Beltline district (288 streets), 6 plows, its six-hour storm.
                Examples:
                  scripts/run.sh --tick-ms 300                                  (faster than the default)
                  scripts/run.sh --headless --tick-ms 0                         (full speed, no window)
                  scripts/run.sh --scenario data/calgary/calm-6h.json            (no-disruption control)
                  scripts/run.sh --network data/sample/district-grid.json \\
                                 --scenario data/sample/storm-6h.json --plows 3   (5 x 5 test grid)
                  scripts/run.sh --operator output/<runId>/operator-script.json (replay operator input)
                  scripts/experiments.sh                                        (experiment matrix)
                """;
    }

    public void set(String key, String value) {
        props.setProperty(key, value);
    }

    public String get(String key) {
        String v = props.getProperty(key);
        if (v == null) {
            throw new IllegalStateException("Missing configuration key: " + key);
        }
        return v.trim();
    }

    public int getInt(String key) { return Integer.parseInt(get(key)); }
    public long getLong(String key) { return Long.parseLong(get(key)); }
    public double getDouble(String key) { return Double.parseDouble(get(key)); }
    public boolean getBool(String key) { return Boolean.parseBoolean(get(key)); }

    /** {@code key} as a boolean, or {@code dflt} when an older configuration file lacks it. */
    public boolean getBool(String key, boolean dflt) {
        String v = props.getProperty(key);
        return v == null || v.isBlank() ? dflt : Boolean.parseBoolean(v.trim());
    }
    public Path getPath(String key) { return Path.of(get(key)); }

    /** Optional tick cap from --ticks; null means "run to the scenario horizon". */
    public Integer maxTicks() { return maxTicks; }

    /** True when the command line chose inputs (then the start dialog is not shown). */
    public boolean inputsGiven() { return inputsGiven; }

    public boolean uiEnabled() { return getBool("ui.enabled"); }

    /** Sorted copy of all resolved values, recorded with the run. */
    public Map<String, String> snapshot() {
        Map<String, String> m = new TreeMap<>();
        props.stringPropertyNames().forEach(k -> m.put(k, props.getProperty(k).trim()));
        if (maxTicks != null) {
            m.put("run.maxTicks", maxTicks.toString());
        }
        return m;
    }
}
