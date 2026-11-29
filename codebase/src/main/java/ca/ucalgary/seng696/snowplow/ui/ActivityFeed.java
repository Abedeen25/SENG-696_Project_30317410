package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityType;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Timeline of decisions and lifecycle events, each row with the agent's avatar, its name, the
 * simulated time and the wrapped text. Custom painted (no HTML) so it renders identically on
 * screen and in off-screen snapshots.
 */
final class ActivityFeed extends JComponent implements Scrollable {

    private static final int MAX = 1500;
    private static final int PAD = 9;
    private static final int AVATAR = 30;
    private static final int TEXT_X = PAD + AVATAR + 10;
    private static final int MAX_LINES = 4;

    private final List<ActivityEvent> events = new ArrayList<>();
    private final IntFunction<String> clockText;
    private final List<List<String>> wrapped = new ArrayList<>();
    private int wrapWidth = -1;

    ActivityFeed(IntFunction<String> clockText) {
        this.clockText = clockText;
        setOpaque(false);
    }

    void add(ActivityEvent e) {
        events.add(e);
        if (events.size() > MAX) {
            events.subList(0, events.size() - MAX).clear();
            wrapWidth = -1;
        } else if (wrapWidth > 0) {
            wrapped.add(wrap(e, wrapWidth));
        }
        revalidate();
        repaint();
    }

    void scrollToEnd() {
        SwingUtilities.invokeLater(() -> {
            Dimension d = getPreferredSize();
            setSize(getWidth(), d.height);
            scrollRectToVisible(new Rectangle(0, Math.max(0, d.height - 1), 1, 1));
        });
    }

    // ---- layout ----------------------------------------------------------------------------

    private int width() {
        if (getParent() instanceof JViewport v && v.getWidth() > 0) {
            return v.getWidth();
        }
        return getWidth() > 0 ? getWidth() : 340;
    }

    private Font bodyFont() {
        return Theme.font(Font.PLAIN, 12f);
    }

    private void ensureWrapped() {
        int w = Math.max(120, width() - TEXT_X - PAD);
        if (w != wrapWidth || wrapped.size() != events.size()) {
            wrapWidth = w;
            wrapped.clear();
            for (ActivityEvent e : events) {
                wrapped.add(wrap(e, w));
            }
        }
    }

    private List<String> wrap(ActivityEvent e, int width) {
        FontMetrics fm = getFontMetrics(bodyFont());
        String text = (e.type() == ActivityType.ERROR ? "✕ " : "") + (e.summary() == null ? "" : e.summary());
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (fm.stringWidth(candidate) <= width || line.isEmpty()) {
                line.setLength(0);
                line.append(candidate);
            } else {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        if (lines.size() > MAX_LINES) {
            List<String> cut = new ArrayList<>(lines.subList(0, MAX_LINES));
            cut.set(MAX_LINES - 1, cut.get(MAX_LINES - 1) + " …");
            return cut;
        }
        return lines;
    }

    private int rowHeight(int i) {
        int lineH = getFontMetrics(bodyFont()).getHeight();
        return Math.max(AVATAR, 17 + wrapped.get(i).size() * lineH) + 2 * PAD;
    }

    @Override
    public Dimension getPreferredSize() {
        ensureWrapped();
        int h = 0;
        for (int i = 0; i < events.size(); i++) {
            h += rowHeight(i);
        }
        return new Dimension(width(), Math.max(h, 10));
    }

    // ---- painting --------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics g0) {
        ensureWrapped();
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Theme.Palette p = Theme.p();
        Rectangle clip = g.getClipBounds();
        if (clip == null) {
            clip = new Rectangle(0, 0, getWidth(), getHeight());
        }
        Font body = bodyFont();
        Font bold = Theme.font(Font.BOLD, 12f);
        Font small = Theme.font(Font.PLAIN, 11f);
        int lineH = getFontMetrics(body).getHeight();
        int y = 0;
        for (int i = 0; i < events.size(); i++) {
            int h = rowHeight(i);
            if (y + h >= clip.y && y <= clip.y + clip.height) {
                ActivityEvent e = events.get(i);
                avatar(g, e, PAD + AVATAR / 2.0, y + PAD + AVATAR / 2.0);
                g.setFont(bold);
                g.setColor(p.ink());
                String who = e.agent() == null ? "" : e.agent();
                g.drawString(who, TEXT_X, y + PAD + 12);
                int ww = g.getFontMetrics().stringWidth(who);
                g.setFont(small);
                g.setColor(p.ink2());
                g.drawString(e.tick() < 0 ? "startup" : "t" + e.tick() + " · " + clockText.apply(e.tick()),
                        TEXT_X + ww + 8, y + PAD + 12);
                g.setFont(body);
                Color c = e.type() == ActivityType.ERROR ? p.critical()
                        : e.type() == ActivityType.LIFECYCLE ? p.ink2() : p.ink();
                g.setColor(c);
                int ty = y + PAD + 17 + getFontMetrics(body).getAscent();
                for (String line : wrapped.get(i)) {
                    g.drawString(line, TEXT_X, ty);
                    ty += lineH;
                }
                g.setColor(p.hairline());
                g.draw(new Line2D.Double(TEXT_X, y + h - 0.5, getWidth() - PAD, y + h - 0.5));
            }
            y += h;
        }
        g.dispose();
    }

    private static void avatar(Graphics2D g, ActivityEvent e, double cx, double cy) {
        String agent = e.agent();
        if (agent == null || agent.equals("runtime") || agent.equals("clock")) {
            Theme.Palette p = Theme.p();
            g.setColor(Theme.alpha(p.ink2(), p.dark() ? 0.22 : 0.12));
            g.fill(new java.awt.geom.RoundRectangle2D.Double(cx - AVATAR / 2.0, cy - AVATAR / 2.0, AVATAR, AVATAR,
                    AVATAR * 0.46, AVATAR * 0.46));
            Icons.paint(g, e.type() == ActivityType.ERROR ? Icons.Glyph.WARNING : Icons.Glyph.CLOCK, cx - 8, cy - 8, 16,
                    e.type() == ActivityType.ERROR ? p.critical() : p.ink2());
            return;
        }
        boolean failed = e.summary() != null && e.summary().contains("→ Failed");
        AgentAvatar.paint(g, agent, cx, cy, AVATAR,
                failed ? AgentAvatar.Activity.FAILED : AgentAvatar.Activity.IDLE, 0);
    }

    // ---- Scrollable ------------------------------------------------------------------------

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return new Dimension(340, 400);
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
        return 18;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
        return Math.max(18, visible.height - 40);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}
