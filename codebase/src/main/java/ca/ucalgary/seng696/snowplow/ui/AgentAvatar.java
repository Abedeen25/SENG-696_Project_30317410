package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Vector avatars for the five agent types, drawn with Java2D so they stay sharp at any size and
 * need no image assets. Identity is carried by the pictogram and the name label, never by the
 * tint alone.
 *
 * <ul>
 *   <li>Orchestrator: a hub coordinating four satellites</li>
 *   <li>Route Planner: a map pin over a dashed route</li>
 *   <li>Hazard Monitor: a radar sweep</li>
 *   <li>Weather: a cloud with a snowflake</li>
 *   <li>Plow: a truck with a plow blade (and its number)</li>
 *   <li>Operator: a person with a headset (the human at the GUI)</li>
 * </ul>
 */
public final class AgentAvatar {

    /** Agent type, derived from the local name. */
    public enum Kind {
        ORCHESTRATOR("Orchestrator", 0x2f6fd0, 0xdbe8fb, 0x1d3a66),
        PLANNER("Route Planner", 0x7a4fd6, 0xe9e1fb, 0x3b2a6b),
        MONITOR("Hazard Monitor", 0xd9822b, 0xfbe9d6, 0x6b3d12),
        WEATHER("Weather", 0x1f9fb5, 0xd7f1f5, 0x0f4f5a),
        PLOW("Plow", 0x3d4752, 0xe3e6ea, 0x2a3138),
        OPERATOR("Operator (you)", 0x2c8a5a, 0xdcf1e5, 0x173f2b);

        final String label;
        final Color glyph;
        final Color tintLight;
        final Color tintDark;

        Kind(String label, int glyph, int tintLight, int tintDark) {
            this.label = label;
            this.glyph = new Color(glyph);
            this.tintLight = new Color(tintLight);
            this.tintDark = new Color(tintDark);
        }

        public String label() {
            return label;
        }

        public static Kind of(String agentLocalName) {
            if (agentLocalName.startsWith(SnowVocabulary.PLOW_PREFIX)) {
                return PLOW;
            }
            return switch (agentLocalName) {
                case SnowVocabulary.AGENT_ORCHESTRATOR -> ORCHESTRATOR;
                case SnowVocabulary.AGENT_PLANNER -> PLANNER;
                case SnowVocabulary.AGENT_HAZARD_MONITOR -> MONITOR;
                case SnowVocabulary.AGENT_OPERATOR -> OPERATOR;
                default -> WEATHER;
            };
        }
    }

    /** Coarse activity used for the status ring. */
    public enum Activity { ACTIVE, IDLE, FAILED }

    private AgentAvatar() {
    }

    /** Classifies an agent's published state text. */
    public static Activity activity(String state) {
        if (state == null) {
            return Activity.IDLE;
        }
        if (state.startsWith("Failed")) {
            return Activity.FAILED;
        }
        if (state.startsWith("Idle") || state.startsWith("Waiting") || state.startsWith("Scenario ended")
                || state.startsWith("Starting") || state.startsWith("Terminated") || state.startsWith("Closed")
                || state.startsWith("Monitoring") || state.startsWith("Left") || state.startsWith("Incomplete")) {
            return Activity.IDLE;
        }
        return Activity.ACTIVE;
    }

    /** First segment of a state text ("Allocating · event-01 · …" -> "Allocating"). */
    public static String shortState(String state) {
        if (state == null || state.isBlank()) {
            return "Starting";
        }
        int i = state.indexOf(" · ");
        return i < 0 ? state : state.substring(0, i);
    }

    /** Plow number from "plow-3", or null for other agents. */
    public static String badge(String agentLocalName) {
        return agentLocalName.startsWith(SnowVocabulary.PLOW_PREFIX)
                ? agentLocalName.substring(SnowVocabulary.PLOW_PREFIX.length()) : null;
    }

    /**
     * Paints the avatar centred at (cx, cy) with diameter {@code d}: tinted disc, pictogram,
     * status ring (blue active, grey idle, red failed with a ✕ badge) and an optional number badge.
     *
     * @param pulse 0..1 extra glow while the agent is sending or receiving
     */
    public static void paint(Graphics2D g0, String agent, double cx, double cy, double d, Activity activity,
                             double pulse) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        Theme.Palette p = Theme.p();
        Kind kind = Kind.of(agent);
        double r = d / 2;

        Color ring = switch (activity) {
            case ACTIVE -> p.ask();
            case FAILED -> p.critical();
            case IDLE -> p.axis();
        };
        if (pulse > 0) {
            double gr = r + 4 + 6 * pulse;
            g.setColor(Theme.alpha(ring, 0.35 * pulse));
            g.fill(new Ellipse2D.Double(cx - gr, cy - gr, 2 * gr, 2 * gr));
        }
        // ring
        double ringW = Math.max(2.0, d / 18);
        g.setColor(ring);
        g.fill(new Ellipse2D.Double(cx - r, cy - r, d, d));
        // tinted disc
        double ir = r - ringW - 1;
        g.setColor(p.dark() ? kind.tintDark : kind.tintLight);
        g.fill(new Ellipse2D.Double(cx - ir, cy - ir, 2 * ir, 2 * ir));

        // pictogram in a unit box scaled to the inner disc
        AffineTransform keep = g.getTransform();
        double s = ir * 1.25;
        g.translate(cx - s / 2, cy - s / 2);
        g.scale(s / 100.0, s / 100.0);
        Color ink = p.dark() ? Theme.mix(kind.glyph, Color.WHITE, 0.45) : kind.glyph;
        switch (kind) {
            case ORCHESTRATOR -> hub(g, ink);
            case PLANNER -> pin(g, ink);
            case MONITOR -> radar(g, ink);
            case WEATHER -> snowCloud(g, ink);
            case PLOW -> plowTruck(g, ink);
            case OPERATOR -> person(g, ink);
        }
        g.setTransform(keep);

        String number = badge(agent);
        if (number != null && d >= 22) {
            badge(g, number, cx + r * 0.68, cy - r * 0.68, Math.max(14, d * 0.34), p.ink(), p.surface());
        }
        if (activity == Activity.FAILED) {
            badge(g, "✕", cx + r * 0.68, cy + r * 0.68, Math.max(14, d * 0.34), p.critical(), Color.WHITE);
        }
        g.dispose();
    }

    private static void badge(Graphics2D g, String text, double cx, double cy, double d, Color fill, Color fg) {
        Theme.Palette p = Theme.p();
        g.setColor(p.surface());
        g.fill(new Ellipse2D.Double(cx - d / 2 - 1.5, cy - d / 2 - 1.5, d + 3, d + 3));
        g.setColor(fill);
        g.fill(new Ellipse2D.Double(cx - d / 2, cy - d / 2, d, d));
        g.setColor(fg);
        g.setFont(Theme.font(Font.BOLD, (float) (d * 0.62)));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, (float) (cx - fm.stringWidth(text) / 2.0), (float) (cy + fm.getAscent() * 0.36));
    }

    // ---- pictograms on a 100 x 100 box -------------------------------------------------------

    private static BasicStroke stroke(double w) {
        return new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private static void hub(Graphics2D g, Color c) {
        g.setColor(c);
        g.setStroke(stroke(6));
        double[][] sat = {{20, 22}, {80, 22}, {20, 78}, {80, 78}};
        for (double[] s : sat) {
            g.draw(new Line2D.Double(50, 50, s[0], s[1]));
        }
        for (double[] s : sat) {
            g.fill(new Ellipse2D.Double(s[0] - 10, s[1] - 10, 20, 20));
        }
        g.fill(new Ellipse2D.Double(32, 32, 36, 36));
        g.setColor(Theme.p().dark() ? Kind.ORCHESTRATOR.tintDark : Kind.ORCHESTRATOR.tintLight);
        g.fill(new Ellipse2D.Double(42, 42, 16, 16));
    }

    private static void pin(Graphics2D g, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{2, 10}, 0));
        Path2D route = new Path2D.Double();
        route.moveTo(12, 88);
        route.curveTo(30, 70, 40, 92, 58, 80);
        g.draw(route);
        Path2D pin = new Path2D.Double();
        pin.moveTo(62, 86);
        pin.curveTo(50, 64, 40, 54, 40, 38);
        pin.curveTo(40, 22, 50, 12, 62, 12);
        pin.curveTo(74, 12, 84, 22, 84, 38);
        pin.curveTo(84, 54, 74, 64, 62, 86);
        pin.closePath();
        g.fill(pin);
        g.setColor(Theme.p().dark() ? Kind.PLANNER.tintDark : Kind.PLANNER.tintLight);
        g.fill(new Ellipse2D.Double(53, 29, 18, 18));
    }

    private static void radar(Graphics2D g, Color c) {
        g.setColor(c);
        g.setStroke(stroke(5));
        g.draw(new Ellipse2D.Double(12, 12, 76, 76));
        g.draw(new Ellipse2D.Double(30, 30, 40, 40));
        g.setColor(Theme.alpha(c, 0.35));
        g.fill(new Arc2D.Double(12, 12, 76, 76, 20, 70, Arc2D.PIE));
        g.setColor(c);
        g.setStroke(stroke(6));
        g.draw(new Line2D.Double(50, 50, 50 + 38 * Math.cos(Math.toRadians(20)), 50 - 38 * Math.sin(Math.toRadians(20))));
        g.fill(new Ellipse2D.Double(44, 44, 12, 12));
        g.fill(new Ellipse2D.Double(64, 26, 10, 10)); // a contact
    }

    private static void snowCloud(Graphics2D g, Color c) {
        g.setColor(c);
        Path2D cloud = new Path2D.Double();
        cloud.moveTo(22, 58);
        cloud.curveTo(8, 58, 8, 36, 24, 36);
        cloud.curveTo(26, 20, 48, 14, 58, 28);
        cloud.curveTo(72, 20, 90, 30, 84, 46);
        cloud.curveTo(96, 50, 92, 58, 80, 58);
        cloud.closePath();
        g.fill(cloud);
        g.setStroke(stroke(4.5));
        double cx = 50;
        double cy = 77;
        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(90 + i * 60);
            double dx = 14 * Math.cos(a);
            double dy = 14 * Math.sin(a);
            g.draw(new Line2D.Double(cx - dx, cy - dy, cx + dx, cy + dy));
        }
    }

    private static void plowTruck(Graphics2D g, Color c) {
        g.setColor(c);
        // body and cab
        g.fill(new RoundRectangle2D.Double(30, 40, 52, 28, 8, 8));
        g.fill(new RoundRectangle2D.Double(58, 24, 26, 22, 8, 8));
        g.setColor(Theme.p().dark() ? Kind.PLOW.tintDark : Kind.PLOW.tintLight);
        g.fill(new RoundRectangle2D.Double(64, 29, 14, 10, 4, 4)); // window
        g.setColor(c);
        // blade
        Path2D blade = new Path2D.Double();
        blade.moveTo(6, 38);
        blade.lineTo(22, 44);
        blade.lineTo(22, 74);
        blade.lineTo(4, 80);
        blade.closePath();
        g.fill(blade);
        g.setStroke(stroke(5));
        g.draw(new Line2D.Double(22, 58, 32, 58));
        // wheels
        g.fill(new Ellipse2D.Double(36, 62, 18, 18));
        g.fill(new Ellipse2D.Double(64, 62, 18, 18));
        g.setColor(Theme.p().dark() ? Kind.PLOW.tintDark : Kind.PLOW.tintLight);
        g.fill(new Ellipse2D.Double(42, 68, 6, 6));
        g.fill(new Ellipse2D.Double(70, 68, 6, 6));
        // warning light
        g.setColor(new Color(0xfbb315));
        g.fill(new RoundRectangle2D.Double(66, 16, 10, 8, 4, 4));
    }

    private static void person(Graphics2D g, Color c) {
        g.setColor(c);
        g.fill(new Ellipse2D.Double(34, 14, 32, 32)); // head
        Path2D body = new Path2D.Double();
        body.moveTo(16, 90);
        body.curveTo(16, 62, 30, 52, 50, 52);
        body.curveTo(70, 52, 84, 62, 84, 90);
        body.closePath();
        g.fill(body);
        g.setStroke(stroke(5));
        g.draw(new Arc2D.Double(28, 8, 44, 40, 0, 180, Arc2D.OPEN)); // headset band
        g.fill(new RoundRectangle2D.Double(23, 24, 10, 16, 5, 5));
        g.fill(new RoundRectangle2D.Double(67, 24, 10, 16, 5, 5));
        g.draw(new Line2D.Double(72, 40, 62, 46)); // microphone
    }
}
