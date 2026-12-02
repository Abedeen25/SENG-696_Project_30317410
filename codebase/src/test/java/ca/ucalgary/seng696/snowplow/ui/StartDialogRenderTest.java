package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunConfiguration;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The start dialog's content builds and paints off-screen and leaves the configuration alone until Start. */
class StartDialogRenderTest {

    @Test
    void startDialogRendersWithTheConfiguredInputs() throws Exception {
        RunConfiguration cfg = RunConfiguration.load(RunConfiguration.DEFAULT_FILE);
        Path out = Path.of("target", "map-render");
        Files.createDirectories(out);
        AtomicBoolean started = new AtomicBoolean();
        BufferedImage[] img = new BufferedImage[1];
        SwingUtilities.invokeAndWait(() -> {
            Theme.install();
            JPanel p = StartDialog.content(cfg, null, started);
            Dimension d = p.getPreferredSize();
            p.setSize(Math.max(600, d.width), d.height);
            layout(p);
            img[0] = new BufferedImage(p.getWidth(), p.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img[0].createGraphics();
            p.printAll(g);
            g.dispose();
        });
        ImageIO.write(img[0], "png", out.resolve("start-dialog.png").toFile());
        assertTrue(img[0].getHeight() > 300, "all fields laid out");
        assertTrue(!started.get(), "nothing starts without the Start button");
        assertEquals("data/calgary/beltline-district.json", cfg.get("input.network"), "configuration untouched");
    }

    private static void layout(java.awt.Component c) {
        c.doLayout();
        if (c instanceof java.awt.Container k) {
            for (java.awt.Component child : k.getComponents()) {
                layout(child);
            }
        }
    }
}
