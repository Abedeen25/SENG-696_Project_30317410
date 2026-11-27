package ca.ucalgary.seng696.snowplow.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;

/** Small line icons for the figure tiles, drawn on a 24 x 24 box. */
final class Icons {

    enum Glyph { CLOCK, FLAG, CHECK, ROUTE, SNOW, FLEET, WARNING }

    private Icons() {
    }

    static void paint(Graphics2D g0, Glyph glyph, double x, double y, double size, Color c) {
        Graphics2D g = (Graphics2D) g0.create();
        g.translate(x, y);
        g.scale(size / 24.0, size / 24.0);
        g.setColor(c);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (glyph) {
            case CLOCK -> {
                g.draw(new Ellipse2D.Double(3, 3, 18, 18));
                g.draw(new Line2D.Double(12, 12, 12, 7));
                g.draw(new Line2D.Double(12, 12, 16, 14));
            }
            case FLAG -> {
                g.draw(new Line2D.Double(6, 21, 6, 3));
                Path2D f = new Path2D.Double();
                f.moveTo(6, 4);
                f.lineTo(19, 4);
                f.lineTo(15, 9);
                f.lineTo(19, 14);
                f.lineTo(6, 14);
                g.draw(f);
            }
            case CHECK -> {
                g.draw(new Ellipse2D.Double(3, 3, 18, 18));
                Path2D t = new Path2D.Double();
                t.moveTo(8, 12.5);
                t.lineTo(11, 15.5);
                t.lineTo(16.5, 9);
                g.draw(t);
            }
            case ROUTE -> {
                g.draw(new Ellipse2D.Double(3, 15, 6, 6));
                g.draw(new Ellipse2D.Double(15, 3, 6, 6));
                Path2D r = new Path2D.Double();
                r.moveTo(9, 18);
                r.curveTo(20, 18, 4, 6, 15, 6);
                g.draw(r);
            }
            case SNOW -> {
                for (int i = 0; i < 3; i++) {
                    double a = Math.toRadians(90 + 60 * i);
                    g.draw(new Line2D.Double(12 - 9 * Math.cos(a), 12 - 9 * Math.sin(a),
                            12 + 9 * Math.cos(a), 12 + 9 * Math.sin(a)));
                }
                g.draw(new Arc2D.Double(9, 9, 6, 6, 0, 360, Arc2D.OPEN));
            }
            case WARNING -> {
                Path2D t = new Path2D.Double();
                t.moveTo(12, 3);
                t.lineTo(21.5, 20);
                t.lineTo(2.5, 20);
                t.closePath();
                g.draw(t);
                g.draw(new Line2D.Double(12, 9, 12, 13.5));
                g.fill(new Ellipse2D.Double(10.8, 15.6, 2.4, 2.4));
            }
            case FLEET -> {
                g.draw(new Rectangle2D.Double(7, 8, 13, 8));
                g.draw(new Rectangle2D.Double(14, 4, 6, 5));
                g.draw(new Line2D.Double(3, 6, 5, 18));
                g.fill(new Ellipse2D.Double(8, 15, 5, 5));
                g.fill(new Ellipse2D.Double(15, 15, 5, 5));
            }
        }
        g.dispose();
    }
}
