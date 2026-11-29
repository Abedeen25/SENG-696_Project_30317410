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
import java.awt.geom.RoundRectangle2D;

/**
 * One agent at a glance: avatar with status ring, name and Gaia role, a state chip, message
 * counters and the latest decision. Glows briefly when the agent sends or receives a message.
 */
final class AgentCard extends JComponent {

    static final int HEIGHT = 64;

    private final String agent;
    private final String roles;
    private String state = "Starting";
    private String last = "";
    private int sent;
    private int received;
    private double pulse;
    private boolean selected;
    private boolean hover;

    AgentCard(String agent) {
        this.agent = agent;
        this.roles = SnowVocabulary.gaiaRoles(agent);
        setPreferredSize(new Dimension(280, HEIGHT));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, HEIGHT));
        setMinimumSize(new Dimension(200, HEIGHT));
        setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover = false;
                repaint();
            }
        });
        updateTooltip();
    }

    String agent() {
        return agent;
    }

    /** Highlighted as the agent shown in the property panel. */
    void setSelected(boolean s) {
        if (s != selected) {
            selected = s;
            repaint();
        }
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
                + (last.isEmpty() ? "" : "<br><i>" + esc(last) + "</i>")
                + "<br>↑ " + sent + " sent · ↓ " + received + " received"
                + "<br><span style='color:gray'>click: properties and directions · right-click: quick actions</span></html>");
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
        int h = getHeight() - 4;
        AgentAvatar.Activity act = AgentAvatar.activity(state);

        // row background: transparent, tinted on hover, selection or failure
        RoundRectangle2D row = new RoundRectangle2D.Double(0, 0, w, h, 12, 12);
        Color fill = null;
        if (selected) {
            fill = Theme.mix(p.surface(), p.ask(), p.dark() ? 0.18 : 0.09);
        } else if (act == AgentAvatar.Activity.FAILED) {
            fill = Theme.mix(p.surface(), p.critical(), p.dark() ? 0.14 : 0.06);
        } else if (hover) {
            fill = Theme.mix(p.surface(), p.ink(), p.dark() ? 0.06 : 0.035);
        }
        if (pulse > 0) {
            fill = Theme.mix(fill == null ? p.surface() : fill, p.ask(), 0.06 * pulse);
        }
        if (fill != null) {
            g.setColor(fill);
            g.fill(row);
        }
        if (selected) {
            g.setColor(p.ask());
            g.fill(new RoundRectangle2D.Double(0, 10, 3.5, h - 20, 3.5, 3.5));
        }

        AgentAvatar.paint(g, agent, 30, h / 2.0, 38, act, pulse);

        int x = 60;
        // line 1: name, then state chip on the right
        String chipText = AgentAvatar.shortState(state);
        g.setFont(Theme.font(Font.BOLD, 11f));
        FontMetrics fm = g.getFontMetrics();
        int cw = fm.stringWidth(chipText) + 14;
        int chipX = w - cw - 10;
        Color chip = switch (act) {
            case ACTIVE -> p.good();
            case FAILED -> p.critical();
            case IDLE -> p.ink2();
        };
        g.setColor(Theme.alpha(chip, p.dark() ? 0.22 : 0.11));
        g.fill(new RoundRectangle2D.Double(chipX, 11, cw, 19, 19, 19));
        g.setColor(act == AgentAvatar.Activity.IDLE ? p.ink2() : Theme.mix(chip, p.ink(), p.dark() ? 0.0 : 0.25));
        g.drawString(chipText, chipX + 7, 25);

        g.setColor(p.ink());
        g.setFont(Theme.font(Font.BOLD, 13.5f));
        g.drawString(KpiTile.fit(g, agent, chipX - x - 8), x, 25);

        // line 2: detail, message counters on the right
        g.setFont(Theme.font(Font.PLAIN, 11f));
        g.setColor(p.ink2());
        String counts = "↑" + sent + "  ↓" + received;
        int countsW = g.getFontMetrics().stringWidth(counts);
        g.drawString(counts, w - countsW - 12, 47);
        String detail = state.contains(" · ") ? state.substring(state.indexOf(" · ") + 3) : last;
        g.setFont(Theme.font(Font.PLAIN, 11.5f));
        g.drawString(KpiTile.fit(g, detail, w - x - countsW - 22), x, 47);
        g.dispose();
    }
}
