package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Agent avatars in the style of app icons: a rounded square with a soft gradient in the agent
 * type's colour and a white line glyph from {@link Icons}. A small dot at the lower right shows
 * the activity (green working, grey idle, red ✕ failed) and Plows carry their number at the upper
 * right. Identity is carried by the glyph and the name label, never by the colour alone.
 *
 * <ul>
 *   <li>Orchestrator: a hub with four satellites (indigo)</li>
 *   <li>Route Planner: a map pin (violet)</li>
 *   <li>Hazard Monitor: a radar (amber)</li>
 *   <li>Weather: a snow cloud (sky blue)</li>
 *   <li>Plow: a snowplow truck (slate)</li>
 *   <li>Operator: a headset — you (emerald)</li>
 * </ul>
 */
public final class AgentAvatar {

    /** Agent type, derived from the local name. */
    public enum Kind {
        ORCHESTRATOR("Orchestrator", Icons.Glyph.HUB, 0x4f46e5, 0x6d73f5),
        PLANNER("Route Planner", Icons.Glyph.PIN, 0x8b3fe0, 0xa868f0),
        MONITOR("Hazard Monitor", Icons.Glyph.RADAR, 0xd97706, 0xf2a13a),
        WEATHER("Weather", Icons.Glyph.CLOUD_SNOW, 0x0284c7, 0x38b2ea),
        PLOW("Plow", Icons.Glyph.PLOW, 0x334155, 0x5b6b82),
        OPERATOR("Operator (you)", Icons.Glyph.HEADSET, 0x059669, 0x2fc08f);

        final String label;
        final Icons.Glyph glyph;
        final Color base;
        final Color light;

        Kind(String label, Icons.Glyph glyph, int base, int light) {
            this.label = label;
            this.glyph = glyph;
            this.base = new Color(base);
            this.light = new Color(light);
        }

        public String label() {
            return label;
        }

        /** The type's colour (for accents that go with the avatar). */
        public Color color() {
            return base;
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

    /** Coarse activity used for the status dot. */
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
        if (!agentLocalName.startsWith(SnowVocabulary.PLOW_PREFIX)
                || agentLocalName.length() == SnowVocabulary.PLOW_PREFIX.length()) {
            return null; // "plow-" alone: a generic plow (legends) has no number
        }
        return agentLocalName.substring(SnowVocabulary.PLOW_PREFIX.length());
    }

    /** Colour of the activity dot. */
    static Color activityColor(Activity a) {
        Theme.Palette p = Theme.p();
        return switch (a) {
            case ACTIVE -> p.good();
            case FAILED -> p.critical();
            case IDLE -> p.axis();
        };
    }

    /**
     * Paints the avatar centred at (cx, cy) with size {@code d}: rounded gradient square, white
     * glyph, activity dot and an optional number badge.
     *
     * @param pulse 0..1 extra glow while the agent is sending or receiving
     */
    public static void paint(Graphics2D g0, String agent, double cx, double cy, double d, Activity activity,
                             double pulse) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Theme.Palette p = Theme.p();
        Kind kind = Kind.of(agent);
        double r = d / 2;
        double arc = d * 0.46;

        if (pulse > 0) {
            double gr = r + 3 + 6 * pulse;
            g.setColor(Theme.alpha(kind.light, 0.30 * pulse));
            g.fill(new RoundRectangle2D.Double(cx - gr, cy - gr, 2 * gr, 2 * gr, arc + 10, arc + 10));
        }
        // soft shadow, then a surface rim so the avatar stands out on maps and cards
        g.setColor(Theme.alpha(Color.BLACK, p.dark() ? 0.35 : 0.12));
        g.fill(new RoundRectangle2D.Double(cx - r, cy - r + Math.max(1, d / 24), d, d, arc, arc));
        double rim = Math.max(1.2, d / 26);
        g.setColor(p.surface());
        g.fill(new RoundRectangle2D.Double(cx - r - rim, cy - r - rim, d + 2 * rim, d + 2 * rim, arc + rim, arc + rim));
        Color top = activity == Activity.FAILED ? Theme.mix(kind.light, new Color(0x9aa3ad), 0.55) : kind.light;
        Color bottom = activity == Activity.FAILED ? Theme.mix(kind.base, new Color(0x6b7280), 0.55) : kind.base;
        g.setPaint(new GradientPaint((float) cx, (float) (cy - r), top, (float) cx, (float) (cy + r), bottom));
        RoundRectangle2D body = new RoundRectangle2D.Double(cx - r, cy - r, d, d, arc, arc);
        g.fill(body);
        // a faint highlight on the upper edge
        g.setColor(new Color(255, 255, 255, 40));
        g.setStroke(new BasicStroke((float) Math.max(1, d / 30)));
        g.draw(new RoundRectangle2D.Double(cx - r + 0.5, cy - r + 0.5, d - 1, d - 1, arc, arc));

        double gs = d * 0.58;
        Icons.paint(g, kind.glyph, cx - gs / 2, cy - gs / 2, gs, Color.WHITE, d >= 28 ? 1.9 : 2.3);

        // activity dot (lower right)
        double dot = Math.max(7, d * 0.28);
        double dx = cx + r - dot * 0.55;
        double dy = cy + r - dot * 0.55;
        g.setColor(p.surface());
        g.fill(new Ellipse2D.Double(dx - dot / 2 - 2, dy - dot / 2 - 2, dot + 4, dot + 4));
        g.setColor(activityColor(activity));
        g.fill(new Ellipse2D.Double(dx - dot / 2, dy - dot / 2, dot, dot));
        if (activity == Activity.FAILED && dot >= 9) {
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke((float) Math.max(1.3, dot / 7), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            double k = dot * 0.2;
            g.draw(new Line2D.Double(dx - k, dy - k, dx + k, dy + k));
            g.draw(new Line2D.Double(dx - k, dy + k, dx + k, dy - k));
        }

        String number = badge(agent);
        if (number != null && d >= 18) {
            g.setFont(Theme.font(Font.BOLD, (float) Math.max(9, d * 0.3)));
            FontMetrics fm = g.getFontMetrics();
            double bh = Math.max(13, d * 0.4);
            double bw = Math.max(bh, fm.stringWidth(number) + bh * 0.55);
            double bx = cx + r - bw * 0.6;
            double by = cy - r - bh * 0.4;
            g.setColor(p.surface());
            g.fill(new RoundRectangle2D.Double(bx - 2, by - 2, bw + 4, bh + 4, bh + 4, bh + 4));
            g.setColor(p.ink());
            g.fill(new RoundRectangle2D.Double(bx, by, bw, bh, bh, bh));
            g.setColor(p.surface());
            g.drawString(number, (float) (bx + (bw - fm.stringWidth(number)) / 2.0),
                    (float) (by + bh / 2 + fm.getAscent() * 0.36));
        }
        g.dispose();
    }

    /** The application mark: a snowflake on a blue gradient tile (window icon and title bar). */
    static void paintAppMark(Graphics2D g0, double x, double y, double d) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint((float) x, (float) y, new Color(0x60a5fa), (float) (x + d), (float) (y + d),
                new Color(0x1d4ed8)));
        g.fill(new RoundRectangle2D.Double(x, y, d, d, d * 0.46, d * 0.46));
        double gs = d * 0.62;
        Icons.paint(g, Icons.Glyph.SNOW, x + (d - gs) / 2, y + (d - gs) / 2, gs, Color.WHITE, 2.1);
        g.dispose();
    }

    /** Window icons at the usual sizes. */
    static java.util.List<java.awt.Image> appIcons() {
        java.util.List<java.awt.Image> list = new java.util.ArrayList<>();
        for (int s : new int[]{16, 24, 32, 48, 64, 128}) {
            BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            paintAppMark(g, 0, 0, s);
            g.dispose();
            list.add(img);
        }
        return list;
    }
}
