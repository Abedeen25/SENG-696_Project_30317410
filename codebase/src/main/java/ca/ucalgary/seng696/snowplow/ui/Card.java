package ca.ucalgary.seng696.snowplow.ui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/** Rounded surface card with a hairline border and an optional title. */
class Card extends JPanel {

    static final int ARC = 18;

    Card(LayoutManager layout) {
        super(layout);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
    }

    /** Card with a small uppercase-free title above {@code body}. */
    static Card titled(String title, JComponent body) {
        Card c = new Card(new BorderLayout(0, 6));
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 13f));
        t.setForeground(Theme.p().ink());
        Theme.onChange(() -> t.setForeground(Theme.p().ink()));
        c.add(t, BorderLayout.NORTH);
        c.add(body, BorderLayout.CENTER);
        return c;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        RoundRectangle2D r = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1, getHeight() - 1, ARC, ARC);
        g.setColor(Theme.p().surface());
        g.fill(r);
        g.setColor(Theme.p().hairline());
        g.draw(r);
        g.dispose();
    }
}
