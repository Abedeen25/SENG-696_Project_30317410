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

    static final int ARC = 16;

    Card(LayoutManager layout) {
        super(layout);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
    }

    /** Card with an icon, a title and a muted caption above {@code body}. */
    static Card titled(Icons.Glyph glyph, String title, String caption, JComponent body) {
        Card c = new Card(new BorderLayout(0, 8));
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 13.5f));
        t.setIcon(Icons.icon(glyph, 16, () -> Theme.p().ink2()));
        t.setIconTextGap(8);
        JLabel cap = new JLabel(caption == null ? "" : caption);
        cap.setFont(Theme.font(Font.PLAIN, 11.5f));
        Runnable colors = () -> {
            t.setForeground(Theme.p().ink());
            cap.setForeground(Theme.p().ink2());
        };
        colors.run();
        Theme.onChange(colors);
        JPanel head = new JPanel(new BorderLayout(8, 0));
        head.setOpaque(false);
        head.add(t, BorderLayout.WEST);
        head.add(cap, BorderLayout.EAST);
        head.setBorder(BorderFactory.createEmptyBorder(2, 2, 0, 2));
        c.add(head, BorderLayout.NORTH);
        c.add(body, BorderLayout.CENTER);
        return c;
    }

    /** Card with a small title above {@code body}. */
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
