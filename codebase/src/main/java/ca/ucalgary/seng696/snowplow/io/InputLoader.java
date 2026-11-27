package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.domain.Basemap;
import ca.ucalgary.seng696.snowplow.domain.StreetInfo;
import ca.ucalgary.seng696.snowplow.domain.Depot;
import ca.ucalgary.seng696.snowplow.domain.DetectionSource;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.ScenarioTick;
import ca.ucalgary.seng696.snowplow.domain.ScriptedClearance;
import ca.ucalgary.seng696.snowplow.domain.ScriptedIncident;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.validation.InputValidationException;
import ca.ucalgary.seng696.snowplow.validation.InputValidator;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Reads the three UTF-8 JSON inputs (A2 &sect;10.6), converts them into typed domain objects,
 * checks their references and returns a frozen {@link InputBundle}.
 * The JSON shapes are documented in README.md and shown in data/sample/.
 */
public final class InputLoader {

    public static final int FORMAT_VERSION = 1;

    private static final Gson GSON = new Gson();

    private InputLoader() {
    }

    // ---- JSON shapes ---------------------------------------------------------------------

    record NetworkJson(int formatVersion, String name, DepotJson depot, List<NodeJson> nodes, List<EdgeJson> edges,
                       BasemapJson basemap) { }
    record BasemapJson(List<AreaJson> areas, List<LineJson> lines, List<LabelJson> labels) { }
    record AreaJson(String kind, String name, List<double[]> ring) { }
    record LineJson(String kind, String name, String ref, Double widthM, List<double[]> points) { }
    record LabelJson(String kind, String text, double lon, double lat) { }
    record DepotJson(long depotId, long nodeId) { }
    record NodeJson(long nodeId, double lon, double lat) { }
    record EdgeJson(long edgeId, long from, long to, Long twin, double lengthM, int priority, int passes,
                    double saltKgPerPass, List<double[]> geometry, String name, String roadClass) { }

    record FleetJson(int formatVersion, List<Long> plowIds, double capacityKg, double travelSpeedMps,
                     double serviceSpeedMps, int refillSeconds) { }

    record ScenarioJson(int formatVersion, String name, long seed, int tickSeconds, int horizonTicks,
                        List<TickJson> ticks) { }
    record TickJson(int tick, Double snowfallCm, Double forecastCm, List<IncidentJson> incidents,
                    List<ClearanceJson> clearances, List<Long> breakdowns, List<Long> joins, List<Long> leaves) { }
    record IncidentJson(String occurrenceId, long edgeId, String category, String severity, String detection,
                        String note) { }
    record ClearanceJson(String occurrenceId, long edgeId) { }

    // ---- loading -------------------------------------------------------------------------

    public static InputBundle load(Path networkFile, Path fleetFile, Path scenarioFile)
            throws IOException, InputValidationException {
        String networkText = Files.readString(networkFile, StandardCharsets.UTF_8);
        String fleetText = Files.readString(fleetFile, StandardCharsets.UTF_8);
        String scenarioText = Files.readString(scenarioFile, StandardCharsets.UTF_8);

        StreetNetwork network = parseNetwork(networkFile.toString(), networkText);
        reject(networkFile.toString(), InputValidator.checkNetwork(network));

        FleetConfig fleet = parseFleet(fleetFile.toString(), fleetText);
        reject(fleetFile.toString(), InputValidator.checkFleet(fleet, network));

        StormScenario scenario = parseScenario(scenarioFile.toString(), scenarioText);
        reject(scenarioFile.toString(), InputValidator.checkScenario(scenario, network, fleet));

        return new InputBundle(network, fleet, scenario, sha256(networkText), sha256(fleetText), sha256(scenarioText));
    }

    static StreetNetwork parseNetwork(String file, String json) throws InputValidationException {
        NetworkJson n = parse(file, json, NetworkJson.class);
        checkVersion(file, n.formatVersion());
        List<Node> nodes = nonNull(n.nodes()).stream().map(x -> new Node(x.nodeId(), x.lon(), x.lat())).toList();
        List<DirectedEdge> edges = nonNull(n.edges()).stream().map(e -> new DirectedEdge(e.edgeId(), e.from(), e.to(),
                e.twin(), e.lengthM(), e.priority(), e.passes(), e.saltKgPerPass(), nonNull(e.geometry()))).toList();
        if (edges.stream().map(DirectedEdge::edgeId).distinct().count() != edges.size()) {
            throw new InputValidationException(file, List.of("duplicate edge ids"));
        }
        if (nodes.stream().map(Node::nodeId).distinct().count() != nodes.size()) {
            throw new InputValidationException(file, List.of("duplicate node ids"));
        }
        Depot depot = n.depot() == null ? null : new Depot(n.depot().depotId(), n.depot().nodeId());
        java.util.Map<Long, StreetInfo> streets = new java.util.HashMap<>();
        for (EdgeJson e : nonNull(n.edges())) {
            if (e.name() != null || e.roadClass() != null) {
                String cls = e.roadClass() == null ? StreetInfo.classOf(e.priority()) : e.roadClass();
                if (!StreetInfo.ROAD_CLASSES.contains(cls)) {
                    throw new InputValidationException(file, List.of("edge " + e.edgeId() + ": unknown roadClass '" + cls
                            + "' (expected one of " + StreetInfo.ROAD_CLASSES + ")"));
                }
                streets.put(e.edgeId(), new StreetInfo(e.name(), cls));
            }
        }
        return new StreetNetwork(n.name(), depot, nodes, edges, streets, basemap(n.basemap()));
    }

    private static Basemap basemap(BasemapJson b) {
        if (b == null) {
            return Basemap.EMPTY;
        }
        return new Basemap(
                nonNull(b.areas()).stream().map(a -> new Basemap.Area(a.kind(), a.name(), nonNull(a.ring()))).toList(),
                nonNull(b.lines()).stream().map(l -> new Basemap.Line(l.kind(), l.name(), l.ref(),
                        l.widthM() == null ? 0 : l.widthM(), nonNull(l.points()))).toList(),
                nonNull(b.labels()).stream().map(l -> new Basemap.Label(l.kind(), l.text(), l.lon(), l.lat())).toList());
    }

    static FleetConfig parseFleet(String file, String json) throws InputValidationException {
        FleetJson f = parse(file, json, FleetJson.class);
        checkVersion(file, f.formatVersion());
        return new FleetConfig(nonNull(f.plowIds()), f.capacityKg(), f.travelSpeedMps(), f.serviceSpeedMps(),
                f.refillSeconds());
    }

    static StormScenario parseScenario(String file, String json) throws InputValidationException {
        ScenarioJson s = parse(file, json, ScenarioJson.class);
        checkVersion(file, s.formatVersion());
        try {
            List<ScenarioTick> ticks = nonNull(s.ticks()).stream().map(t -> new ScenarioTick(
                    t.tick(),
                    t.snowfallCm() == null ? 0.0 : t.snowfallCm(),
                    t.forecastCm(),
                    nonNull(t.incidents()).stream().map(i -> new ScriptedIncident(i.occurrenceId(), i.edgeId(),
                            HazardCategory.valueOf(i.category()), Severity.valueOf(i.severity()),
                            DetectionSource.valueOf(i.detection()), i.note())).toList(),
                    nonNull(t.clearances()).stream().map(c -> new ScriptedClearance(c.occurrenceId(), c.edgeId())).toList(),
                    nonNull(t.breakdowns()), nonNull(t.joins()), nonNull(t.leaves()))).toList();
            return new StormScenario(s.name(), s.seed(), s.tickSeconds(), s.horizonTicks(), ticks);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InputValidationException(file, List.of("invalid category/severity/detection value: " + e.getMessage()));
        }
    }

    private static <T> T parse(String file, String json, Class<T> type) throws InputValidationException {
        try {
            T value = GSON.fromJson(json, type);
            if (value == null) {
                throw new InputValidationException(file, List.of("empty file"));
            }
            return value;
        } catch (JsonParseException e) {
            throw new InputValidationException(file, List.of("malformed JSON: " + e.getMessage()));
        }
    }

    private static void checkVersion(String file, int v) throws InputValidationException {
        if (v != FORMAT_VERSION) {
            throw new InputValidationException(file, List.of("formatVersion " + v + " not supported (expected " + FORMAT_VERSION + ")"));
        }
    }

    private static void reject(String file, List<String> problems) throws InputValidationException {
        if (!problems.isEmpty()) {
            throw new InputValidationException(file, problems);
        }
    }

    private static <T> List<T> nonNull(List<T> l) {
        return l == null ? List.of() : l;
    }

    public static String sha256(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
