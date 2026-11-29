package ca.ucalgary.seng696.snowplow.ui;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders every line icon and every agent avatar (all activities, several sizes) in both themes
 * to target/map-render/icons-*.png, so the icon set can be inspected and never fails to paint.
 */
class IconSheetRenderTest {

    @Test
    void everyIconAndAvatarPaints() throws Exception {
        Path out = Path.of("target", "map-render");
        Files.createDirectories(out);
        String[] agents = {"orchestrator", "planner", "hazard-monitor", "weather", "plow-3", "operator"};
        for (boolean dark : new boolean[]{false, true}) {
            BufferedImage img = new BufferedImage(980, 520, BufferedImage.TYPE_INT_RGB);
            SwingUtilities.invokeAndWait(() -> {
                Theme.install();
                Theme.setDark(dark);
                Theme.Palette p = Theme.p();
                Graphics2D g = img.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(p.surface());
                g.fillRect(0, 0, img.getWidth(), img.getHeight());
                g.setFont(Theme.font(Font.PLAIN, 10f));
                int i = 0;
                for (Icons.Glyph glyph : Icons.Glyph.values()) {
                    int x = 20 + (i % 12) * 80;
                    int y = 20 + (i / 12) * 70;
                    Icons.paint(g, glyph, x, y, 28, p.ink());
                    g.setColor(p.ink2());
                    g.drawString(glyph.name(), x - 4, y + 44);
                    i++;
                }
                int y0 = 300;
                for (int a = 0; a < agents.length; a++) {
                    int x = 50 + a * 150;
                    AgentAvatar.paint(g, agents[a], x, y0, 64, AgentAvatar.Activity.ACTIVE, 0);
                    AgentAvatar.paint(g, agents[a], x + 60, y0, 36, AgentAvatar.Activity.IDLE, 0);
                    AgentAvatar.paint(g, agents[a], x, y0 + 90, 30, AgentAvatar.Activity.FAILED, 0);
                    AgentAvatar.paint(g, agents[a], x + 50, y0 + 90, 20, AgentAvatar.Activity.ACTIVE, 0.8);
                    g.setColor(p.ink2());
                    g.drawString(agents[a], x - 30, y0 + 140);
                }
                AgentAvatar.paintAppMark(g, 880, 280, 64);
                g.dispose();
            });
            Path file = out.resolve("icons-" + (dark ? "dark" : "light") + ".png");
            ImageIO.write(img, "png", file.toFile());
            assertTrue(Files.size(file) > 5000);
        }
        SwingUtilities.invokeAndWait(() -> Theme.setDark(false));
    }
}
