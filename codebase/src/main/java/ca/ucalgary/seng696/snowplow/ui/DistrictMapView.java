package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.domain.Basemap;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetInfo;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.HazardBoard;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * City map of the district as the agents see it, drawn like a street map of Calgary: land,
 * parks, the Bow and Elbow rivers, the railway, roads cased and coloured by class (highway,
 * arterial, collector, local) with their names, highway shields and landmarks. The service
 * network sits on top with the agents' state:
 *
 * <ul>
 *   <li>each direction of a street is a lane, drawn on its right-hand side: <b>snow-covered</b>
 *       while a pass is outstanding, <b>plowed</b> (✓ green) when every pass is done,
 *       <b>blocked</b> (✕ red, dashed) under a BLOCK override;</li>
 *   <li>the route of the package selected in the route board (service solid, deadhead dashed);</li>
 *   <li>the depot, the Plows (avatars on their lanes) and hazards (icon + status label).</li>
 * </ul>
 *
 * <p>Interaction: wheel to zoom about the cursor, drag to pan, double-click to reset; hover for
 * details; click a street or a Plow to select it in the operator console, right-click for its
 * operator actions ({@link MapListener}).</p>
 *
 * <p>Status colours are reserved and always come with a mark and a legend entry, never colour
 * alone; road colours are cartographic and carry no status.</p>
 */
final class DistrictMapView extends JComponent {

    /** Clicks on the map, for the operator console. */
    interface MapListener {
        /** A street lane was clicked; {@code popup} for the context-menu gesture. */
        void streetClicked(DirectedEdge edge, MouseEvent e, boolean popup);

        void plowClicked(long plowId, MouseEvent e, boolean popup);

        /** Click on empty map. */
        void cleared();
    }

    // ---- colours -------------------------------------------------------------------------------

    private record MapColors(Color land, Color district, Color park, Color grounds, Color water, Color waterInk,
                             Color rail, Color railDash, Color labelInk, Color hoodInk, Color parkInk,
                             Color highway, Color highwayCase, Color arterial, Color arterialCase,
                             Color collector, Color collectorCase, Color local, Color localCase, Color snow) {
    }

    private static final MapColors LIGHT = new MapColors(
            new Color(0xf2efe9), new Color(0x257de0), new Color(0xcde6c0), new Color(0xe8dfcf), new Color(0xa9d1e0),
            new Color(0x3d7da6), new Color(0x9b9b9b), new Color(0xffffff), new Color(0x4a4a4a), new Color(0x938b7d),
            new Color(0x3f7d3a), new Color(0xf5b066), new Color(0xbd7a2f), new Color(0xfbe08a), new Color(0xc8a447),
            new Color(0xffffff), new Color(0xb8b0a2), new Color(0xffffff), new Color(0xd2cbbf), new Color(0x93b4d6));

    private static final MapColors DARK = new MapColors(
            new Color(0x1d2024), new Color(0x338ced), new Color(0x22392a), new Color(0x2f2b25), new Color(0x1b3646),
            new Color(0x7fb4d6), new Color(0x6a6f76), new Color(0x1d2024), new Color(0xc9ccd1), new Color(0x7c7f86),
            new Color(0x8fc48a), new Color(0xa8692f), new Color(0x5e3a17), new Color(0x857237), new Color(0x4a3f1d),
            new Color(0x4b5059), new Color(0x2b2e34), new Color(0x3d4148), new Color(0x2a2d32), new Color(0x58789a));

    private MapColors c;
    private Theme.Palette p;

    // ---- geometry -----------------------------------------------------------------------------

    private static final int MARGIN = 18;
    private static final int TOP = 44;
    private int legendH = 72;
    private static final double PLOW_SIZE = 30;
    private static final double PLOW_DX = 22;
    private static final double PLOW_DY = 22;
    private static final double PLOW_STEP = 33;

    /** One undirected street segment of the network: an edge and its twin (if two-way). */
    private record Road(DirectedEdge a, DirectedEdge b, String name, String roadClass) {
    }

    private final StreetNetwork network;
    private final World world;
    private final Basemap basemap;
    private final double cosLat;
    private final double minX;
    private final double maxX;
    private final double minY;
    private final double maxY;
    private final List<Road> roads = new ArrayList<>();
    private final Map<Long, Road> roadOf = new HashMap<>();
    private final Map<Long, Set<String>> namesAtNode = new HashMap<>();
    private final List<List<double[]>> networkNameRuns = new ArrayList<>();
    private final List<String> networkRunNames = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private RoutePackage selected;
    private Long selectedEdge;
    private Long selectedPlow;
    private MapListener listener;

    private double zoom = 1;
    private double panX;
    private double panY;
    private double scale;
    private double offX;
    private double offY;

    private record Hit(Line2D line, DirectedEdge edge, double tolerance) {
    }

    DistrictMapView(StreetNetwork network, World world) {
        this.network = network;
        this.world = world;
        this.basemap = network.basemap();
        double lat0 = network.nodes().values().stream().mapToDouble(Node::latitude).average().orElse(0);
        cosLat = Math.cos(Math.toRadians(lat0));
        minX = network.nodes().values().stream().mapToDouble(n -> n.longitude() * cosLat).min().orElse(0);
        maxX = network.nodes().values().stream().mapToDouble(n -> n.longitude() * cosLat).max().orElse(1);
        minY = network.nodes().values().stream().mapToDouble(Node::latitude).min().orElse(0);
        maxY = network.nodes().values().stream().mapToDouble(Node::latitude).max().orElse(1);
        buildRoads();
        setPreferredSize(new Dimension(640, 420));
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        Mouse m = new Mouse();
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(m);
    }

    private void buildRoads() {
        Set<Long> done = new java.util.HashSet<>();
        List<DirectedEdge> edges = new ArrayList<>(network.edges().values());
        edges.sort(Comparator.comparingLong(DirectedEdge::edgeId));
        for (DirectedEdge e : edges) {
            if (done.contains(e.edgeId())) {
                continue;
            }
            DirectedEdge twin = e.twinEdgeId() == null ? null : network.edge(e.twinEdgeId());
            StreetInfo info = network.street(e.edgeId());
            Road r = new Road(e, twin, info.name(), info.roadClass());
            roads.add(r);
            roadOf.put(e.edgeId(), r);
            done.add(e.edgeId());
            if (twin != null) {
                roadOf.put(twin.edgeId(), r);
                done.add(twin.edgeId());
            }
            if (info.name() != null) {
                namesAtNode.computeIfAbsent(e.fromNodeId(), k -> new TreeSet<>()).add(info.name());
                namesAtNode.computeIfAbsent(e.toNodeId(), k -> new TreeSet<>()).add(info.name());
            }
        }
        // straight runs of equally named segments, for street-name labels
        Map<String, List<Road>> byName = new LinkedHashMap<>();
        roads.stream().filter(r -> r.name() != null).forEach(r -> byName.computeIfAbsent(r.name(), k -> new ArrayList<>()).add(r));
        for (Map.Entry<String, List<Road>> en : byName.entrySet()) {
            Map<Long, List<Road>> at = new HashMap<>();
            for (Road r : en.getValue()) {
                at.computeIfAbsent(r.a().fromNodeId(), k -> new ArrayList<>()).add(r);
                at.computeIfAbsent(r.a().toNodeId(), k -> new ArrayList<>()).add(r);
            }
            Set<Road> used = new java.util.HashSet<>();
            for (Road start : en.getValue()) {
                if (used.contains(start)) {
                    continue;
                }
                // walk to one end, then collect the chain
                long end = start.a().fromNodeId();
                Road cur = start;
                Set<Road> seen = new java.util.HashSet<>(List.of(start));
                while (true) {
                    Road next = null;
                    for (Road r : at.getOrDefault(end, List.of())) {
                        if (!seen.contains(r)) {
                            next = r;
                        }
                    }
                    if (next == null) {
                        break;
                    }
                    seen.add(next);
                    end = other(next, end);
                    cur = next;
                }
                List<double[]> run = new ArrayList<>();
                long node = end;
                Road r = cur;
                run.add(geo(node));
                Set<Road> chain = new java.util.HashSet<>();
                while (r != null && chain.add(r)) {
                    used.add(r);
                    node = other(r, node);
                    run.add(geo(node));
                    Road next = null;
                    for (Road x : at.getOrDefault(node, List.of())) {
                        if (!chain.contains(x)) {
                            next = x;
                        }
                    }
                    r = next;
                }
                networkNameRuns.add(run);
                networkRunNames.add(en.getKey());
            }
        }
    }

    private static long other(Road r, long node) {
        return r.a().fromNodeId() == node ? r.a().toNodeId() : r.a().fromNodeId();
    }

    private double[] geo(long node) {
        Node n = network.node(node);
        return new double[]{n.longitude(), n.latitude()};
    }

    // ---- public API ---------------------------------------------------------------------------

    void setListener(MapListener l) {
        listener = l;
    }

    /** Zoom factor relative to the district fit (1 = whole district); used by tests and snapshots. */
    void setZoom(double z) {
        zoom = Math.max(0.3, Math.min(14, z));
        panX = 0;
        panY = 0;
        repaint();
    }

    void setSelectedPackage(RoutePackage pkg) {
        selected = pkg;
        repaint();
    }

    RoutePackage selectedPackage() {
        return selected;
    }

    void setSelectedEdge(Long edgeId) {
        selectedEdge = edgeId;
        selectedPlow = null;
        repaint();
    }

    void setSelectedPlow(Long plowId) {
        selectedPlow = plowId;
        selectedEdge = null;
        repaint();
    }

    /** "17 Ave SW (8 St SW → 7 St SW)" for an edge. */
    String describe(DirectedEdge e) {
        String name = network.street(e.edgeId()).name();
        String from = crossName(e.fromNodeId(), name);
        String to = crossName(e.toNodeId(), name);
        String base = name == null ? "edge " + e.edgeId() : abbreviate(name);
        if (from != null && to != null) {
            return base + " (" + abbreviate(from) + " → " + abbreviate(to) + ")";
        }
        return base + " (node " + e.fromNodeId() + " → " + e.toNodeId() + ")";
    }

    private String crossName(long node, String not) {
        for (String n : namesAtNode.getOrDefault(node, Set.of())) {
            if (!n.equals(not)) {
                return n;
            }
        }
        return null;
    }

    static String abbreviate(String name) {
        if (name == null) {
            return null;
        }
        return name.replace(" Street", " St").replace(" Avenue", " Ave").replace(" Trail", " Tr")
                .replace(" Drive", " Dr");
    }

    // ---- projection ---------------------------------------------------------------------------

    private void fit() {
        double w = Math.max(1, getWidth() - 2 * MARGIN);
        double h = Math.max(1, getHeight() - TOP - legendH - 20 - PLOW_DY);
        double spanX = Math.max(1e-9, maxX - minX);
        double spanY = Math.max(1e-9, maxY - minY);
        double base = Math.min(w / (spanX * 1.08), h / (spanY * 1.12));
        double cx = MARGIN + w / 2;
        double cy = TOP + 8 + h / 2;
        scale = base * zoom;
        offX = cx - (spanX / 2) * scale + panX;
        offY = cy - (spanY / 2) * scale + panY;
    }

    private Point2D at(double lon, double lat) {
        return new Point2D.Double(offX + (lon * cosLat - minX) * scale, offY + (maxY - lat) * scale);
    }

    private Point2D at(Node n) {
        return at(n.longitude(), n.latitude());
    }

    /** Pixels per metre at the current zoom. */
    private double pxPerM() {
        return scale / 111_000.0;
    }

    private double roadWidth(String roadClass) {
        double m = switch (roadClass) {
            case "highway" -> 26;
            case "arterial" -> 21;
            case "collector" -> 16;
            default -> 13;
        };
        double min = switch (roadClass) {
            case "highway" -> 6.5;
            case "arterial" -> 5.5;
            case "collector" -> 4.5;
            default -> 3.5;
        };
        return Math.max(min, Math.min(70, m * pxPerM()));
    }

    private static int classRank(String roadClass) {
        return switch (roadClass) {
            case "highway" -> 3;
            case "arterial" -> 2;
            case "collector" -> 1;
            default -> 0;
        };
    }

    /** Centre line of a road between its two end nodes, trimmed nowhere. */
    private Line2D centre(DirectedEdge e) {
        Point2D a = at(network.node(e.fromNodeId()));
        Point2D b = at(network.node(e.toNodeId()));
        return new Line2D.Double(a, b);
    }

    /** A directed edge's lane: right-hand half of a two-way road, the whole road when one-way. */
    private Line2D lane(DirectedEdge e) {
        Road r = roadOf.get(e.edgeId());
        Line2D l = centre(e);
        double dx = l.getX2() - l.getX1();
        double dy = l.getY2() - l.getY1();
        double len = Math.max(1e-9, Math.hypot(dx, dy));
        double w = roadWidth(r == null ? "local" : r.roadClass());
        double shift = r != null && r.b() != null ? w / 4 : 0;
        double nx = -dy / len * shift; // screen y grows downward: (-dy, dx) is the right-hand side
        double ny = dx / len * shift;
        double trim = Math.min(w * 0.55, len / 4);
        double ux = dx / len * trim;
        double uy = dy / len * trim;
        return new Line2D.Double(l.getX1() + nx + ux, l.getY1() + ny + uy, l.getX2() + nx - ux, l.getY2() + ny - uy);
    }

    private double laneWidth(DirectedEdge e) {
        Road r = roadOf.get(e.edgeId());
        double w = roadWidth(r == null ? "local" : r.roadClass());
        return r != null && r.b() != null ? Math.max(2, w * 0.36) : Math.max(2.5, w * 0.5);
    }

    // ---- painting -----------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics g0) {
        p = Theme.p();
        c = p.dark() ? DARK : LIGHT;
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(p.surface());
        g.fillRect(0, 0, getWidth(), getHeight());
        List<List<Item>> legend = legendRows(g);
        legendH = 12 + 20 * legend.size();
        fit();
        hits.clear();

        Shape keep = g.getClip();
        g.clipRect(0, 0, getWidth(), getHeight() - legendH);
        g.setColor(c.land());
        g.fillRect(0, 0, getWidth(), getHeight() - legendH);

        drawAreas(g);
        drawRivers(g);
        drawDistrict(g);
        drawRoads(g);
        drawRail(g);
        List<Rectangle2D> placed = new ArrayList<>();
        drawDistrictLabel(g, placed);
        drawPlaceLabels(g, placed, "neighbourhood");

        Map<Long, int[]> demand = demandByEdge();
        drawLanes(g, demand);
        drawRoute(g);
        drawSelection(g);
        drawStreetNames(g, placed);
        drawPlaceLabels(g, placed, "water");
        drawLandmarks(g, placed);
        drawDepot(g);
        drawHazards(g);
        drawPlows(g);
        drawScaleAndNorth(g);
        g.setClip(keep);

        drawTitle(g, demand);
        drawLegend(g, legend);
        g.dispose();
    }

    private Path2D path(List<double[]> pts, boolean close) {
        Path2D.Double path = new Path2D.Double();
        for (int i = 0; i < pts.size(); i++) {
            Point2D q = at(pts.get(i)[0], pts.get(i)[1]);
            if (i == 0) {
                path.moveTo(q.getX(), q.getY());
            } else {
                path.lineTo(q.getX(), q.getY());
            }
        }
        if (close) {
            path.closePath();
        }
        return path;
    }

    private void drawAreas(Graphics2D g) {
        for (Basemap.Area a : basemap.areas()) {
            if (a.ring().size() < 3) {
                continue;
            }
            g.setColor(switch (a.kind()) {
                case "park" -> c.park();
                case "water" -> c.water();
                default -> c.grounds();
            });
            g.fill(path(a.ring(), true));
        }
    }

    private void drawRivers(Graphics2D g) {
        for (Basemap.Line l : basemap.lines()) {
            if (!"river".equals(l.kind())) {
                continue;
            }
            float w = (float) Math.max(3, l.widthM() * pxPerM());
            g.setColor(c.water());
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path(l.points(), false));
        }
        // islands and parks over the water stay visible
        for (Basemap.Area a : basemap.areas()) {
            if ("park".equals(a.kind()) && a.name() != null && a.name().contains("Island")) {
                g.setColor(c.park());
                g.fill(path(a.ring(), true));
            }
        }
    }

    /** Faint outline of the service district. */
    private void drawDistrict(Graphics2D g) {
        if (basemap.isEmpty()) {
            return;
        }
        Point2D a = at(minX / cosLat, maxY);
        Point2D b = at(maxX / cosLat, minY);
        double pad = Math.max(10, 45 * pxPerM());
        RoundRectangle2D r = new RoundRectangle2D.Double(a.getX() - pad, a.getY() - pad, b.getX() - a.getX() + 2 * pad,
                b.getY() - a.getY() + 2 * pad, 18, 18);
        g.setColor(Theme.alpha(c.district(), p.dark() ? 0.08 : 0.05));
        g.fill(r);
        g.setColor(Theme.alpha(c.district(), 0.55));
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{7, 5}, 0));
        g.draw(r);
        districtBox = r;
    }

    private RoundRectangle2D districtBox;

    private void drawDistrictLabel(Graphics2D g, List<Rectangle2D> placed) {
        if (districtBox == null || basemap.isEmpty()) {
            return;
        }
        g.setFont(Theme.font(Font.BOLD, 10.5f));
        double x = districtBox.getX() + 8;
        double y = districtBox.getY() - 5;
        haloText(g, "PLOWING DISTRICT", x, y, Theme.alpha(c.district(), 0.95), 0.95, false);
        placed.add(new Rectangle2D.Double(x - 3, y - 12, g.getFontMetrics().stringWidth("PLOWING DISTRICT") + 6, 16));
    }

    private void drawRoads(Graphics2D g) {
        // basemap roads and network roads together, casings first, minor classes below major ones
        record Stroke2(Shape shape, String cls) {
        }
        List<Stroke2> all = new ArrayList<>();
        for (Basemap.Line l : basemap.lines()) {
            if (StreetInfo.ROAD_CLASSES.contains(l.kind())) {
                all.add(new Stroke2(path(l.points(), false), l.kind()));
            }
        }
        for (Road r : roads) {
            all.add(new Stroke2(centre(r.a()), r.roadClass()));
        }
        all.sort(Comparator.comparingInt(s -> classRank(s.cls())));
        for (int pass = 0; pass < 2; pass++) {
            for (int rank = 0; rank <= 3; rank++) {
                for (Stroke2 s : all) {
                    if (classRank(s.cls()) != rank) {
                        continue;
                    }
                    double w = roadWidth(s.cls());
                    if (pass == 0) {
                        g.setColor(caseColor(s.cls()));
                        g.setStroke(new BasicStroke((float) (w + 2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    } else {
                        g.setColor(fillColor(s.cls()));
                        g.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    }
                    g.draw(s.shape());
                }
            }
        }
        // one-way chevrons
        for (Road r : roads) {
            if (r.b() != null) {
                continue;
            }
            Line2D l = centre(r.a());
            double len = l.getP1().distance(l.getP2());
            double w = roadWidth(r.roadClass());
            int n = (int) Math.max(1, Math.floor(len / Math.max(60, w * 6)));
            for (int i = 0; i < n; i++) {
                chevron(g, l, (i + 0.5) / n, caseColor(r.roadClass()), Math.max(2.5, w * 0.32));
            }
        }
    }

    private Color fillColor(String cls) {
        return switch (cls) {
            case "highway" -> c.highway();
            case "arterial" -> c.arterial();
            case "collector" -> c.collector();
            default -> c.local();
        };
    }

    private Color caseColor(String cls) {
        return switch (cls) {
            case "highway" -> c.highwayCase();
            case "arterial" -> c.arterialCase();
            case "collector" -> c.collectorCase();
            default -> c.localCase();
        };
    }

    private void drawRail(Graphics2D g) {
        for (Basemap.Line l : basemap.lines()) {
            if (!"rail".equals(l.kind())) {
                continue;
            }
            Path2D path = path(l.points(), false);
            g.setColor(c.rail());
            g.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(path);
            g.setColor(c.railDash());
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{7, 7}, 0));
            g.draw(path);
        }
    }

    /** Lane state of every network edge: snow-covered, plowed or blocked. */
    private void drawLanes(Graphics2D g, Map<Long, int[]> demand) {
        Set<Long> blocked = world.blockedEdges();
        for (Road r : roads) {
            for (DirectedEdge e : r.b() == null ? List.of(r.a()) : List.of(r.a(), r.b())) {
                Line2D l = lane(e);
                double lw = laneWidth(e);
                hits.add(new Hit(l, e, Math.max(5, lw)));
                if (blocked.contains(e.edgeId())) {
                    g.setColor(p.critical());
                    g.setStroke(new BasicStroke((float) Math.max(2.5, lw), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND,
                            1, new float[]{6, 4}, 0));
                    g.draw(l);
                    continue;
                }
                int[] d = demand.get(e.edgeId());
                if (d == null || d[0] == 0) {
                    continue;
                }
                g.setColor(d[1] == d[0] ? p.good() : snowShade(world.depthCm(e.edgeId())));
                g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(l);
                texture(g, l, d[1] == d[0], lw);
            }
        }
        for (Long id : blocked) {
            DirectedEdge e = network.edge(id);
            if (e != null) {
                cross(g, mid(lane(e)), p.critical());
            }
        }
    }

    /**
     * High contrast only: a texture on top of the lane colour so status does not depend on colour
     * (print, colour-vision deficiency): white dots on plowed lanes, dark dashes on snow-covered ones.
     */
    private void texture(Graphics2D g, Line2D l, boolean plowed, double lw) {
        if (!p.highContrast()) {
            return;
        }
        float w = (float) Math.max(1.2, lw * 0.32);
        if (plowed) {
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{0.1f, w * 3.2f}, 0));
        } else {
            g.setColor(new Color(0x1a1a1a));
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{w * 2.5f, w * 2.5f}, 0));
        }
        g.draw(l);
    }

    /** Depth above which a lane is drawn in the deepest snow shade. */
    private static final double DEEP_CM = 8.0;

    /** Sequential single-hue snow shade: pale for a thin layer, deep for heavy snow. */
    private Color snowShade(double depthCm) {
        double t = Math.max(0, Math.min(1, depthCm / DEEP_CM));
        Color thin = p.dark() ? new Color(0x51657c) : new Color(0xc6daee);
        Color deep = p.dark() ? new Color(0xb9d4f2) : new Color(0x3d6290);
        return Theme.mix(thin, deep, Math.sqrt(t));
    }

    private void drawRoute(Graphics2D g) {
        if (selected == null) {
            return;
        }
        for (RouteStep s : selected.steps()) {
            DirectedEdge e = network.edge(s.edgeId());
            if (e == null) {
                continue;
            }
            Line2D l = lane(e);
            double lw = Math.max(3, laneWidth(e) * 0.9);
            if (s.mode() == StepMode.SERVICE) {
                g.setColor(p.surface());
                g.setStroke(new BasicStroke((float) lw + 2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(l);
                g.setColor(p.ask());
                g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(l);
                chevron(g, l, 0.5, p.surface(), Math.max(2.5, lw * 0.55));
            } else {
                g.setColor(p.ask());
                g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{6, 5}, 0));
                g.draw(l);
            }
        }
    }

    private void drawSelection(Graphics2D g) {
        if (selectedEdge == null || network.edge(selectedEdge) == null) {
            return;
        }
        DirectedEdge e = network.edge(selectedEdge);
        Road r = roadOf.get(e.edgeId());
        Line2D l = centre(e);
        double w = roadWidth(r.roadClass()) + 7;
        g.setColor(Theme.alpha(p.ink(), 0.75));
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{4, 3}, 0));
        Shape outline = new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(l);
        g.draw(outline);
        chevron(g, lane(e), 0.5, p.ink(), Math.max(3.5, laneWidth(e) * 0.7));
    }

    // ---- labels -------------------------------------------------------------------------------

    private void drawStreetNames(Graphics2D g, List<Rectangle2D> placed) {
        Font f = Theme.font(Font.PLAIN, 10.5f);
        Font bold = Theme.font(Font.BOLD, 10.5f);
        // network streets first (they matter most), then context roads
        for (int i = 0; i < networkNameRuns.size(); i++) {
            labelAlong(g, placed, networkNameRuns.get(i), abbreviate(networkRunNames.get(i)), f, 1.0);
        }
        List<Basemap.Line> context = new ArrayList<>(basemap.lines());
        context.sort(Comparator.comparingInt((Basemap.Line l) -> -classRank(l.kind())));
        for (Basemap.Line l : context) {
            if (l.name() == null) {
                continue;
            }
            if (StreetInfo.ROAD_CLASSES.contains(l.kind())) {
                labelAlong(g, placed, l.points(), abbreviate(l.name()), classRank(l.kind()) >= 2 ? bold : f, 0.8);
                if (l.ref() != null && !l.ref().isEmpty()) {
                    shield(g, placed, l);
                }
            }
        }
    }

    /** Repeats a label along a polyline where a straight piece is long enough to hold it. */
    private void labelAlong(Graphics2D g, List<Rectangle2D> placed, List<double[]> pts, String text, Font f,
                            double alpha) {
        if (text == null || pts.size() < 2) {
            return;
        }
        FontRenderContext frc = g.getFontRenderContext();
        TextLayout tl = new TextLayout(text, f, frc);
        double tw = tl.getAdvance();
        List<Point2D> scr = new ArrayList<>();
        for (double[] q : pts) {
            scr.add(at(q[0], q[1]));
        }
        // merge collinear pieces into straight runs
        List<Point2D[]> runs = new ArrayList<>();
        Point2D start = scr.get(0);
        for (int i = 1; i < scr.size(); i++) {
            Point2D a = scr.get(i - 1);
            Point2D b = scr.get(i);
            boolean last = i == scr.size() - 1;
            boolean bend = !last && Math.abs(angle(a, b) - angle(b, scr.get(i + 1))) > 0.12;
            if (last || bend) {
                runs.add(new Point2D[]{start, b});
                start = b;
            }
        }
        double spacing = 380;
        for (Point2D[] run : runs) {
            double len = run[0].distance(run[1]);
            if (len < tw + 24) {
                continue;
            }
            int n = (int) Math.max(1, Math.floor(len / spacing));
            for (int k = 0; k < n; k++) {
                double t = (k + 0.5) / n;
                double x = run[0].getX() + (run[1].getX() - run[0].getX()) * t;
                double y = run[0].getY() + (run[1].getY() - run[0].getY()) * t;
                if (x < -50 || y < -50 || x > getWidth() + 50 || y > getHeight()) {
                    continue;
                }
                double ang = angle(run[0], run[1]);
                if (ang > Math.PI / 2) {
                    ang -= Math.PI;
                } else if (ang < -Math.PI / 2) {
                    ang += Math.PI;
                }
                AffineTransform at = AffineTransform.getTranslateInstance(x, y);
                at.rotate(ang);
                at.translate(-tw / 2, tl.getAscent() / 2 - 1.5);
                Shape outline = tl.getOutline(at);
                Rectangle2D box = outline.getBounds2D();
                Rectangle2D grown = new Rectangle2D.Double(box.getX() - 4, box.getY() - 4, box.getWidth() + 8,
                        box.getHeight() + 8);
                if (placed.stream().anyMatch(grown::intersects)) {
                    continue;
                }
                placed.add(grown);
                g.setColor(Theme.alpha(c.land(), 0.95 * alpha));
                g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(outline);
                g.setColor(Theme.alpha(c.labelInk(), alpha));
                g.fill(outline);
            }
        }
    }

    private static double angle(Point2D a, Point2D b) {
        return Math.atan2(b.getY() - a.getY(), b.getX() - a.getX());
    }

    /** Highway number badge near the middle of the line. */
    private void shield(Graphics2D g, List<Rectangle2D> placed, Basemap.Line l) {
        List<double[]> pts = l.points();
        for (int i = pts.size() / 2; i < pts.size(); i++) {
            Point2D q = at(pts.get(i)[0], pts.get(i)[1]);
            if (q.getX() < 20 || q.getY() < TOP || q.getX() > getWidth() - 20 || q.getY() > getHeight() - legendH - 20) {
                continue;
            }
            g.setFont(Theme.font(Font.BOLD, 10f));
            FontMetrics fm = g.getFontMetrics();
            double w = fm.stringWidth(l.ref()) + 10;
            RoundRectangle2D r = new RoundRectangle2D.Double(q.getX() - w / 2, q.getY() - 8, w, 16, 6, 6);
            if (placed.stream().anyMatch(r::intersects)) {
                continue;
            }
            placed.add(r.getBounds2D());
            g.setColor(Color.WHITE);
            g.fill(r);
            g.setColor(new Color(0x2b2b2b));
            g.setStroke(new BasicStroke(1.4f));
            g.draw(r);
            g.drawString(l.ref(), (float) (q.getX() - fm.stringWidth(l.ref()) / 2.0), (float) (q.getY() + 4));
            return;
        }
    }

    private void drawPlaceLabels(Graphics2D g, List<Rectangle2D> placed, String kind) {
        for (Basemap.Label l : basemap.labels()) {
            if (!kind.equals(l.kind())) {
                continue;
            }
            Point2D q = at(l.lon(), l.lat());
            boolean hood = kind.equals("neighbourhood");
            Font f = hood ? Theme.font(Font.BOLD, 11f) : Theme.font(Font.ITALIC, 11f);
            String text = hood ? spaced(l.text()) : l.text();
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            Rectangle2D box = new Rectangle2D.Double(q.getX() - fm.stringWidth(text) / 2.0 - 3, q.getY() - fm.getAscent(),
                    fm.stringWidth(text) + 6, fm.getHeight());
            if (placed.stream().anyMatch(box::intersects)) {
                continue;
            }
            placed.add(box);
            haloText(g, text, q.getX() - fm.stringWidth(text) / 2.0, q.getY(), hood ? c.hoodInk() : c.waterInk(),
                    hood ? 0.0 : 0.95, hood);
        }
    }

    private static String spaced(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) {
            b.append(ch).append(ch == ' ' ? "  " : " ");
        }
        return b.toString().trim();
    }

    private void drawLandmarks(Graphics2D g, List<Rectangle2D> placed) {
        for (Basemap.Label l : basemap.labels()) {
            if (!"landmark".equals(l.kind())) {
                continue;
            }
            Point2D q = at(l.lon(), l.lat());
            g.setFont(Theme.font(Font.ITALIC, 10.5f));
            FontMetrics fm = g.getFontMetrics();
            Rectangle2D box = new Rectangle2D.Double(q.getX() - 5, q.getY() - fm.getAscent() - 2,
                    fm.stringWidth(l.text()) + 16, fm.getHeight() + 4);
            if (placed.stream().anyMatch(box::intersects)) {
                // the marker still shows where it is
                landmarkDot(g, q, l.text());
                continue;
            }
            placed.add(box);
            landmarkDot(g, q, l.text());
            haloText(g, l.text(), q.getX() + 7, q.getY() + 4, c.parkInk(), 0.95, false);
        }
    }

    private void landmarkDot(Graphics2D g, Point2D q, String name) {
        boolean tower = name.contains("Tower");
        g.setColor(p.surface());
        g.fill(new Ellipse2D.Double(q.getX() - 4.5, q.getY() - 4.5, 9, 9));
        g.setColor(tower ? p.ink() : c.parkInk());
        g.fill(new Ellipse2D.Double(q.getX() - 3, q.getY() - 3, 6, 6));
    }

    private void haloText(Graphics2D g, String text, double x, double y, Color ink, double haloAlpha, boolean soft) {
        TextLayout tl = new TextLayout(text, g.getFont(), g.getFontRenderContext());
        Shape outline = tl.getOutline(AffineTransform.getTranslateInstance(x, y));
        g.setColor(Theme.alpha(c.land(), soft ? 0.75 : Math.max(haloAlpha, 0.85)));
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(outline);
        g.setColor(ink);
        g.fill(outline);
    }

    // ---- agents on the map ----------------------------------------------------------------------

    private void drawDepot(Graphics2D g) {
        if (network.depot() == null) {
            return;
        }
        Point2D d = at(network.node(network.depot().nodeId()));
        depotMark(g, d.getX(), d.getY(), 20);
        label(g, "Roads depot", d.getX() + 14, d.getY() - 12, p.ink(), true);
    }

    /** Depot marker: a dark rounded tile with a home glyph. */
    private void depotMark(Graphics2D g, double cx, double cy, double s) {
        g.setColor(p.surface());
        g.fill(new RoundRectangle2D.Double(cx - s / 2 - 2, cy - s / 2 - 2, s + 4, s + 4, s * 0.5, s * 0.5));
        g.setColor(p.ink());
        g.fill(new RoundRectangle2D.Double(cx - s / 2, cy - s / 2, s, s, s * 0.42, s * 0.42));
        Icons.paint(g, Icons.Glyph.HOME, cx - s * 0.32, cy - s * 0.34, s * 0.64, p.surface(), 2.4);
    }

    /**
     * Where each Plow is drawn: on its lane at {@code offsetM} while driving an edge, otherwise
     * fanned out in a short row below-right of the node it stands on.
     */
    private Map<Long, Point2D> plowPositions() {
        Map<Long, Point2D> pos = new HashMap<>();
        Map<Long, Integer> atNode = new HashMap<>();
        List<PlowState> ordered = new ArrayList<>(world.plowStates().values());
        ordered.sort(Comparator.comparingLong(PlowState::plowId));
        for (PlowState ps : ordered) {
            if (ps.currentEdgeId() != null && network.edge(ps.currentEdgeId()) != null) {
                DirectedEdge e = network.edge(ps.currentEdgeId());
                Line2D l = lane(e);
                double f = Math.max(0, Math.min(1, ps.offsetM() / Math.max(1e-9, e.lengthM())));
                pos.put(ps.plowId(), new Point2D.Double(l.getX1() + (l.getX2() - l.getX1()) * f,
                        l.getY1() + (l.getY2() - l.getY1()) * f));
            } else if (ps.currentNodeId() != null) {
                int i = atNode.merge(ps.currentNodeId(), 1, Integer::sum) - 1;
                Point2D base = at(network.node(ps.currentNodeId()));
                pos.put(ps.plowId(), new Point2D.Double(base.getX() + PLOW_DX + i * PLOW_STEP, base.getY() + PLOW_DY));
            }
        }
        return pos;
    }

    private void drawPlows(Graphics2D g) {
        Map<Long, PlowState> states = world.plowStates();
        Map<Long, Point2D> pos = plowPositions();
        for (Map.Entry<Long, Point2D> e : pos.entrySet()) {
            PlowState ps = states.get(e.getKey());
            double x = e.getValue().getX();
            double y = e.getValue().getY();
            boolean failed = ps.status() == PlowStatus.FAILED;
            boolean idle = ps.status() == PlowStatus.IDLE || ps.status() == PlowStatus.LEFT;
            if (selectedPlow != null && selectedPlow == ps.plowId()) {
                g.setColor(Theme.alpha(p.ink(), 0.8));
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{4, 3}, 0));
                g.draw(new Ellipse2D.Double(x - PLOW_SIZE / 2 - 5, y - PLOW_SIZE / 2 - 5, PLOW_SIZE + 10, PLOW_SIZE + 10));
            }
            AgentAvatar.paint(g, SnowVocabulary.plowName(ps.plowId()), x, y, PLOW_SIZE,
                    failed ? AgentAvatar.Activity.FAILED : idle ? AgentAvatar.Activity.IDLE : AgentAvatar.Activity.ACTIVE, 0);
            if (ps.status() == PlowStatus.RETURNING) {
                label(g, "↩ returning", x - PLOW_SIZE / 2, y + PLOW_SIZE / 2 + 14, p.ink2(), false);
            }
            if (failed) {
                label(g, "✕ plow-" + ps.plowId() + " failed", x - PLOW_SIZE / 2, y + PLOW_SIZE / 2 + 14,
                        p.critical(), true);
            }
        }
    }

    /** Hazards from the shared register: icon + status label, never colour alone. */
    private void drawHazards(Graphics2D g) {
        Map<Long, Integer> perEdge = new HashMap<>();
        for (HazardBoard.Entry h : world.hazards().all()) {
            DirectedEdge e = network.edge(h.edgeId());
            if (e == null) {
                continue;
            }
            int i = perEdge.merge(h.edgeId(), 1, Integer::sum) - 1;
            Point2D m = hazardAnchor(e, i);
            hazardIcon(g, h.status(), h.category(), m.getX(), m.getY(), 16);
            if (h.status() != HazardStatus.DISMISSED) {
                String text = h.category().name().toLowerCase(Locale.ROOT).replace('_', ' ') + " · " + statusWord(h.status());
                label(g, text, m.getX() + 11, m.getY() + 4, h.status() == HazardStatus.RESOLVED ? p.ink2() : p.ink(), false);
            }
        }
    }

    private Point2D hazardAnchor(DirectedEdge e, int i) {
        Point2D m = mid(lane(e));
        double up = m.getY() - 16 < TOP + 20 ? 18 : -16;
        return new Point2D.Double(m.getX() + 12 + i * 20, m.getY() + up);
    }

    private static String statusWord(HazardStatus s) {
        return switch (s) {
            case NEW -> "under review";
            case VERIFIED -> "verified";
            case DISMISSED -> "dismissed";
            case RESOLVED -> "resolved";
        };
    }

    private void hazardIcon(Graphics2D g, HazardStatus status, HazardCategory category, double cx, double cy, double d) {
        Color col = switch (status) {
            case NEW -> p.warning();
            case VERIFIED -> p.critical();
            case RESOLVED -> p.good();
            case DISMISSED -> p.axis();
        };
        g.setColor(p.surface());
        g.fill(new Ellipse2D.Double(cx - d / 2 - 2, cy - d / 2 - 2, d + 4, d + 4));
        g.setColor(col);
        g.fill(new Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
        Icons.Glyph glyph = switch (status) {
            case NEW -> Icons.Glyph.HELP;
            case RESOLVED -> Icons.Glyph.CHECKMARK;
            case DISMISSED -> Icons.Glyph.MINUS;
            case VERIFIED -> category == HazardCategory.ICE ? Icons.Glyph.SNOW : Icons.Glyph.X;
        };
        double gs = status == HazardStatus.NEW ? d * 0.86 : d * 0.66;
        Icons.paint(g, glyph, cx - gs / 2, cy - gs / 2, gs, Color.WHITE, status == HazardStatus.NEW ? 2.2 : 2.8);
    }

    // ---- chrome: title, scale bar, legend -------------------------------------------------------

    private void drawTitle(Graphics2D g, Map<Long, int[]> demand) {
        int total = demand.values().stream().mapToInt(d -> d[0]).sum();
        int done = demand.values().stream().mapToInt(d -> d[1]).sum();
        g.setColor(Theme.alpha(p.surface(), 0.92));
        g.fillRect(0, 0, getWidth(), TOP - 6);
        String left = network.name() + "  ·  " + network.edges().size() + " directed streets, "
                + network.requiredEdgeCount() + " plowed"
                + (total > 0 ? "  ·  " + done + " / " + total + " passes done" : "  ·  no snow event yet");
        label(g, left, MARGIN, 16, p.ink2(), false);
        int leftW = g.getFontMetrics().stringWidth(left);
        g.setFont(Theme.font(Font.PLAIN, 11.5f));
        for (String hint : new String[]{
                "click: select · right-click: operator actions · wheel: zoom · drag: pan · double-click: reset",
                "right-click: operator actions · wheel: zoom · drag: pan", "right-click: operator actions"}) {
            int w = g.getFontMetrics().stringWidth(hint);
            if (MARGIN + leftW + 24 + w < getWidth() - MARGIN) {
                label(g, hint, getWidth() - MARGIN - w, 16, p.ink2(), false);
                break;
            }
        }
        if (selected != null) {
            long passes = selected.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count();
            String right = String.format("%s  ·  class %d  ·  %d passes  ·  %.1f km  ·  %.0f kg salt",
                    selected.packageId(), selected.priority(), passes, selected.distanceM() / 1000.0,
                    selected.saltRequiredKg());
            label(g, "Route: " + right, MARGIN, 33, p.ink(), true);
        }
    }

    private void drawScaleAndNorth(Graphics2D g) {
        double ppm = pxPerM();
        double[] nice = {50, 100, 200, 250, 500, 1000, 2000, 5000};
        double metres = nice[0];
        for (double n : nice) {
            if (n * ppm <= 140) {
                metres = n;
            }
        }
        double len = metres * ppm;
        double x = getWidth() - MARGIN - len - 34;
        double y = getHeight() - legendH - 16;
        g.setColor(Theme.alpha(p.surface(), 0.85));
        g.fill(new RoundRectangle2D.Double(x - 8, y - 18, len + 50, 28, 8, 8));
        g.setColor(p.ink());
        g.setStroke(new BasicStroke(2f));
        g.draw(new Line2D.Double(x, y, x + len, y));
        g.draw(new Line2D.Double(x, y - 4, x, y + 3));
        g.draw(new Line2D.Double(x + len, y - 4, x + len, y + 3));
        g.setFont(Theme.font(Font.PLAIN, 10.5f));
        String t = metres >= 1000 ? (int) (metres / 1000) + " km" : (int) metres + " m";
        g.drawString(t, (float) (x + len / 2 - g.getFontMetrics().stringWidth(t) / 2.0), (float) (y - 6));
        // north arrow
        double nx = x + len + 22;
        Path2D arrow = new Path2D.Double();
        arrow.moveTo(nx, y - 14);
        arrow.lineTo(nx + 6, y + 4);
        arrow.lineTo(nx, y);
        arrow.lineTo(nx - 6, y + 4);
        arrow.closePath();
        g.fill(arrow);
        g.setFont(Theme.font(Font.BOLD, 9f));
        g.drawString("N", (float) nx - 3, (float) (y - 15));
    }

    private interface Swatch {
        void paint(Graphics2D g, int x, int y);
    }

    private record Item(int w, Swatch swatch, String text) {
    }

    private List<Item> legendItems() {
        List<Item> l = new ArrayList<>();
        for (String[] r : new String[][]{{"highway", "Highway / trail"}, {"arterial", "Arterial · class 1"},
                {"collector", "Collector · class 2"}, {"local", "Local · class 3"}}) {
            l.add(new Item(26, (g, x, y) -> {
                g.setColor(caseColor(r[0]));
                g.setStroke(round(9));
                g.draw(new Line2D.Double(x + 4, y, x + 22, y));
                g.setColor(fillColor(r[0]));
                g.setStroke(round(6.5f));
                g.draw(new Line2D.Double(x + 4, y, x + 22, y));
            }, r[1]));
        }
        l.add(new Item(26, (g, x, y) -> line(g, x, y, new BasicStroke(3.2f), c.rail()), "Railway"));
        l.add(new Item(22, (g, x, y) -> {
            g.setColor(c.water());
            g.fill(new RoundRectangle2D.Double(x, y - 5, 22, 10, 4, 4));
        }, "River"));
        l.add(new Item(22, (g, x, y) -> {
            g.setColor(c.park());
            g.fill(new RoundRectangle2D.Double(x, y - 5, 22, 10, 4, 4));
        }, "Park"));
        l.add(null); // line break
        l.add(new Item(54, (g, x, y) -> {
            for (int i = 0; i < 6; i++) {
                g.setColor(snowShade(DEEP_CM * i / 5.0));
                g.setStroke(new BasicStroke(5, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(x + i * 9, y, x + i * 9 + 9, y));
            }
            texture(g, new Line2D.Double(x, y, x + 54, y), false, 5);
        }, "Snow-covered lane, 0 → 8 cm (pass outstanding)"));
        l.add(new Item(26, (g, x, y) -> {
            line(g, x, y, round(5), p.good());
            texture(g, new Line2D.Double(x, y, x + 26, y), true, 5);
        }, "\u2713 Plowed"));
        l.add(new Item(26, (g, x, y) -> line(g, x, y, new BasicStroke(4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1,
                new float[]{6, 4}, 0), p.critical()), "\u2715 Blocked"));
        l.add(new Item(26, (g, x, y) -> line(g, x, y, round(4.5f), p.ask()), "Selected route: plowing"));
        l.add(new Item(26, (g, x, y) -> line(g, x, y, new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                1, new float[]{6, 5}, 0), p.ask()), "deadhead"));
        l.add(null);
        l.add(new Item(14, (g, x, y) -> depotMark(g, x + 7, y, 14), "Depot"));
        l.add(new Item(18, (g, x, y) -> AgentAvatar.paint(g, "plow-", x + 9, y, 18, AgentAvatar.Activity.ACTIVE, 0), "Plow"));
        l.add(new Item(18, (g, x, y) -> AgentAvatar.paint(g, "plow-", x + 9, y, 18, AgentAvatar.Activity.FAILED, 0),
                "Failed plow"));
        l.add(new Item(16, (g, x, y) -> hazardIcon(g, HazardStatus.NEW, HazardCategory.ICE, x + 8, y, 14),
                "Hazard under review"));
        l.add(new Item(16, (g, x, y) -> hazardIcon(g, HazardStatus.VERIFIED, HazardCategory.ICE, x + 8, y, 14),
                "Verified (\u2744 ice: extra class-1 pass, \u2715 blocked)"));
        l.add(new Item(16, (g, x, y) -> hazardIcon(g, HazardStatus.RESOLVED, HazardCategory.ICE, x + 8, y, 14), "Resolved"));
        return l;
    }

    private void line(Graphics2D g, int x, int y, Stroke st, Color col) {
        g.setStroke(st);
        g.setColor(col);
        g.draw(new Line2D.Double(x, y, x + 26, y));
    }

    /** Legend items wrapped into rows that fit the width (a null item starts a new group). */
    private List<List<Item>> legendRows(Graphics2D g) {
        g.setFont(Theme.font(Font.PLAIN, 11f));
        FontMetrics fm = g.getFontMetrics();
        int avail = Math.max(200, getWidth() - 2 * MARGIN);
        List<List<Item>> rows = new ArrayList<>();
        List<Item> row = new ArrayList<>();
        int used = 0;
        for (Item it : legendItems()) {
            if (it == null) {
                if (!row.isEmpty()) {
                    rows.add(row);
                }
                row = new ArrayList<>();
                used = 0;
                continue;
            }
            int w = it.w() + 6 + fm.stringWidth(it.text()) + 16;
            if (used + w > avail && !row.isEmpty()) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0;
            }
            row.add(it);
            used += w;
        }
        if (!row.isEmpty()) {
            rows.add(row);
        }
        return rows;
    }

    private void drawLegend(Graphics2D g, List<List<Item>> rows) {
        int y0 = getHeight() - legendH;
        g.setColor(p.surface());
        g.fillRect(0, y0, getWidth(), legendH);
        g.setColor(p.hairline());
        g.setStroke(new BasicStroke(1));
        g.drawLine(MARGIN, y0, getWidth() - MARGIN, y0);
        int y = y0 + 15;
        for (List<Item> row : rows) {
            int x = MARGIN;
            for (Item it : row) {
                it.swatch().paint(g, x, y);
                x = legendText(g, x + it.w() + 6, y, it.text());
            }
            y += 20;
        }
    }

    private int legendText(Graphics2D g, int x, int y, String text) {
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.setColor(p.ink2());
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, x, y + fm.getAscent() / 2 - 1);
        return x + fm.stringWidth(text) + 16;
    }

    private void label(Graphics2D g, String text, double x, double y, Color col, boolean bold) {
        g.setFont(Theme.font(bold ? Font.BOLD : Font.PLAIN, 12f));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(p.halo());
        g.fill(new RoundRectangle2D.Double(x - 3, y - fm.getAscent() - 1, fm.stringWidth(text) + 6, fm.getHeight() + 1, 6, 6));
        g.setColor(col);
        g.drawString(text, (float) x, (float) y);
    }

    private static void chevron(Graphics2D g, Line2D l, double at, Color col, double size) {
        double dx = l.getX2() - l.getX1();
        double dy = l.getY2() - l.getY1();
        double len = Math.hypot(dx, dy);
        if (len < 12) {
            return;
        }
        double ux = dx / len;
        double uy = dy / len;
        double px = l.getX1() + dx * at;
        double py = l.getY1() + dy * at;
        Path2D.Double path = new Path2D.Double();
        path.moveTo(px - ux * size - uy * size, py - uy * size + ux * size);
        path.lineTo(px + ux * size * 0.6, py + uy * size * 0.6);
        path.lineTo(px - ux * size + uy * size, py - uy * size - ux * size);
        g.setColor(col);
        g.setStroke(new BasicStroke((float) Math.max(1.4, size * 0.45), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
    }

    private void cross(Graphics2D g, Point2D q, Color col) {
        g.setColor(p.surface());
        g.fill(new Ellipse2D.Double(q.getX() - 7, q.getY() - 7, 14, 14));
        g.setColor(col);
        g.setStroke(round(2.5f));
        g.draw(new Line2D.Double(q.getX() - 4, q.getY() - 4, q.getX() + 4, q.getY() + 4));
        g.draw(new Line2D.Double(q.getX() - 4, q.getY() + 4, q.getX() + 4, q.getY() - 4));
    }

    private static Point2D mid(Line2D l) {
        return new Point2D.Double((l.getX1() + l.getX2()) / 2, (l.getY1() + l.getY2()) / 2);
    }

    private static BasicStroke round(float w) {
        return new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private Map<Long, int[]> demandByEdge() {
        Map<Long, int[]> m = new HashMap<>();
        Set<String> done = world.ledger().receipts().keySet();
        for (ServiceDemand d : world.ledger().all()) {
            int[] n = m.computeIfAbsent(d.edgeId(), k -> new int[2]);
            n[0]++;
            if (done.contains(d.demandId())) {
                n[1]++;
            }
        }
        return m;
    }

    // ---- hit testing and tooltips ---------------------------------------------------------------

    private Long plowAt(Point pt) {
        Map<Long, Point2D> pos = plowPositions();
        for (Map.Entry<Long, Point2D> e : pos.entrySet()) {
            if (e.getValue().distance(pt) <= PLOW_SIZE / 2) {
                return e.getKey();
            }
        }
        return null;
    }

    private DirectedEdge edgeAt(Point pt) {
        Hit best = null;
        double bestD = Double.MAX_VALUE;
        for (Hit h : hits) {
            double d = h.line().ptSegDist(pt.getX(), pt.getY());
            if (d < h.tolerance() && d < bestD) {
                bestD = d;
                best = h;
            }
        }
        return best == null ? null : best.edge();
    }

    @Override
    public String getToolTipText(MouseEvent ev) {
        p = Theme.p();
        c = p.dark() ? DARK : LIGHT;
        Long plow = plowAt(ev.getPoint());
        if (plow != null) {
            PlowState ps = world.plowStates().get(plow);
            String where = ps.currentEdgeId() != null && network.edge(ps.currentEdgeId()) != null
                    ? String.format("on %s, %.0f m in", describe(network.edge(ps.currentEdgeId())), ps.offsetM())
                    : "at node " + ps.currentNodeId();
            return String.format("<html><b>plow-%d</b> · %s<br>%s<br>salt %.0f kg<br><i>right-click for operator "
                    + "actions</i></html>", ps.plowId(), ps.status(), where, ps.saltKg());
        }
        Map<Long, Integer> perEdge = new HashMap<>();
        for (HazardBoard.Entry h : world.hazards().all()) {
            DirectedEdge he = network.edge(h.edgeId());
            if (he == null) {
                continue;
            }
            int i = perEdge.merge(h.edgeId(), 1, Integer::sum) - 1;
            if (hazardAnchor(he, i).distance(ev.getPoint()) <= 9) {
                return String.format("<html><b>%s</b> · %s on %s<br>%s · confidence %.2f · evidence rev %d "
                                + "(%d observation(s))<br>%s%s</html>", h.hazardId(), h.category(), describe(he),
                        h.severity(), h.confidence(), h.revision(), h.observations(), statusWord(h.status()),
                        h.lastDecision() == null ? "" : "<br>" + h.lastDecision());
            }
        }
        DirectedEdge e = edgeAt(ev.getPoint());
        if (e == null) {
            return null;
        }
        int[] d = demandByEdge().getOrDefault(e.edgeId(), new int[2]);
        boolean inRoute = selected != null && selected.steps().stream().anyMatch(s -> s.edgeId() == e.edgeId());
        Road r = roadOf.get(e.edgeId());
        return String.format("<html><b>%s</b><br>edge %d · %s%s · %s · class %d · %.0f m<br>"
                        + "%d pass(es) per snowfall · %.0f kg salt per pass<br>passes: %d done of %d · snow %.1f cm%s%s"
                        + "<br><i>right-click for operator actions</i></html>",
                describe(e), e.edgeId(), r == null ? "local" : r.roadClass(), r != null && r.b() != null ? ", two-way"
                        : ", one-way", direction(e), e.basePriority(), e.lengthM(), e.basePasses(), e.saltKgPerPass(),
                d[1], d[0], world.depthCm(e.edgeId()), world.blockedEdges().contains(e.edgeId()) ? "<br><b>✕ blocked</b>" : "",
                inRoute ? "<br>on " + selected.packageId() : "");
    }

    private String direction(DirectedEdge e) {
        Node a = network.node(e.fromNodeId());
        Node b = network.node(e.toNodeId());
        double dx = (b.longitude() - a.longitude()) * cosLat;
        double dy = b.latitude() - a.latitude();
        if (Math.abs(dx) > Math.abs(dy)) {
            return dx > 0 ? "eastbound" : "westbound";
        }
        return dy > 0 ? "northbound" : "southbound";
    }

    /** Zoom, pan, select and context menus. */
    private final class Mouse extends MouseAdapter {
        private Point last;
        private Point pressed;

        @Override
        public void mousePressed(MouseEvent e) {
            last = e.getPoint();
            pressed = e.getPoint();
            if (e.isPopupTrigger()) {
                click(e, true);
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (e.isPopupTrigger()) {
                click(e, true);
            } else if (pressed != null && pressed.distance(e.getPoint()) < 4 && SwingUtilities.isLeftMouseButton(e)
                    && e.getClickCount() == 1) {
                click(e, false);
            }
            pressed = null;
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (last != null && SwingUtilities.isLeftMouseButton(e)) {
                panX += e.getX() - last.x;
                panY += e.getY() - last.y;
                last = e.getPoint();
                repaint();
            }
        }

        @Override
        public void mouseClicked(MouseEvent e) {
            if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                zoom = 1;
                panX = 0;
                panY = 0;
                repaint();
            }
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            double z = Math.max(0.3, Math.min(14, zoom * Math.pow(1.15, -e.getPreciseWheelRotation())));
            fit();
            panX = e.getX() - (e.getX() - offX) * (z / zoom) - (offX - panX);
            panY = e.getY() - (e.getY() - offY) * (z / zoom) - (offY - panY);
            zoom = z;
            repaint();
        }

        private void click(MouseEvent e, boolean popup) {
            if (listener == null || e.getY() > getHeight() - legendH) {
                return;
            }
            Long plow = plowAt(e.getPoint());
            if (plow != null) {
                setSelectedPlow(plow);
                listener.plowClicked(plow, e, popup);
                return;
            }
            DirectedEdge edge = edgeAt(e.getPoint());
            if (edge != null) {
                setSelectedEdge(edge.edgeId());
                listener.streetClicked(edge, e, popup);
                return;
            }
            if (!popup) {
                setSelectedEdge(null);
                listener.cleared();
            }
        }
    }
}
