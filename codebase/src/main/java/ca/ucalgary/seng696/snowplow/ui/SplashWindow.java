package ca.ucalgary.seng696.snowplow.ui;

import javax.swing.JComponent;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.util.Random;

/**
 * Splash screen shown at launch while the interface, the inputs and the JADE platform start.
 *
 * <p>A stylised district map sits behind the title: a plow route is cleared from the depot as
 * start-up progresses, so the illustration doubles as the progress indicator (a labelled bar
 * and percentage below it carry the same information in text). It is hidden while the start
 * dialog is open and closes with a short fade once every agent has registered.</p>
 *
 * <p>Every method is safe to call from any thread, and a splash never fails a run: without a
 * display {@link #open} returns null, and any windowing error just closes it.</p>
 */
public final class SplashWindow {

    static final int W = 600;
    static final int H = 360;
    /** The splash stays up at least this long so it never just flashes. */
    private static final long MIN_VISIBLE_MS = 1400;

    private final Art art;
    private final JWindow window;
    private final Timer timer;
    private final long openedAt = System.currentTimeMillis();
    private volatile boolean closed;

    private SplashWindow(Theme.Mode mode) {
        Theme.install(); // registers the Inter font used by the title
        art = new Art(mode);
        window = new JWindow();
        JComponent canvas = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                art.paint((Graphics2D) g, getWidth(), getHeight());
            }
        };
        canvas.setPreferredSize(new Dimension(W, H));
        window.setContentPane(canvas);
        window.pack();
        window.setLocationRelativeTo(null);
        window.setAlwaysOnTop(true);
        window.setIconImages(AgentAvatar.appIcons());
        GraphicsDevice screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        try {
            if (screen.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
                window.setShape(new RoundRectangle2D.Double(0, 0, W, H, 24, 24));
            }
        } catch (RuntimeException ignored) {
            // square corners
        }
        timer = new Timer(40, e -> {
            art.step();
            canvas.repaint();
        });
        timer.start();
        window.setVisible(true);
    }

    /** Opens the splash in {@code mode}'s colours, or returns null without a display. */
    public static SplashWindow open(Theme.Mode mode) {
        if (GraphicsEnvironment.isHeadless()) {
            return null;
        }
        SplashWindow[] holder = new SplashWindow[1];
        try {
            SwingUtilities.invokeAndWait(() -> holder[0] = new SplashWindow(mode));
        } catch (Exception | Error e) {
            return null; // no splash rather than no run
        }
        return holder[0];
    }

    /** Shows {@code text} and moves the progress towards {@code fraction} (0..1). */
    public void status(String text, double fraction) {
        art.status = text;
        art.target = Math.max(art.target, Math.min(1, Math.max(0, fraction)));
    }

    /** Hides the splash (e.g. while the start dialog is open) once it has been up long enough. */
    public void pause() {
        holdMinimum();
        onEdt(() -> window.setVisible(false));
    }

    /** Shows the splash again after {@link #pause()}. */
    public void resume() {
        onEdt(() -> {
            if (!closed) {
                window.setVisible(true);
            }
        });
    }

    /** Completes the progress, waits briefly so it can be read, then fades out. */
    public void finish(String text) {
        status(text, 1.0);
        long until = System.currentTimeMillis() + 700;
        while (art.shown < 0.985 && System.currentTimeMillis() < until) {
            sleep(30);
        }
        holdMinimum();
        close();
    }

    /** Closes at once with a short fade. Idempotent. */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        onEdt(() -> {
            GraphicsDevice screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            boolean fade = window.isVisible()
                    && screen.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT);
            if (!fade) {
                dispose();
                return;
            }
            Timer fader = new Timer(16, null);
            fader.addActionListener(e -> {
                float o = window.getOpacity() - 0.1f;
                if (o <= 0f) {
                    fader.stop();
                    dispose();
                } else {
                    try {
                        window.setOpacity(o);
                    } catch (RuntimeException ex) {
                        fader.stop();
                        dispose();
                    }
                }
            });
            fader.start();
        });
    }

    private void dispose() {
        timer.stop();
        window.dispose();
    }

    private void holdMinimum() {
        long left = MIN_VISIBLE_MS - (System.currentTimeMillis() - openedAt);
        if (left > 0 && !SwingUtilities.isEventDispatchThread()) {
            sleep(left);
        }
    }

    private static void onEdt(Runnable r) {
        try {
            if (SwingUtilities.isEventDispatchThread()) {
                r.run();
            } else {
                SwingUtilities.invokeAndWait(r);
            }
        } catch (Exception ignored) {
            // the splash is cosmetic
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Off-screen rendering for tests and documentation. */
    static java.awt.image.BufferedImage render(Theme.Mode mode, String status, double fraction) {
        Theme.install();
        Art a = new Art(mode);
        a.status = status;
        a.target = fraction;
        a.shown = fraction;
        for (int i = 0; i < 40; i++) {
            a.stepSnow();
        }
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(W, H,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        a.paint(g, W, H);
        g.dispose();
        return img;
    }

    /** The splash artwork and its animation state. */
    private static final class Art {
        private static final int GRID = 50;
        /** The plow route on the street grid, from the depot (first point). */
        private static final double[][] ROUTE = {
                {330, 270}, {330, 170}, {430, 170}, {430, 120}, {530, 120}, {530, 220}, {480, 220}, {480, 270},
                {580, 270}};
        private static final int FLAKES = 80;

        private final boolean contrast;
        private final Color top;
        private final Color bottom;
        private final Color ink;
        private final Color ink2;
        private final Color accent;
        private final float[] fx = new float[FLAKES];
        private final float[] fy = new float[FLAKES];
        private final float[] fr = new float[FLAKES];
        private final float[] fv = new float[FLAKES];
        private final Random random = new Random(696);
        private final Path2D route = new Path2D.Double();
        private final double routeLength;
        private volatile String status = "Starting…";
        private volatile double target = 0.04;
        private volatile double shown;
        private double phase;

        Art(Theme.Mode mode) {
            contrast = mode == Theme.Mode.CONTRAST;
            if (contrast) {
                top = Color.WHITE;
                bottom = Color.WHITE;
                ink = Color.BLACK;
                ink2 = new Color(0x262626);
                accent = new Color(0x0037b3);
            } else {
                // a winter evening over the city, the same in light and dark mode (brand colours)
                top = new Color(0x0b1a36);
                bottom = new Color(0x18407f);
                ink = Color.WHITE;
                ink2 = new Color(0xc7d4ea);
                accent = new Color(0x5eead4);
            }
            for (int i = 0; i < FLAKES; i++) {
                fx[i] = random.nextFloat() * W;
                fy[i] = random.nextFloat() * H;
                fr[i] = 0.8f + random.nextFloat() * 1.8f;
                fv[i] = 0.4f + fr[i] * 0.45f;
            }
            double len = 0;
            route.moveTo(ROUTE[0][0], ROUTE[0][1]);
            for (int i = 1; i < ROUTE.length; i++) {
                route.lineTo(ROUTE[i][0], ROUTE[i][1]);
                len += Math.abs(ROUTE[i][0] - ROUTE[i - 1][0]) + Math.abs(ROUTE[i][1] - ROUTE[i - 1][1]);
            }
            routeLength = len;
        }

        void step() {
            shown += (target - shown) * 0.12;
            if (target - shown < 0.002) {
                shown = target;
            }
            phase += 0.04;
            stepSnow();
        }

        void stepSnow() {
            for (int i = 0; i < FLAKES; i++) {
                fy[i] += fv[i];
                fx[i] += (float) Math.sin(phase * 2 + i) * 0.25f;
                if (fy[i] > H + 4) {
                    fy[i] = -4;
                    fx[i] = random.nextFloat() * W;
                }
            }
        }

        void paint(Graphics2D g0, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setPaint(new GradientPaint(0, 0, top, 0, h, bottom));
            g.fillRect(0, 0, w, h);

            paintMap(g, w, h);
            // let the map fade out behind the status area
            g.setPaint(new GradientPaint(0, h - 120, Theme.alpha(bottom, 0), 0, h - 70, bottom));
            g.fillRect(0, h - 120, w, 120);
            // and behind the title, so the text sits on a calm background
            g.setPaint(new java.awt.RadialGradientPaint(new Point2D.Double(170, 80), 330f,
                    new float[]{0f, 0.55f, 1f},
                    new Color[]{Theme.alpha(top, 0.94), Theme.alpha(top, 0.75), Theme.alpha(top, 0)}));
            g.fillRect(0, 0, w, h);
            paintRoute(g);
            if (!contrast) {
                g.setColor(new Color(255, 255, 255, 150));
                for (int i = 0; i < FLAKES; i++) {
                    if (fy[i] < h - 74) { // keep the status text clear
                        g.fill(new Ellipse2D.Float(fx[i] - fr[i], fy[i] - fr[i], 2 * fr[i], 2 * fr[i]));
                    }
                }
            }

            // title block
            AgentAvatar.paintAppMark(g, 36, 34, 60);
            g.setColor(ink);
            g.setFont(Theme.font(Font.BOLD, 28f));
            g.drawString("Snow Plowing MAS", 112, 66);
            g.setColor(ink2);
            g.setFont(Theme.font(Font.PLAIN, 14f));
            g.drawString("Multi-agent snow plowing planner for Calgary", 113, 90);
            chips(g, 36, 128, "JADE agents", "Gaia design", "Live operator control");

            // status, percentage and progress bar
            int x0 = 36;
            int x1 = w - 36;
            int barY = h - 44;
            g.setFont(Theme.font(Font.PLAIN, 13f));
            FontMetrics fm = g.getFontMetrics();
            String pct = Math.round(shown * 100) + "%";
            g.setColor(ink);
            g.drawString(status, x0, barY - 10);
            g.setColor(ink2);
            g.drawString(pct, x1 - fm.stringWidth(pct), barY - 10);
            g.setColor(contrast ? new Color(0xd0d0d0) : new Color(255, 255, 255, 46));
            g.fill(new RoundRectangle2D.Double(x0, barY, x1 - x0, 4, 4, 4));
            g.setColor(accent);
            g.fill(new RoundRectangle2D.Double(x0, barY, Math.max(4, (x1 - x0) * shown), 4, 4, 4));

            g.setFont(Theme.font(Font.PLAIN, 11f));
            g.setColor(ink2);
            g.drawString("SENG 696 · University of Calgary", x0, h - 16);
            String java = "Java " + Runtime.version().feature() + " · JADE platform";
            g.drawString(java, x1 - g.getFontMetrics().stringWidth(java), h - 16);

            if (contrast) {
                g.setColor(Color.BLACK);
                g.setStroke(new BasicStroke(2f));
                g.draw(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 24, 24));
            }
            g.dispose();
        }

        private void paintMap(Graphics2D g, int w, int h) {
            Color line = contrast ? new Color(0xb8b8b8) : new Color(255, 255, 255, 20);
            Color major = contrast ? new Color(0x8a8a8a) : new Color(255, 255, 255, 38);
            // the Bow River crossing the district
            Path2D river = new Path2D.Double();
            river.moveTo(-20, 210);
            river.curveTo(140, 150, 250, 300, 380, 236);
            river.curveTo(470, 190, 540, 320, w + 20, 300);
            g.setStroke(new BasicStroke(14f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(contrast ? new Color(0xdbe7ff) : new Color(120, 170, 255, 34));
            g.draw(river);
            // street grid and two arterials
            g.setStroke(new BasicStroke(1f));
            g.setColor(line);
            for (int x = 30; x < w; x += GRID) {
                g.drawLine(x, 0, x, h);
            }
            for (int y = 20; y < h; y += GRID) {
                g.drawLine(0, y, w, y);
            }
            g.setStroke(new BasicStroke(4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.setColor(major);
            g.drawLine(380, 0, 380, h);
            g.drawLine(0, 70, w, 70);
            // a highway sweeping across, like Deerfoot Trail
            Path2D highway = new Path2D.Double();
            highway.moveTo(250, h);
            highway.curveTo(300, 240, 560, 210, w + 10, 40);
            g.setStroke(new BasicStroke(6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(highway);
        }

        private void paintRoute(Graphics2D g) {
            // the route: cleared part solid, the rest dashed, the plow at the head
            double cleared = routeLength * shown;
            Point2D head = pointAt(cleared);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{4f, 6f}, 0f));
            g.setColor(contrast ? new Color(0x4d4d4d) : new Color(255, 255, 255, 110));
            g.draw(route);
            g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(accent);
            g.draw(partial(cleared));
            // depot
            g.setColor(contrast ? Color.BLACK : Color.WHITE);
            g.fill(new RoundRectangle2D.Double(ROUTE[0][0] - 7, ROUTE[0][1] - 7, 14, 14, 4, 4));
            g.setColor(top);
            g.fill(new RoundRectangle2D.Double(ROUTE[0][0] - 3, ROUTE[0][1] - 3, 6, 6, 2, 2));
            // plow, with a soft pulse
            double pulse = 9 + 3 * Math.sin(phase * 3);
            g.setColor(Theme.alpha(accent, contrast ? 0.25 : 0.3));
            g.fill(new Ellipse2D.Double(head.getX() - pulse, head.getY() - pulse, 2 * pulse, 2 * pulse));
            g.setColor(accent);
            g.fill(new Ellipse2D.Double(head.getX() - 6, head.getY() - 6, 12, 12));
            g.setColor(contrast ? Color.WHITE : top);
            g.fill(new Ellipse2D.Double(head.getX() - 2.5, head.getY() - 2.5, 5, 5));
        }

        private void chips(Graphics2D g, int x, int y, String... labels) {
            g.setFont(Theme.font(Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            for (String s : labels) {
                int wdt = fm.stringWidth(s) + 20;
                g.setColor(contrast ? Color.WHITE : new Color(255, 255, 255, 26));
                g.fill(new RoundRectangle2D.Double(x, y - 16, wdt, 24, 24, 24));
                g.setColor(contrast ? Color.BLACK : new Color(255, 255, 255, 70));
                g.setStroke(new BasicStroke(1f));
                g.draw(new RoundRectangle2D.Double(x + 0.5, y - 15.5, wdt - 1, 23, 23, 23));
                g.setColor(ink);
                g.drawString(s, x + 10, y);
                x += wdt + 8;
            }
        }

        private Point2D pointAt(double d) {
            for (int i = 1; i < ROUTE.length; i++) {
                double seg = Math.abs(ROUTE[i][0] - ROUTE[i - 1][0]) + Math.abs(ROUTE[i][1] - ROUTE[i - 1][1]);
                if (d <= seg) {
                    double t = seg == 0 ? 0 : d / seg;
                    return new Point2D.Double(ROUTE[i - 1][0] + (ROUTE[i][0] - ROUTE[i - 1][0]) * t,
                            ROUTE[i - 1][1] + (ROUTE[i][1] - ROUTE[i - 1][1]) * t);
                }
                d -= seg;
            }
            double[] last = ROUTE[ROUTE.length - 1];
            return new Point2D.Double(last[0], last[1]);
        }

        private Path2D partial(double d) {
            Path2D p = new Path2D.Double();
            p.moveTo(ROUTE[0][0], ROUTE[0][1]);
            double walked = 0;
            for (int i = 1; i < ROUTE.length; i++) {
                double seg = Math.abs(ROUTE[i][0] - ROUTE[i - 1][0]) + Math.abs(ROUTE[i][1] - ROUTE[i - 1][1]);
                if (walked + seg > d) {
                    Point2D q = pointAt(d);
                    p.lineTo(q.getX(), q.getY());
                    break;
                }
                p.lineTo(ROUTE[i][0], ROUTE[i][1]);
                walked += seg;
            }
            return p;
        }
    }
}
