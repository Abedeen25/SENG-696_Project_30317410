package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.QuadCurve2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live view of the agent society: avatars arranged like the acquaintance model (A2 Figure 2),
 * with the Orchestrator at the centre, Weather / Planner / Hazard Monitor above and the Plows
 * below. Every ACL message flies along its link as a dot; links thicken with traffic.
 *
 * <p>Colour carries only three meanings (the cap for a free layout): asking (request, CFP,
 * subscribe, propose) in series blue, answering (inform, agree, accept) in series aqua, and
 * refusals / failures in the reserved critical red, which also get a ✕ label.</p>
 */
final class AgentNetworkView extends JComponent {

    private static final long FLIGHT_NANOS = 750_000_000L;
    private static final long LABEL_NANOS = 1_800_000_000L;

    enum Tone { ASK, ANSWER, NEGATIVE }

    private record Flight(String from, String to, Tone tone, String label, long start) {
    }

    private final List<String> agents;
    private final Map<String, String> states = new HashMap<>();
    private final Map<String, Double> pulses = new HashMap<>();
    private final Map<String, Integer> linkCounts = new HashMap<>();
    private final Map<String, Long> linkLastUse = new HashMap<>();
    private final Map<String, Tone> linkLastTone = new HashMap<>();
    private final List<Flight> flights = new ArrayList<>();
    private final Map<String, Point2D> layout = new LinkedHashMap<>();
    private double nodeSize = 64;

    AgentNetworkView(List<String> agents) {
        this.agents = new ArrayList<>(agents);
        setPreferredSize(new Dimension(700, 480));
        setToolTipText("");
        addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                for (Map.Entry<String, Point2D> n : layout.entrySet()) {
                    if (n.getValue().distance(e.getPoint()) <= nodeSize / 2 && onSelect != null) {
                        onSelect.accept(n.getKey());
                        return;
                    }
                }
            }
        });
    }

    private java.util.function.Consumer<String> onSelect;

    /** Clicking an agent node selects that agent (shows its properties). */
    void onSelect(java.util.function.Consumer<String> c) {
        onSelect = c;
    }

    /** A Plow that joined during the run. */
    void addAgent(String agent) {
        if (!agents.contains(agent)) {
            agents.add(agent);
            repaint();
        }
    }

    void setState(String agent, String state) {
        states.put(agent, state);
        repaint();
    }

    /** Records a delivered message: starts a flight and counts the link. */
    void message(String from, String to, String performative, String summary, boolean routineWeather) {
        if (!agents.contains(from) || !agents.contains(to)) {
            return;
        }
        Tone tone = tone(performative);
        String label = routineWeather ? null : label(performative, summary);
        flights.add(new Flight(from, to, tone, label, System.nanoTime()));
        if (flights.size() > 200) {
            flights.remove(0);
        }
        String key = key(from, to);
        linkCounts.merge(key, 1, Integer::sum);
        linkLastUse.put(key, System.nanoTime());
        linkLastTone.put(key, tone);
        pulses.put(from, 1.0);
        repaint();
    }

    /** Advances animations; returns true while anything is still moving. */
    boolean animate() {
        long now = System.nanoTime();
        boolean busy = false;
        for (Iterator<Flight> it = flights.iterator(); it.hasNext(); ) {
            Flight f = it.next();
            long age = now - f.start();
            if (age >= FLIGHT_NANOS && !arrived.contains(f)) {
                arrived.add(f);
                pulses.merge(f.to(), 0.8, Math::max);
            }
            if (age > Math.max(FLIGHT_NANOS, f.label() == null ? 0 : LABEL_NANOS)) {
                it.remove();
                arrived.remove(f);
            } else {
                busy = true;
            }
        }
        for (Map.Entry<String, Double> e : pulses.entrySet()) {
            if (e.getValue() > 0) {
                e.setValue(Math.max(0, e.getValue() - 0.06));
                busy = true;
            }
        }
        for (long t : linkLastUse.values()) {
            if (now - t < 1_500_000_000L) {
                busy = true;
            }
        }
        if (busy) {
            repaint();
        }
        return busy;
    }

    private final java.util.Set<Flight> arrived = new java.util.HashSet<>();

    static Tone tone(String performative) {
        if (performative == null) {
            return Tone.ANSWER;
        }
        return switch (performative) {
            case "REQUEST", "CFP", "SUBSCRIBE", "PROPOSE", "QUERY-REF", "QUERY-IF" -> Tone.ASK;
            case "FAILURE", "REFUSE", "REJECT-PROPOSAL", "NOT-UNDERSTOOD", "CANCEL" -> Tone.NEGATIVE;
            default -> Tone.ANSWER;
        };
    }

    private static String label(String performative, String summary) {
        String kind = "";
        if (summary != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\(\\(?(?:action \\(agent-identifier[^)]*\\) \\()?([A-Z][A-Za-z]+)").matcher(summary);
            if (m.find()) {
                kind = " " + m.group(1);
            }
        }
        String p = performative == null ? "" : performative.toLowerCase();
        return (tone(performative) == Tone.NEGATIVE ? "✕ " : "") + p + kind;
    }

    private static String key(String a, String b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }

    // ---- layout ----------------------------------------------------------------------------

    private void computeLayout() {
        layout.clear();
        double w = getWidth();
        double h = getHeight() - 22 - legendRows() * LEGEND_ROW; // legend strip
        List<String> plows = agents.stream().filter(a -> a.startsWith(SnowVocabulary.PLOW_PREFIX)).toList();
        nodeSize = Math.max(40, Math.min(70, Math.min(w / Math.max(5, plows.size() + 2), h / 5.2)));
        layout.put(SnowVocabulary.AGENT_ORCHESTRATOR, new Point2D.Double(w * 0.5, h * 0.50));
        // Weather sits between its two subscribers; the Planner only talks to the Orchestrator.
        layout.put(SnowVocabulary.AGENT_WEATHER, new Point2D.Double(w * 0.5, h * 0.13));
        layout.put(SnowVocabulary.AGENT_PLANNER, new Point2D.Double(w * 0.16, h * 0.30));
        layout.put(SnowVocabulary.AGENT_HAZARD_MONITOR, new Point2D.Double(w * 0.84, h * 0.30));
        if (agents.contains(SnowVocabulary.AGENT_OPERATOR)) {
            layout.put(SnowVocabulary.AGENT_OPERATOR, new Point2D.Double(w * 0.12, h * 0.09));
        }
        int n = plows.size();
        for (int i = 0; i < n; i++) {
            double x = n == 1 ? w * 0.5 : w * (0.14 + 0.72 * i / (n - 1.0));
            layout.put(plows.get(i), new Point2D.Double(x, h * 0.84));
        }
    }

    /** Links of the acquaintance model (A2 Figure 2). */
    private List<String[]> links() {
        List<String[]> l = new ArrayList<>();
        String o = SnowVocabulary.AGENT_ORCHESTRATOR;
        String hm = SnowVocabulary.AGENT_HAZARD_MONITOR;
        l.add(new String[]{o, SnowVocabulary.AGENT_WEATHER});
        l.add(new String[]{o, SnowVocabulary.AGENT_PLANNER});
        l.add(new String[]{o, hm});
        l.add(new String[]{hm, SnowVocabulary.AGENT_WEATHER});
        if (agents.contains(SnowVocabulary.AGENT_OPERATOR)) {
            String op = SnowVocabulary.AGENT_OPERATOR; // directives to Plows fly without a drawn link
            l.add(new String[]{op, o});
            l.add(new String[]{op, SnowVocabulary.AGENT_WEATHER});
            l.add(new String[]{op, SnowVocabulary.AGENT_PLANNER});
        }
        for (String a : agents) {
            if (a.startsWith(SnowVocabulary.PLOW_PREFIX)) {
                l.add(new String[]{o, a});
                l.add(new String[]{a, hm});
            }
        }
        return l;
    }

    /** Plow-to-Monitor links bow outward so they do not run through the Orchestrator. */
    private Point2D control(String a, String b) {
        Point2D pa = layout.get(a);
        Point2D pb = layout.get(b);
        boolean plowMonitor = (a.startsWith(SnowVocabulary.PLOW_PREFIX) && b.equals(SnowVocabulary.AGENT_HAZARD_MONITOR))
                || (b.startsWith(SnowVocabulary.PLOW_PREFIX) && a.equals(SnowVocabulary.AGENT_HAZARD_MONITOR));
        double mx = (pa.getX() + pb.getX()) / 2;
        double my = (pa.getY() + pb.getY()) / 2;
        if (plowMonitor) {
            return new Point2D.Double(mx + getWidth() * 0.16, my);
        }
        return new Point2D.Double(mx, my);
    }

    private static Point2D along(Point2D a, Point2D c, Point2D b, double t) {
        double u = 1 - t;
        return new Point2D.Double(u * u * a.getX() + 2 * u * t * c.getX() + t * t * b.getX(),
                u * u * a.getY() + 2 * u * t * c.getY() + t * t * b.getY());
    }

    private Color color(Tone t) {
        Theme.Palette p = Theme.p();
        return switch (t) {
            case ASK -> p.ask();
            case ANSWER -> p.answer();
            case NEGATIVE -> p.critical();
        };
    }

    // ---- painting --------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Theme.Palette p = Theme.p();
        g.setColor(p.surface());
        g.fillRect(0, 0, getWidth(), getHeight());
        computeLayout();
        long now = System.nanoTime();

        // links
        for (String[] link : links()) {
            Point2D a = layout.get(link[0]);
            Point2D b = layout.get(link[1]);
            if (a == null || b == null) {
                continue;
            }
            String k = key(link[0], link[1]);
            int count = linkCounts.getOrDefault(k, 0);
            float width = (float) (1.2 + Math.min(5, Math.log(1 + count) / Math.log(2) * 0.7));
            long last = linkLastUse.getOrDefault(k, 0L);
            double fresh = last == 0 ? 0 : Math.max(0, 1 - (now - last) / 1.5e9);
            Color base = count == 0 ? Theme.alpha(p.axis(), 0.6) : p.axis();
            Color c = fresh > 0 ? Theme.mix(base, color(linkLastTone.get(k)), fresh) : base;
            g.setColor(c);
            g.setStroke(count == 0
                    ? new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{4, 5}, 0)
                    : new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Point2D ctrl = control(link[0], link[1]);
            g.draw(new QuadCurve2D.Double(a.getX(), a.getY(), ctrl.getX(), ctrl.getY(), b.getX(), b.getY()));
            if (count > 0) {
                Point2D m = along(a, ctrl, b, 0.5);
                String t = Integer.toString(count);
                g.setFont(Theme.font(Font.BOLD, 10f));
                FontMetrics fm = g.getFontMetrics();
                double tw = fm.stringWidth(t) + 10;
                g.setColor(p.surface());
                g.fill(new RoundRectangle2D.Double(m.getX() - tw / 2, m.getY() - 8, tw, 16, 16, 16));
                g.setColor(p.hairline());
                g.draw(new RoundRectangle2D.Double(m.getX() - tw / 2, m.getY() - 8, tw, 16, 16, 16));
                g.setColor(p.ink2());
                g.drawString(t, (float) (m.getX() - fm.stringWidth(t) / 2.0), (float) (m.getY() + 4));
            }
        }

        // flights; only the newest labelled flight on each link shows its label, so a cfp and
        // the refusal that answers it never print on top of each other
        Map<String, Flight> labelled = new HashMap<>();
        for (Flight f : flights) {
            if (f.label() != null && (now - f.start()) < LABEL_NANOS) {
                labelled.merge(key(f.from(), f.to()), f, (x, y) -> y.start() >= x.start() ? y : x);
            }
        }
        for (Flight f : new ArrayList<>(flights)) {
            Point2D a = layout.get(f.from());
            Point2D b = layout.get(f.to());
            if (a == null || b == null) {
                continue;
            }
            double t = Math.min(1, (now - f.start()) / (double) FLIGHT_NANOS);
            Point2D ctrl = control(f.from(), f.to());
            Color c = color(f.tone());
            if (t < 1) {
                for (int i = 4; i >= 1; i--) { // short trail
                    Point2D q = along(a, ctrl, b, Math.max(0, t - i * 0.035));
                    double r = 2 + (5 - i) * 0.6;
                    g.setColor(Theme.alpha(c, 0.12 * (5 - i)));
                    g.fill(new Ellipse2D.Double(q.getX() - r, q.getY() - r, 2 * r, 2 * r));
                }
                Point2D q = along(a, ctrl, b, t);
                g.setColor(p.surface());
                g.fill(new Ellipse2D.Double(q.getX() - 7, q.getY() - 7, 14, 14));
                g.setColor(c);
                g.fill(new Ellipse2D.Double(q.getX() - 5, q.getY() - 5, 10, 10));
            }
            if (f.label() != null && labelled.get(key(f.from(), f.to())) == f) {
                double age = (now - f.start()) / (double) LABEL_NANOS;
                if (age < 1) {
                    Point2D m = along(a, ctrl, b, Math.min(t, 0.5));
                    pill(g, f.label(), m.getX(), m.getY() - 18, c, 1 - Math.max(0, age - 0.6) / 0.4);
                }
            }
        }

        // agents
        for (Map.Entry<String, Point2D> e : layout.entrySet()) {
            String agent = e.getKey();
            Point2D pt = e.getValue();
            String state = states.getOrDefault(agent, "Starting");
            AgentAvatar.paint(g, agent, pt.getX(), pt.getY(), nodeSize, AgentAvatar.activity(state),
                    pulses.getOrDefault(agent, 0.0));
            Matcher work = PLOW_WORK.matcher(state);
            boolean working = agent.startsWith(SnowVocabulary.PLOW_PREFIX) && work.find();
            g.setFont(Theme.font(Font.BOLD, 12f));
            FontMetrics fm = g.getFontMetrics();
            double ty = pt.getY() + nodeSize / 2 + 16;
            halo(g, agent, pt.getX() - fm.stringWidth(agent) / 2.0, ty, p.ink());
            g.setFont(Theme.font(Font.PLAIN, 11f));
            fm = g.getFontMetrics();
            String s = AgentAvatar.shortState(state);
            if (working) {
                s = s + " " + work.group(1) + " · " + work.group(2) + "/" + work.group(3);
            }
            Color sc = switch (AgentAvatar.activity(state)) {
                case ACTIVE -> p.dark() ? p.good() : Theme.mix(p.good(), p.ink(), 0.25);
                case FAILED -> p.critical();
                case IDLE -> p.ink2();
            };
            if (AgentAvatar.activity(state) == AgentAvatar.Activity.FAILED) {
                s = "✕ " + s;
            }
            halo(g, s, pt.getX() - fm.stringWidth(s) / 2.0, ty + 15, sc);
            if (working) {
                progressBar(g, pt.getX(), ty + 24, Integer.parseInt(work.group(2)), Integer.parseInt(work.group(3)));
            }
        }

        legend(g);
        g.dispose();
    }

    /** "Driving · pkg-03 · 5/16 passes" → package, done, total. */
    private static final Pattern PLOW_WORK = Pattern.compile("(pkg-\\d+) · (\\d+)/(\\d+) passes");

    /** Slim bar under a working plow's label: passes done of its package. */
    private void progressBar(Graphics2D g, double cx, double y, int done, int total) {
        Theme.Palette p = Theme.p();
        double w = Math.max(40, nodeSize * 0.9);
        g.setColor(Theme.alpha(p.ink2(), p.dark() ? 0.25 : 0.15));
        g.fill(new RoundRectangle2D.Double(cx - w / 2, y, w, 4, 4, 4));
        if (total > 0 && done > 0) {
            g.setColor(p.good());
            g.fill(new RoundRectangle2D.Double(cx - w / 2, y, Math.max(4, w * done / total), 4, 4, 4));
        }
    }

    private void halo(Graphics2D g, String text, double x, double y, Color c) {
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Theme.p().halo());
        g.fill(new RoundRectangle2D.Double(x - 3, y - fm.getAscent() + 1, fm.stringWidth(text) + 6,
                fm.getAscent() + 3, 6, 6));
        g.setColor(c);
        g.drawString(text, (float) x, (float) y);
    }

    private void pill(Graphics2D g, String text, double cx, double cy, Color c, double opacity) {
        Theme.Palette p = Theme.p();
        g.setFont(Theme.font(Font.BOLD, 11f));
        FontMetrics fm = g.getFontMetrics();
        double w = fm.stringWidth(text) + 16;
        RoundRectangle2D r = new RoundRectangle2D.Double(cx - w / 2, cy - 10, w, 20, 20, 20);
        g.setColor(Theme.alpha(p.surface(), 0.95 * opacity));
        g.fill(r);
        g.setColor(Theme.alpha(c, opacity));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(r);
        g.setColor(Theme.alpha(p.ink(), opacity));
        g.drawString(text, (float) (cx - fm.stringWidth(text) / 2.0), (float) (cy + 4));
    }

    private static final String[] LEGEND = {
            "asking (request, cfp, propose, subscribe)", "answering (inform, agree, accept)",
            "\u2715 refuse / reject / failure", "bar under a plow = passes done", "number on link = messages"};
    private static final int LEGEND_ROW = 18;

    /** Legend rows needed at the current width (items wrap instead of being clipped). */
    private int legendRows() {
        FontMetrics fm = getFontMetrics(Theme.font(Font.PLAIN, 11.5f));
        int rows = 1;
        int x = 16;
        for (String item : LEGEND) {
            int w = 17 + fm.stringWidth(item) + 20;
            if (x + w > getWidth() - 8 && x > 16) {
                rows++;
                x = 16;
            }
            x += w;
        }
        return rows;
    }

    private void legend(Graphics2D g) {
        Theme.Palette p = Theme.p();
        g.setFont(Theme.font(Font.PLAIN, 11.5f));
        FontMetrics fm = g.getFontMetrics();
        int y = getHeight() - 18 - (legendRows() - 1) * LEGEND_ROW;
        int x = 16;
        for (int i = 0; i < LEGEND.length; i++) {
            int w = 17 + fm.stringWidth(LEGEND[i]) + 20;
            if (x + w > getWidth() - 8 && x > 16) {
                x = 16;
                y += LEGEND_ROW;
            }
            switch (i) {
                case 0 -> legendDot(g, x, y, p.ask(), LEGEND[i]);
                case 1 -> legendDot(g, x, y, p.answer(), LEGEND[i]);
                case 2 -> legendDot(g, x, y, p.critical(), LEGEND[i]);
                case 3 -> {
                    g.setColor(Theme.alpha(p.ink2(), p.dark() ? 0.25 : 0.15));
                    g.fill(new RoundRectangle2D.Double(x - 2, y - 2, 14, 4, 4, 4));
                    g.setColor(p.good());
                    g.fill(new RoundRectangle2D.Double(x - 2, y - 2, 9, 4, 4, 4));
                    g.setColor(p.ink2());
                    g.drawString(LEGEND[i], x + 17, y + 4);
                }
                default -> {
                    g.setColor(p.ink2());
                    g.drawString(LEGEND[i], x, y + 4);
                }
            }
            x += w;
        }
    }

    private int legendDot(Graphics2D g, int x, int y, Color c, String text) {
        g.setColor(c);
        g.fill(new Ellipse2D.Double(x, y - 4, 9, 9));
        g.setColor(Theme.p().ink2());
        g.drawString(text, x + 14, y + 4);
        return x + 14 + g.getFontMetrics().stringWidth(text) + 20;
    }

    @Override
    public String getToolTipText(MouseEvent ev) {
        for (Map.Entry<String, Point2D> e : layout.entrySet()) {
            if (e.getValue().distance(ev.getPoint()) <= nodeSize / 2) {
                String a = e.getKey();
                return "<html><b>" + a + "</b> · " + AgentAvatar.Kind.of(a).label() + "<br>"
                        + SnowVocabulary.gaiaRoles(a) + "<br>" + states.getOrDefault(a, "Starting")
                        + "<br><i>click: properties and directions</i></html>";
            }
        }
        for (String[] link : links()) {
            Point2D a = layout.get(link[0]);
            Point2D b = layout.get(link[1]);
            if (a != null && b != null && new Line2D.Double(a, b).ptSegDist(ev.getPoint()) < 5) {
                return link[0] + " ↔ " + link[1] + ": " + linkCounts.getOrDefault(key(link[0], link[1]), 0)
                        + " message(s)";
            }
        }
        return null;
    }
}
