package ca.ucalgary.seng696.snowplow.ui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * One consistent set of line icons, drawn on a 24 x 24 grid with a 2 px round stroke (the
 * outline style of current icon families), so they stay crisp at any size and take any colour.
 * Used for the figure tiles, tabs, buttons, agent avatars and map markers.
 */
final class Icons {

    enum Glyph {
        // figures and navigation
        CLOCK, FLAG, CHECK, ROUTE, SNOW, FLEET, WARNING, MAP, NETWORK, LIST, ACTIVITY, SLIDERS,
        // controls
        PLAY, PAUSE, SUN, MOON, GAUGE, SEND, TERMINAL, REFRESH, PLUS, X, CHECKMARK, BAN, ARROW_UP,
        EYE_OFF, WRENCH, LOG_OUT, HELP, MINUS, HOME, CONTRAST,
        // agents
        HUB, PIN, RADAR, CLOUD_SNOW, PLOW, HEADSET
    }

    private Icons() {
    }

    /** Paints {@code glyph} in a {@code size} x {@code size} box at (x, y). */
    static void paint(Graphics2D g0, Glyph glyph, double x, double y, double size, Color c) {
        paint(g0, glyph, x, y, size, c, 2.0);
    }

    static void paint(Graphics2D g0, Glyph glyph, double x, double y, double size, Color c, double stroke) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / 24.0, size / 24.0);
        g.setColor(c);
        g.setStroke(new BasicStroke((float) stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        draw(g, glyph);
        g.dispose();
    }

    /** A Swing icon in the component's foreground colour (dimmed when disabled). */
    static Icon icon(Glyph glyph, int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component comp, Graphics g, int x, int y) {
                Color c = comp == null ? Theme.p().ink() : comp.getForeground();
                if (comp != null && !comp.isEnabled()) {
                    c = Theme.alpha(c, 0.45);
                }
                paint((Graphics2D) g, glyph, x, y, size, c, 2.0);
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /** A Swing icon in a fixed colour role, read from the current theme at paint time. */
    static Icon icon(Glyph glyph, int size, java.util.function.Supplier<Color> color) {
        return new Icon() {
            @Override
            public void paintIcon(Component comp, Graphics g, int x, int y) {
                paint((Graphics2D) g, glyph, x, y, size, color.get(), 2.0);
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    // ---- shapes ------------------------------------------------------------------------------

    private static Path2D path(double... xy) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) {
            p.lineTo(xy[i], xy[i + 1]);
        }
        return p;
    }

    private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
        g.draw(new Line2D.Double(x1, y1, x2, y2));
    }

    private static void circle(Graphics2D g, double cx, double cy, double r) {
        g.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
    }

    private static void dot(Graphics2D g, double cx, double cy, double r) {
        g.fill(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
    }

    private static void draw(Graphics2D g, Glyph glyph) {
        switch (glyph) {
            case CLOCK -> {
                circle(g, 12, 12, 9.5);
                g.draw(path(12, 6.5, 12, 12, 15.5, 14));
            }
            case FLAG -> {
                line(g, 5, 21.5, 5, 3.5);
                Path2D f = new Path2D.Double();
                f.moveTo(5, 4);
                f.curveTo(9, 1.5, 12, 6.5, 19, 4);
                f.lineTo(19, 14);
                f.curveTo(12, 16.5, 9, 11.5, 5, 14);
                g.draw(f);
            }
            case CHECK -> {
                circle(g, 12, 12, 9.5);
                g.draw(path(8, 12.3, 10.8, 15, 16, 9.3));
            }
            case CHECKMARK -> g.draw(path(4.5, 12.5, 9.5, 17.5, 19.5, 7));
            case ROUTE -> {
                circle(g, 6, 19, 2.6);
                circle(g, 18, 5, 2.6);
                Path2D r = new Path2D.Double();
                r.moveTo(8.6, 19);
                r.lineTo(16.5, 19);
                r.curveTo(21, 19, 21, 12, 16.5, 12);
                r.lineTo(7.5, 12);
                r.curveTo(3, 12, 3, 5, 7.5, 5);
                r.lineTo(15.4, 5);
                g.draw(r);
            }
            case SNOW -> {
                for (int i = 0; i < 3; i++) {
                    double a = Math.toRadians(90 + 60 * i);
                    double dx = Math.cos(a);
                    double dy = Math.sin(a);
                    line(g, 12 - 9.5 * dx, 12 - 9.5 * dy, 12 + 9.5 * dx, 12 + 9.5 * dy);
                    for (int s = -1; s <= 1; s += 2) {
                        double ex = 12 + s * 7 * dx;
                        double ey = 12 + s * 7 * dy;
                        double px = -dy * 2.6;
                        double py = dx * 2.6;
                        g.draw(path(ex + px + s * 2.2 * dx, ey + py + s * 2.2 * dy, ex, ey,
                                ex - px + s * 2.2 * dx, ey - py + s * 2.2 * dy));
                    }
                }
            }
            case FLEET -> {
                g.draw(new RoundRectangle2D.Double(2.5, 6, 11.5, 10.5, 2, 2));
                g.draw(path(14, 9, 18.5, 9, 21.5, 12.5, 21.5, 16.5, 14, 16.5));
                circle(g, 7, 18, 2);
                circle(g, 17, 18, 2);
            }
            case WARNING -> {
                Path2D t = new Path2D.Double();
                t.moveTo(10.3, 4.2);
                t.curveTo(11.1, 2.8, 12.9, 2.8, 13.7, 4.2);
                t.lineTo(21.2, 17.4);
                t.curveTo(22, 18.8, 21, 20.5, 19.4, 20.5);
                t.lineTo(4.6, 20.5);
                t.curveTo(3, 20.5, 2, 18.8, 2.8, 17.4);
                t.closePath();
                g.draw(t);
                line(g, 12, 9, 12, 13);
                dot(g, 12, 16.7, 1.2);
            }
            case MAP -> {
                g.draw(path(3, 6, 9, 3.5, 15, 6, 21, 3.5, 21, 18, 15, 20.5, 9, 18, 3, 20.5, 3, 6));
                line(g, 9, 3.5, 9, 18);
                line(g, 15, 6, 15, 20.5);
            }
            case NETWORK -> {
                circle(g, 18, 5, 2.8);
                circle(g, 6, 12, 2.8);
                circle(g, 18, 19, 2.8);
                line(g, 8.5, 10.6, 15.5, 6.5);
                line(g, 8.5, 13.4, 15.5, 17.5);
            }
            case LIST -> {
                g.draw(new RoundRectangle2D.Double(3, 3.5, 18, 14, 5, 5));
                g.draw(path(7, 17.5, 7, 21, 11, 17.5));
                line(g, 7.5, 8.5, 16.5, 8.5);
                line(g, 7.5, 12.5, 13.5, 12.5);
            }
            case ACTIVITY -> g.draw(path(2.5, 12, 6.5, 12, 9.5, 20, 14.5, 4, 17.5, 12, 21.5, 12));
            case SLIDERS -> {
                line(g, 4, 7, 20, 7);
                line(g, 4, 17, 20, 17);
                dot(g, 9, 7, 2.6);
                dot(g, 15, 17, 2.6);
            }
            case PLAY -> {
                Path2D t = path(7, 4.5, 19, 12, 7, 19.5);
                t.closePath();
                g.fill(t);
                g.draw(t);
            }
            case PAUSE -> {
                g.fill(new RoundRectangle2D.Double(6, 4.5, 4, 15, 2, 2));
                g.fill(new RoundRectangle2D.Double(14, 4.5, 4, 15, 2, 2));
            }
            case SUN -> {
                circle(g, 12, 12, 4);
                for (int i = 0; i < 8; i++) {
                    double a = Math.toRadians(45 * i);
                    line(g, 12 + 7 * Math.cos(a), 12 + 7 * Math.sin(a), 12 + 9.5 * Math.cos(a), 12 + 9.5 * Math.sin(a));
                }
            }
            case MOON -> {
                Path2D m = new Path2D.Double();
                m.moveTo(20.5, 13.5);
                m.curveTo(19.2, 18, 15, 21, 10.5, 20.5);
                m.curveTo(5.5, 20, 2.8, 15, 3.6, 10.5);
                m.curveTo(4.4, 6.5, 7.5, 3.8, 11.2, 3.5);
                m.curveTo(8.8, 7, 9.5, 12, 12.8, 14.5);
                m.curveTo(15.2, 16.3, 18.5, 16, 20.5, 13.5);
                m.closePath();
                g.draw(m);
            }
            case GAUGE -> {
                g.draw(new Arc2D.Double(2.5, 4.5, 19, 19, -20, 220, Arc2D.OPEN));
                line(g, 12, 14, 16.5, 9);
                dot(g, 12, 14, 1.6);
            }
            case SEND -> {
                Path2D p = path(21, 3, 14.5, 21, 11, 13, 3, 9.5);
                p.closePath();
                g.draw(p);
                line(g, 11, 13, 21, 3);
            }
            case TERMINAL -> {
                g.draw(path(4.5, 7, 9.5, 12, 4.5, 17));
                line(g, 12, 18, 19.5, 18);
            }
            case REFRESH -> {
                g.draw(new Arc2D.Double(4, 4, 16, 16, 30, 140, Arc2D.OPEN));
                g.draw(new Arc2D.Double(4, 4, 16, 16, 210, 140, Arc2D.OPEN));
                g.draw(path(19.5, 3.5, 19.5, 8, 15, 8));
                g.draw(path(4.5, 20.5, 4.5, 16, 9, 16));
            }
            case PLUS -> {
                line(g, 12, 5, 12, 19);
                line(g, 5, 12, 19, 12);
            }
            case X -> {
                line(g, 6, 6, 18, 18);
                line(g, 18, 6, 6, 18);
            }
            case MINUS -> line(g, 5.5, 12, 18.5, 12);
            case BAN -> {
                circle(g, 12, 12, 9);
                line(g, 5.6, 5.6, 18.4, 18.4);
            }
            case ARROW_UP -> {
                line(g, 12, 19.5, 12, 4.5);
                g.draw(path(5.5, 11, 12, 4.5, 18.5, 11));
            }
            case EYE_OFF -> {
                Path2D e = new Path2D.Double();
                e.moveTo(2.5, 12);
                e.curveTo(6, 5.5, 18, 5.5, 21.5, 12);
                e.curveTo(18, 18.5, 6, 18.5, 2.5, 12);
                g.draw(e);
                circle(g, 12, 12, 3);
                line(g, 3.5, 3.5, 20.5, 20.5);
            }
            case WRENCH -> {
                Path2D w = new Path2D.Double();
                w.moveTo(14.7, 6.3);
                w.curveTo(14.3, 6.7, 14.3, 7.3, 14.7, 7.7);
                w.lineTo(16.3, 9.3);
                w.curveTo(16.7, 9.7, 17.3, 9.7, 17.7, 9.3);
                w.lineTo(21.2, 5.8);
                w.curveTo(22.1, 9.6, 19.1, 13.1, 15.2, 12.6);
                w.lineTo(6.6, 21.2);
                w.curveTo(5.6, 22.2, 4, 22.2, 3, 21.2);
                w.curveTo(2, 20.2, 2, 18.6, 3, 17.6);
                w.lineTo(11.6, 9);
                w.curveTo(11.1, 5.1, 14.6, 2.1, 18.4, 3);
                w.closePath();
                g.draw(w);
            }
            case LOG_OUT -> {
                g.draw(path(9.5, 3.5, 5.5, 3.5, 3.5, 5.5, 3.5, 18.5, 5.5, 20.5, 9.5, 20.5));
                line(g, 9.5, 12, 20.5, 12);
                g.draw(path(16, 7.5, 20.5, 12, 16, 16.5));
            }
            case HELP -> {
                circle(g, 12, 12, 9.5);
                Path2D q = new Path2D.Double();
                q.moveTo(9.2, 9.2);
                q.curveTo(9.5, 6.5, 14.8, 6.3, 14.8, 9.5);
                q.curveTo(14.8, 11.5, 12, 11.8, 12, 13.8);
                g.draw(q);
                dot(g, 12, 17, 1.2);
            }
            case CONTRAST -> {
                circle(g, 12, 12, 9.5);
                Path2D half = new Path2D.Double();
                half.moveTo(12, 2.5);
                half.append(new Arc2D.Double(2.5, 2.5, 19, 19, 90, -180, Arc2D.OPEN), true);
                half.closePath();
                g.fill(half);
            }
            case HOME -> {
                g.draw(path(3, 10.5, 12, 3.5, 21, 10.5, 21, 20.5, 3, 20.5, 3, 10.5));
                g.draw(path(9, 20.5, 9, 14, 15, 14, 15, 20.5));
            }
            case HUB -> {
                circle(g, 12, 12, 3.3);
                double[][] sat = {{5, 5}, {19, 5}, {5, 19}, {19, 19}};
                for (double[] s : sat) {
                    circle(g, s[0], s[1], 2.3);
                    double dx = 12 - s[0];
                    double dy = 12 - s[1];
                    double len = Math.hypot(dx, dy);
                    line(g, s[0] + dx / len * 2.3, s[1] + dy / len * 2.3, 12 - dx / len * 3.3, 12 - dy / len * 3.3);
                }
            }
            case PIN -> {
                Path2D p = new Path2D.Double();
                p.moveTo(12, 21.5);
                p.curveTo(12, 21.5, 19.5, 14.5, 19.5, 9.5);
                p.curveTo(19.5, 5.3, 16.2, 2.5, 12, 2.5);
                p.curveTo(7.8, 2.5, 4.5, 5.3, 4.5, 9.5);
                p.curveTo(4.5, 14.5, 12, 21.5, 12, 21.5);
                p.closePath();
                g.draw(p);
                circle(g, 12, 9.5, 2.6);
            }
            case RADAR -> {
                g.draw(new Arc2D.Double(2.5, 2.5, 19, 19, 100, 290, Arc2D.OPEN));
                g.draw(new Arc2D.Double(7, 7, 10, 10, 100, 290, Arc2D.OPEN));
                line(g, 12, 12, 18.5, 5.5);
                dot(g, 12, 12, 1.7);
            }
            case CLOUD_SNOW -> {
                Path2D c = new Path2D.Double();
                c.moveTo(7, 15.5);
                c.curveTo(3.5, 15.5, 2.5, 11, 5.8, 9.8);
                c.curveTo(6.3, 5.5, 12, 3.8, 14.3, 7.5);
                c.curveTo(18.5, 6.5, 21.8, 10.5, 19.5, 14);
                c.curveTo(19, 15, 18, 15.5, 17, 15.5);
                c.closePath();
                g.draw(c);
                dot(g, 8, 19.2, 1.1);
                dot(g, 12, 21, 1.1);
                dot(g, 16, 19.2, 1.1);
            }
            case PLOW -> {
                // snowplow: box, cab facing right, and the blade in front
                g.draw(new RoundRectangle2D.Double(1.5, 6.5, 10, 10, 2, 2));
                g.draw(path(11.5, 9.5, 15.5, 9.5, 18, 12.5, 18, 16.5, 11.5, 16.5));
                circle(g, 5.8, 18.3, 1.9);
                circle(g, 14.6, 18.3, 1.9);
                line(g, 18, 14, 20.5, 14);
                Path2D blade = new Path2D.Double();
                blade.moveTo(20.5, 9);
                blade.quadTo(23, 13.5, 20.5, 19);
                g.draw(blade);
            }
            case HEADSET -> {
                g.draw(new Arc2D.Double(4, 3.5, 16, 16, 0, 180, Arc2D.OPEN));
                g.draw(new RoundRectangle2D.Double(3, 11, 4, 6.5, 2, 2));
                g.draw(new RoundRectangle2D.Double(17, 11, 4, 6.5, 2, 2));
                Path2D mic = new Path2D.Double();
                mic.moveTo(19, 17.5);
                mic.curveTo(19, 20.5, 16, 21, 13, 21);
                g.draw(mic);
            }
        }
    }
}
