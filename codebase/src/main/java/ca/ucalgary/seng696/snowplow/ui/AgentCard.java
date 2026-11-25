package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * One agent at a glance: avatar with status ring, name and Gaia role, a state chip, message
 * counters and the latest decision. Glows briefly when the agent sends or receives a message.
 */
final class AgentCard extends JComponent {

    static final int HEIGHT = 86;

    private final String agent;
    private final String roles;
    private String state = "Starting";
    private String last = "";
    private int sent;
    private int received;
    private double pulse;

    AgentCard(String agent) {
        this.agent = agent;
        this.roles = SnowVocabulary.gaiaRoles(agent);
        setPreferredSize(new Dimension(280, HEIGHT));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, HEIGHT));
        setMinimumSize(new Dimension(200, HEIGHT));
        updateTooltip();
    }

    String agent() {
        return agent;
    }

    String state() {
        return state;
    }

    void setState(String s) {
        state = s;
        updateTooltip();
        repaint();
    }

    void setLast(String s) {
        last = s;
        updateTooltip();
        repaint();
    }

    void sent() {
        sent++;
        pulse = 1;
        repaint();
    }

    void received() {
        received++;
        pulse = Math.max(pulse, 0.7);
        repaint();
    }

    /** Decays the glow; returns true while still animating. */
    boolean decay() {
        if (pulse <= 0) {
            return false;
        }
        pulse = Math.max(0, pulse - 0.08);
        repaint();
        return pulse > 0;
    }

    private void updateTooltip() {
        setToolTipText("<html><b>" + agent + "</b> · " + roles + "<br>" + esc(state)
                + (last.isEmpty() ? "" : "<br><i>" + esc(last) + "</i>") + "</html>");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;");
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Theme.Palette p = Theme.p();
        int w = getWidth();
        int h = getHeight() - 6;
        AgentAvatar.Activity act = AgentAvatar.activity(state);

        RoundRectangle2D card = new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, Card.ARC, Card.ARC);
        g.setColor(pulse > 0 ? Theme.mix(p.surface(), p.ask(), 0.08 * pulse) : p.surface());
        g.fill(card);
        g.setColor(act == AgentAvatar.Activity.FAILED ? p.critical() : p.hairline());
        g.draw(card);

        AgentAvatar.paint(g, agent, 36, h / 2.0, 46, act, pulse);

        int x = 70;
        g.setColor(p.ink());
        g.setFont(Theme.font(Font.BOLD, 13.5f));
        g.drawString(agent, x, 24);
        int nameW = g.getFontMetrics().stringWidth(agent);
        g.setColor(p.ink2());
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.drawString(KpiTile.fit(g, roles, w - x - nameW - 18), x + nameW + 8, 24);

        // state chip
        Color chip = switch (act) {
            case ACTIVE -> p.ask();
            case FAILED -> p.critical();
            case IDLE -> p.ink2();
        };
        String chipText = (act == AgentAvatar.Activity.FAILED ? "✕ " : "") + AgentAvatar.shortState(state);
        g.setFont(Theme.font(Font.BOLD, 11f));
        FontMetrics fm = g.getFontMetrics();
        int cw = fm.stringWidth(chipText) + 16;
        g.setColor(Theme.alpha(chip, p.dark() ? 0.28 : 0.13));
        g.fill(new RoundRectangle2D.Double(x, 32, cw, 20, 20, 20));
        g.setColor(act == AgentAvatar.Activity.IDLE ? p.ink2() : chip);
        g.drawString(chipText, x + 8, 46);

        // message counters: up arrow sent, down arrow received
        int cx = x + cw + 10;
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.setColor(p.ink2());
        cx = counter(g, cx, 42, true, sent);
        counter(g, cx + 6, 42, false, received);

        // latest decision
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.setColor(p.ink2());
        String detail = state.contains(" · ") ? state.substring(state.indexOf(" · ") + 3) : last;
        g.drawString(KpiTile.fit(g, detail, w - x - 12), x, 70);
        g.dispose();
    }

    private static int counter(Graphics2D g, int x, int baseline, boolean up, int n) {
        Path2D a = new Path2D.Double();
        double cy = baseline - 4;
        if (up) {
            a.moveTo(x, cy + 3);
            a.lineTo(x + 4, cy - 3);
            a.lineTo(x + 8, cy + 3);
        } else {
            a.moveTo(x, cy - 3);
            a.lineTo(x + 4, cy + 3);
            a.lineTo(x + 8, cy - 3);
        }
        g.draw(a);
        String t = Integer.toString(n);
        g.drawString(t, x + 11, baseline);
        return x + 11 + g.getFontMetrics().stringWidth(t) + 6;
    }
}
