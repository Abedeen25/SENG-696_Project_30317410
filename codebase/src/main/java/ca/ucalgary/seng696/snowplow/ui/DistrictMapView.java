package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.environment.HazardBoard;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import javax.swing.JComponent;
import javax.swing.ToolTipManager;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Stroke;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Map of the district as the agents currently see it: directed streets by priority class,
 * the depot, Plow positions, serviced and blocked streets, and the route of the package
 * selected in the route-board table. Hover a street or a Plow for details.
 *
 * <p>Encoding: street class is ordinal, so it uses neutral ink steps (darker and thicker =
 * higher priority); the selected route is the single series colour; serviced / blocked /
 * failed use the reserved status colours and always come with a ✓ / ✕ mark and a legend
 * entry, never colour alone. Two-way streets are drawn as two offset lanes, one per
 * direction, so a one-way street is visibly a single lane with an arrow.</p>
 */
final class DistrictMapView extends JComponent {

    // Colour roles, refreshed from the current Theme before each paint.
    private Color SURFACE;
    private Color INK;
    private Color INK_2;
    private Color AXIS;
    private Color HAIRLINE;
    private Color ROUTE;
    private Color GOOD;
    private Color CRITICAL;
    private Color WARNING;

    private void colors() {
        Theme.Palette p = Theme.p();
        SURFACE = p.surface();
        INK = p.ink();
        INK_2 = p.ink2();
        AXIS = p.axis();
        HAIRLINE = p.hairline();
        ROUTE = p.ask();
        GOOD = p.good();
        CRITICAL = p.critical();
        WARNING = p.warning();
    }

    private static final int MARGIN = 28;
    private static final double PLOW_SIZE = 30;
    private static final double PLOW_DX = 22;
    private static final double PLOW_DY = 22;
    private static final double PLOW_STEP = 33;
    private static final int LEGEND_H = 66;
    private static final double LANE_OFFSET = 3.5;

    private final StreetNetwork network;
    private final World world;
    private final double cosLat;
    private final double minX;
    private final double maxX;
    private final double minY;
    private final double maxY;
    private final Set<Long> twoWay = new HashSet<>();
    private final List<Hit> hits = new ArrayList<>();
    private RoutePackage selected;

    private record Hit(Line2D line, DirectedEdge edge) {
    }

    DistrictMapView(StreetNetwork network, World world) {
        this.network = network;
        this.world = world;
        double lat0 = network.nodes().values().stream().mapToDouble(Node::latitude).average().orElse(0);
        cosLat = Math.cos(Math.toRadians(lat0));
        minX = network.nodes().values().stream().mapToDouble(n -> n.longitude() * cosLat).min().orElse(0);
        maxX = network.nodes().values().stream().mapToDouble(n -> n.longitude() * cosLat).max().orElse(1);
        minY = network.nodes().values().stream().mapToDouble(Node::latitude).min().orElse(0);
        maxY = network.nodes().values().stream().mapToDouble(Node::latitude).max().orElse(1);
        Set<String> pairs = new HashSet<>();
        network.edges().values().forEach(e -> pairs.add(e.fromNodeId() + ">" + e.toNodeId()));
        network.edges().values().stream()
                .filter(e -> pairs.contains(e.toNodeId() + ">" + e.fromNodeId()))
                .forEach(e -> twoWay.add(e.edgeId()));
        setPreferredSize(new Dimension(640, 420));
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        // Zoom with the wheel (about the cursor), pan by dragging, double-click to reset.
        java.awt.event.MouseAdapter nav = new java.awt.event.MouseAdapter() {
            private java.awt.Point last;

            @Override
            public void mousePressed(MouseEvent e) {
                last = e.getPoint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (last != null) {
                    panX += e.getX() - last.x;
                    panY += e.getY() - last.y;
                    last = e.getPoint();
                    repaint();
                }
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    zoom = 1;
                    panX = 0;
                    panY = 0;
                    repaint();
                }
            }

            @Override
            public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                double z = Math.max(1, Math.min(8, zoom * Math.pow(1.15, -e.getPreciseWheelRotation())));
                fit();
                // keep the point under the cursor in place
                panX = e.getX() - (e.getX() - offX) * (z / zoom) - (offX - panX);
                panY = e.getY() - (e.getY() - offY) * (z / zoom) - (offY - panY);
                zoom = z;
                repaint();
            }
        };
        addMouseListener(nav);
        addMouseMotionListener(nav);
        addMouseWheelListener(nav);
    }

    private double zoom = 1;
    private double panX;
    private double panY;

    void setSelectedPackage(RoutePackage p) {
        selected = p;
        repaint();
    }

    RoutePackage selectedPackage() {
        return selected;
    }

    // ---- projection ------------------------------------------------------------------------

    private double scale;
    private double offX;
    private double offY;

    private void fit() {
        double w = Math.max(1, getWidth() - 2 * MARGIN);
        double h = Math.max(1, getHeight() - 2 * MARGIN - LEGEND_H - 30 - PLOW_DY - PLOW_SIZE / 2);
        double spanX = Math.max(1e-9, maxX - minX);
        double spanY = Math.max(1e-9, maxY - minY);
        double base = Math.min(w / spanX, h / spanY);
        double cx = MARGIN + w / 2;
        double cy = MARGIN + 30 + h / 2;
        scale = base * zoom;
        offX = cx - spanX * scale / 2 + panX;
        offY = cy - spanY * scale / 2 + panY;
    }

    private Point2D at(Node n) {
        return new Point2D.Double(offX + (n.longitude() * cosLat - minX) * scale,
                offY + (maxY - n.latitude()) * scale);
    }

    /** Segment of a directed edge, shifted to its right-hand lane when the street is two-way. */
    private Line2D lane(DirectedEdge e) {
        Point2D a = at(network.node(e.fromNodeId()));
        Point2D b = at(network.node(e.toNodeId()));
        double dx = b.getX() - a.getX();
        double dy = b.getY() - a.getY();
        double len = Math.max(1e-9, Math.hypot(dx, dy));
        double shift = twoWay.contains(e.edgeId()) ? LANE_OFFSET : 0.0;
        double nx = -dy / len * shift;   // screen y grows downward: (-dy, dx) is the right-hand side
        double ny = dx / len * shift;
        double trim = Math.min(7, len / 4); // keep lane ends clear of the node dots
        double ux = dx / len * trim;
        double uy = dy / len * trim;
        return new Line2D.Double(a.getX() + nx + ux, a.getY() + ny + uy, b.getX() + nx - ux, b.getY() + ny - uy);
    }

    // ---- painting --------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics g0) {
        colors();
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(SURFACE);
        g.fillRect(0, 0, getWidth(), getHeight());
        fit();
        hits.clear();

        Map<Long, int[]> demand = demandByEdge();       // edgeId -> {total, done}
        Set<Long> blocked = world.blockedEdges();

        // Streets, lowest class first so arterials sit on top.
        List<DirectedEdge> edges = new ArrayList<>(network.edges().values());
        edges.sort((a, b) -> Integer.compare(b.basePriority(), a.basePriority()));
        for (DirectedEdge e : edges) {
            Line2D l = lane(e);
            hits.add(new Hit(l, e));
            g.setStroke(round(classWidth(e)));
            g.setColor(classColor(e));
            g.draw(l);
            arrow(g, l, 0.55, classColor(e), e.requiresService() ? 4.5 : 3.5);
        }

        // Serviced streets (all demand on the edge complete) and blocked streets.
        for (DirectedEdge e : edges) {
            int[] d = demand.get(e.edgeId());
            Line2D l = lane(e);
            if (d != null && d[0] > 0 && d[1] == d[0]) {
                g.setStroke(round(3));
                g.setColor(GOOD);
                g.draw(l);
            }
            if (blocked.contains(e.edgeId())) {
                g.setStroke(new BasicStroke(3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[]{5, 4}, 0));
                g.setColor(CRITICAL);
                g.draw(l);
                cross(g, mid(l), CRITICAL);
            }
        }

        // Selected package route on top.
        if (selected != null) {
            for (RouteStep s : selected.steps()) {
                DirectedEdge e = network.edge(s.edgeId());
                if (e == null) {
                    continue;
                }
                Line2D l = lane(e);
                if (s.mode() == StepMode.SERVICE) {
                    g.setStroke(round(5));
                    g.setColor(ROUTE);
                    g.draw(l);
                    arrow(g, l, 0.55, SURFACE, 3.5);
                } else {
                    g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1,
                            new float[]{6, 5}, 0));
                    g.setColor(ROUTE);
                    g.draw(l);
                }
            }
        }

        // Nodes and depot.
        g.setColor(AXIS);
        for (Node n : network.nodes().values()) {
            Point2D p = at(n);
            g.fill(new Ellipse2D.Double(p.getX() - 2.5, p.getY() - 2.5, 5, 5));
        }
        Point2D depot = at(network.node(network.depot().nodeId()));
        g.setColor(INK);
        g.fill(new Rectangle2D.Double(depot.getX() - 7, depot.getY() - 7, 14, 14));
        g.setColor(SURFACE);
        g.setStroke(new BasicStroke(2));
        g.draw(new Rectangle2D.Double(depot.getX() - 7, depot.getY() - 7, 14, 14));
        label(g, "Depot", depot.getX() + 10, depot.getY() - 9, INK, true);

        drawHazards(g);
        drawPlows(g);
        drawTitle(g, demand);
        drawLegend(g);
        g.dispose();
    }

    /**
     * Where each Plow is drawn: on its lane at {@code offsetM} while driving an edge, otherwise
     * fanned out in a short row below-right of the node it stands on.
     */
    private Map<Long, Point2D> plowPositions() {
        Map<Long, Point2D> pos = new HashMap<>();
        Map<Long, Integer> atNode = new HashMap<>();
        List<PlowState> ordered = new ArrayList<>(world.plowStates().values());
        ordered.sort(java.util.Comparator.comparingLong(PlowState::plowId));
        for (PlowState p : ordered) {
            if (p.currentEdgeId() != null && network.edge(p.currentEdgeId()) != null) {
                DirectedEdge e = network.edge(p.currentEdgeId());
                Line2D l = lane(e);
                double f = Math.max(0, Math.min(1, p.offsetM() / Math.max(1e-9, e.lengthM())));
                pos.put(p.plowId(), new Point2D.Double(l.getX1() + (l.getX2() - l.getX1()) * f,
                        l.getY1() + (l.getY2() - l.getY1()) * f));
            } else if (p.currentNodeId() != null) {
                int i = atNode.merge(p.currentNodeId(), 1, Integer::sum) - 1;
                Point2D base = at(network.node(p.currentNodeId()));
                pos.put(p.plowId(), new Point2D.Double(base.getX() + PLOW_DX + i * PLOW_STEP, base.getY() + PLOW_DY));
            }
        }
        return pos;
    }

    private void drawPlows(Graphics2D g) {
        Map<Long, PlowState> states = world.plowStates();
        Map<Long, Point2D> pos = plowPositions();
        for (Map.Entry<Long, Point2D> e : pos.entrySet()) {
            PlowState p = states.get(e.getKey());
            double x = e.getValue().getX();
            double y = e.getValue().getY();
            boolean failed = p.status() == PlowStatus.FAILED;
            boolean idle = p.status() == PlowStatus.IDLE || p.status() == PlowStatus.LEFT;
            AgentAvatar.paint(g, SnowVocabulary.plowName(p.plowId()), x, y, PLOW_SIZE,
                    failed ? AgentAvatar.Activity.FAILED : idle ? AgentAvatar.Activity.IDLE : AgentAvatar.Activity.ACTIVE, 0);
            if (p.status() == PlowStatus.RETURNING) {
                label(g, "↩ returning", x - PLOW_SIZE / 2, y + PLOW_SIZE / 2 + 14, INK_2, false);
            }
            if (failed) {
                label(g, "\u2715 plow-" + p.plowId() + " failed", x - PLOW_SIZE / 2, y + PLOW_SIZE / 2 + 14,
                        CRITICAL, true);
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
            Point2D m = mid(lane(e));
            double x = m.getX() + 12 + i * 20;
            double y = hazardY(m);
            hazardIcon(g, h, x, y, 16);
            if (h.status() != HazardStatus.DISMISSED) {
                String text = h.category().name().toLowerCase().replace('_', ' ') + " · " + statusWord(h.status());
                label(g, text, x + 11, y + 4, h.status() == HazardStatus.RESOLVED ? INK_2 : INK, false);
            }
        }
    }

    /** Above the lane, or below it near the top so the marker never covers the title. */
    private static double hazardY(Point2D m) {
        return m.getY() - 14 < 64 ? m.getY() + 16 : m.getY() - 14;
    }

    private static String statusWord(HazardStatus s) {
        return switch (s) {
            case NEW -> "under review";
            case VERIFIED -> "verified";
            case DISMISSED -> "dismissed";
            case RESOLVED -> "resolved";
        };
    }

    private void hazardIcon(Graphics2D g, HazardBoard.Entry h, double cx, double cy, double d) {
        Color c = switch (h.status()) {
            case NEW -> WARNING;
            case VERIFIED -> CRITICAL;
            case RESOLVED -> GOOD;
            case DISMISSED -> AXIS;
        };
        g.setColor(SURFACE);
        g.fill(new Ellipse2D.Double(cx - d / 2 - 2, cy - d / 2 - 2, d + 4, d + 4));
        g.setColor(c);
        g.fill(new Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
        String glyph = switch (h.status()) {
            case NEW -> "?";
            case RESOLVED -> "\u2713";
            case DISMISSED -> "\u2013";
            case VERIFIED -> h.category() == ca.ucalgary.seng696.snowplow.domain.HazardCategory.ICE ? "\u2744" : "\u2715";
        };
        g.setColor(SURFACE);
        g.setFont(Theme.font(Font.BOLD, 11f));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(glyph, (float) (cx - fm.stringWidth(glyph) / 2.0), (float) (cy + fm.getAscent() / 2.0 - 1.5));
    }

    private void drawTitle(Graphics2D g, Map<Long, int[]> demand) {
        int total = demand.values().stream().mapToInt(d -> d[0]).sum();
        int done = demand.values().stream().mapToInt(d -> d[1]).sum();
        String left = network.name() + "  ·  " + network.edges().size() + " directed streets, "
                + network.requiredEdgeCount() + " required"
                + (total > 0 ? "  ·  " + done + " / " + total + " passes done" : "");
        label(g, left, MARGIN, 18, INK_2, false);
        g.setFont(Theme.font(Font.PLAIN, 12f));
        String hint = "wheel: zoom · drag: pan · double-click: reset";
        label(g, hint, getWidth() - MARGIN - g.getFontMetrics().stringWidth(hint), 36, INK_2, false);
        if (selected != null) {
            long passes = selected.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count();
            String right = String.format("%s  ·  class %d  ·  %d passes  ·  %.1f km  ·  %.0f kg salt",
                    selected.packageId(), selected.priority(), passes, selected.distanceM() / 1000.0,
                    selected.saltRequiredKg());
            label(g, "Route: " + right, MARGIN, 36, INK, true);
        }
    }

    private void drawLegend(Graphics2D g) {
        int y = getHeight() - LEGEND_H + 8;
        g.setColor(HAIRLINE);
        g.setStroke(new BasicStroke(1));
        g.drawLine(MARGIN, y - 8, getWidth() - MARGIN, y - 8);
        int x = MARGIN;
        x = legendLine(g, x, y, round(4.5f), INK, "Class 1 street");
        x = legendLine(g, x, y, round(3f), INK_2, "Class 2 street");
        x = legendLine(g, x, y, round(1.5f), AXIS, "Class 3 street");
        x = legendLine(g, x, y, round(5), ROUTE, "Selected package: service");
        legendLine(g, x, y, new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1,
                new float[]{6, 5}, 0), ROUTE, "deadhead");
        int y2 = y + 20;
        x = MARGIN;
        x = legendLine(g, x, y2, round(3), GOOD, "✓ Serviced");
        x = legendLine(g, x, y2, new BasicStroke(3, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1,
                new float[]{5, 4}, 0), CRITICAL, "✕ Blocked");
        g.setColor(INK);
        g.fill(new Rectangle2D.Double(x, y2 - 6, 12, 12));
        x = legendText(g, x + 18, y2, "Depot");
        AgentAvatar.paint(g, "plow-1", x + 9, y2, 18, AgentAvatar.Activity.IDLE, 0);
        x = legendText(g, x + 24, y2, "Plow");
        AgentAvatar.paint(g, "plow-0", x + 9, y2, 18, AgentAvatar.Activity.FAILED, 0);
        x = legendText(g, x + 24, y2, "\u2715 Failed plow");
        HazardBoard.Entry sample = new HazardBoard.Entry("h", 0, ca.ucalgary.seng696.snowplow.domain.HazardCategory.ICE,
                null, 0, 0, HazardStatus.NEW, null, 0, 0, null);
        int y3 = y2 + 20;
        x = MARGIN;
        hazardIcon(g, sample, x + 8, y3, 14);
        x = legendText(g, x + 20, y3, "Hazard under review");
        hazardIcon(g, new HazardBoard.Entry("h", 0, ca.ucalgary.seng696.snowplow.domain.HazardCategory.ICE, null, 0, 0,
                HazardStatus.VERIFIED, null, 0, 0, null), x + 8, y3, 14);
        x = legendText(g, x + 20, y3, "Verified hazard (\u2744 ice: extra class-1 pass, \u2715 street blocked)");
        hazardIcon(g, new HazardBoard.Entry("h", 0, ca.ucalgary.seng696.snowplow.domain.HazardCategory.ICE, null, 0, 0,
                HazardStatus.RESOLVED, null, 0, 0, null), x + 8, y3, 14);
        x = legendText(g, x + 20, y3, "Resolved");

        legendText(g, x + 8, y2, "·  hover for details");
    }

    private int legendLine(Graphics2D g, int x, int y, Stroke s, Color c, String text) {
        g.setStroke(s);
        g.setColor(c);
        g.draw(new Line2D.Double(x, y, x + 26, y));
        return legendText(g, x + 32, y, text);
    }

    private int legendText(Graphics2D g, int x, int y, String text) {
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.setColor(INK_2);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, x, y + fm.getAscent() / 2 - 1);
        return x + fm.stringWidth(text) + 18;
    }

    private void label(Graphics2D g, String text, double x, double y, Color c, boolean bold) {
        g.setFont(Theme.font(bold ? Font.BOLD : Font.PLAIN, 12f));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Theme.p().halo()); // halo keeps text readable over streets
        g.fill(new Rectangle2D.Double(x - 2, y - fm.getAscent(), fm.stringWidth(text) + 4, fm.getHeight()));
        g.setColor(c);
        g.drawString(text, (float) x, (float) y);
    }

    private static void arrow(Graphics2D g, Line2D l, double at, Color c, double size) {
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
        Path2D.Double p = new Path2D.Double();
        p.moveTo(px + ux * size, py + uy * size);
        p.lineTo(px - ux * size - uy * size, py - uy * size + ux * size);
        p.lineTo(px - ux * size + uy * size, py - uy * size - ux * size);
        p.closePath();
        g.setColor(c);
        g.fill(p);
    }

    private void cross(Graphics2D g, Point2D p, Color c) {
        g.setColor(SURFACE);
        g.fill(new Ellipse2D.Double(p.getX() - 7, p.getY() - 7, 14, 14));
        g.setColor(c);
        g.setStroke(round(2.5f));
        g.draw(new Line2D.Double(p.getX() - 4, p.getY() - 4, p.getX() + 4, p.getY() + 4));
        g.draw(new Line2D.Double(p.getX() - 4, p.getY() + 4, p.getX() + 4, p.getY() - 4));
    }

    private static Point2D mid(Line2D l) {
        return new Point2D.Double((l.getX1() + l.getX2()) / 2, (l.getY1() + l.getY2()) / 2);
    }

    private static BasicStroke round(float w) {
        return new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private static float classWidth(DirectedEdge e) {
        return switch (e.basePriority()) {
            case 1 -> 4.5f;
            case 2 -> 3f;
            default -> 1.5f;
        };
    }

    private Color classColor(DirectedEdge e) {
        return switch (e.basePriority()) {
            case 1 -> INK;
            case 2 -> INK_2;
            default -> AXIS;
        };
    }

    private Map<Long, int[]> demandByEdge() {
        Map<Long, int[]> m = new HashMap<>();
        Set<String> done = world.ledger().receipts().keySet();
        for (ServiceDemand d : world.ledger().all()) {
            int[] c = m.computeIfAbsent(d.edgeId(), k -> new int[2]);
            c[0]++;
            if (done.contains(d.demandId())) {
                c[1]++;
            }
        }
        return m;
    }

    // ---- tooltips --------------------------------------------------------------------------

    @Override
    public String getToolTipText(MouseEvent ev) {
        colors();
        Map<Long, Point2D> pos = plowPositions();
        for (PlowState p : world.plowStates().values()) {
            Point2D c = pos.get(p.plowId());
            if (c != null && c.distance(ev.getX(), ev.getY()) <= PLOW_SIZE / 2) {
                String where = p.currentEdgeId() != null
                        ? String.format("on edge %d (%.0f m in)", p.currentEdgeId(), p.offsetM())
                        : "at node " + p.currentNodeId();
                return String.format("<html><b>plow-%d</b><br>%s %s<br>salt %.0f kg</html>", p.plowId(),
                        p.status(), where, p.saltKg());
            }
        }
        Map<Long, Integer> perEdge = new HashMap<>();
        for (HazardBoard.Entry h : world.hazards().all()) {
            DirectedEdge he = network.edge(h.edgeId());
            if (he == null) {
                continue;
            }
            int i = perEdge.merge(h.edgeId(), 1, Integer::sum) - 1;
            Point2D m = mid(lane(he));
            if (Math.hypot(ev.getX() - (m.getX() + 12 + i * 20), ev.getY() - hazardY(m)) <= 9) {
                return String.format("<html><b>%s</b> · %s on edge %d<br>%s · confidence %.2f · evidence rev %d "
                                + "(%d observation(s))<br>%s%s</html>", h.hazardId(), h.category(), h.edgeId(),
                        h.severity(), h.confidence(), h.revision(), h.observations(), statusWord(h.status()),
                        h.lastDecision() == null ? "" : "<br>" + h.lastDecision());
            }
        }
        Hit best = null;
        double bestD = 6.0;
        for (Hit h : hits) {
            double d = h.line().ptSegDist(ev.getX(), ev.getY());
            if (d < bestD) {
                bestD = d;
                best = h;
            }
        }
        if (best == null) {
            return null;
        }
        DirectedEdge e = best.edge();
        int[] d = demandByEdge().getOrDefault(e.edgeId(), new int[2]);
        boolean inRoute = selected != null && selected.steps().stream().anyMatch(s -> s.edgeId() == e.edgeId());
        return String.format("<html><b>edge %d</b> &nbsp;node %d → %d%s<br>class %d · %.0f m · "
                        + "%d required pass(es) · %.0f kg salt per pass<br>demand: %d done of %d%s%s</html>",
                e.edgeId(), e.fromNodeId(), e.toNodeId(), twoWay.contains(e.edgeId()) ? " (two-way)" : " (one-way)",
                e.basePriority(), e.lengthM(), e.basePasses(), e.saltKgPerPass(), d[1], d[0],
                world.blockedEdges().contains(e.edgeId()) ? "<br><b>blocked</b>" : "",
                inRoute ? "<br>on " + selected.packageId() : "");
    }
}
