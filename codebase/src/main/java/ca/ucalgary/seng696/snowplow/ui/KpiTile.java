package ca.ucalgary.seng696.snowplow.ui;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/** Figure tile: icon, big value, caption and an optional progress bar. */
final class KpiTile extends JComponent {

    private final Icons.Glyph glyph;
    private final String title;
    private String value = "–";
    private String caption = "";
    private double progress = -1;      // < 0: no bar
    private Color accent;              // null: series blue
    private String tooltip;

    KpiTile(Icons.Glyph glyph, String title) {
        this.glyph = glyph;
        this.title = title;
        setPreferredSize(new Dimension(200, 96));
        setMinimumSize(new Dimension(150, 96));
    }

    void set(String value, String caption) {
        this.value = value;
        this.caption = caption;
        setToolTipText(tooltip == null ? title + ": " + value + (caption.isEmpty() ? "" : " · " + caption) : tooltip);
        repaint();
    }

    void progress(double p, Color accent) {
        this.progress = p;
        this.accent = accent;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Theme.Palette p = Theme.p();
        int w = getWidth();
        int h = getHeight();
        RoundRectangle2D card = new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, Card.ARC, Card.ARC);
        g.setColor(p.surface());
        g.fill(card);
        g.setColor(p.hairline());
        g.draw(card);

        Color tone = accent != null ? accent : p.ask();
        // label row: small tinted icon chip and the title
        g.setColor(Theme.alpha(tone, p.dark() ? 0.22 : 0.10));
        g.fill(new RoundRectangle2D.Double(14, 13, 26, 26, 9, 9));
        Icons.paint(g, glyph, 19, 18, 16, tone);
        g.setColor(p.ink2());
        g.setFont(Theme.font(Font.PLAIN, 12f));
        g.drawString(fit(g, title, w - 60), 48, 30);

        g.setColor(p.ink());
        g.setFont(Theme.font(Font.BOLD, 19f));
        g.drawString(fit(g, value, w - 28), 14, 63);
        g.setColor(p.ink2());
        g.setFont(Theme.font(Font.PLAIN, 11.5f));
        g.drawString(fit(g, caption, w - 28), 14, 80);

        if (progress >= 0) {
            double bw = w - 28;
            g.setColor(Theme.alpha(p.ink2(), p.dark() ? 0.22 : 0.12));
            g.fill(new RoundRectangle2D.Double(14, h - 9, bw, 3, 3, 3));
            g.setColor(tone);
            g.fill(new RoundRectangle2D.Double(14, h - 9, Math.max(3, bw * Math.min(1, progress)), 3, 3, 3));
        }
        g.dispose();
    }

    static String fit(Graphics2D g, String s, double max) {
        FontMetrics fm = g.getFontMetrics();
        if (s == null || fm.stringWidth(s) <= max) {
            return s == null ? "" : s;
        }
        String t = s;
        while (t.length() > 1 && fm.stringWidth(t + "…") > max) {
            t = t.substring(0, t.length() - 1);
        }
        return t + "…";
    }
}
