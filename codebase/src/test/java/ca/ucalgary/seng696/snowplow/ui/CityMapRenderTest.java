package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders the city map off-screen (no display needed) for both networks, at three zoom levels and
 * in both themes, and checks that the basemap and street names loaded. The PNGs are written to
 * target/map-render/ for inspection.
 */
class CityMapRenderTest {

    @Test
    void rendersBothNetworksInBothThemes() throws Exception {
        Path out = Path.of("target", "map-render");
        Files.createDirectories(out);
        String[][] nets = {{"beltline", "data/calgary/beltline-district.json", "data/calgary/storm-6h.json"},
                {"grid", "data/sample/district-grid.json", "data/sample/storm-6h.json"}};
        for (String[] n : nets) {
            InputBundle in = InputLoader.load(Path.of(n[1]), Path.of("data/sample/fleet-3.json"), Path.of(n[2]));
            assertFalse(in.network().basemap().isEmpty(), n[0] + " has a basemap");
            assertTrue(in.network().street(1).name() != null, n[0] + " has street names");
            World world = new World(in);
            world.openEvent("event-01", 0);       // lanes show snow, shaded by depth
            world.addSnow(4.0, 2.0, 1);
            for (Theme.Mode mode : Theme.Mode.values()) {
                boolean dark = mode == Theme.Mode.DARK;
                for (double zoom : mode == Theme.Mode.CONTRAST ? new double[]{1.0} : new double[]{1.0, 0.45, 3.0}) {
                    BufferedImage img = new BufferedImage(1100, 760, BufferedImage.TYPE_INT_RGB);
                    SwingUtilities.invokeAndWait(() -> {
                        Theme.install();
                        Theme.setMode(mode);
                        DistrictMapView map = new DistrictMapView(in.network(), world);
                        map.setSize(1100, 760);
                        map.setZoom(zoom);
                        Graphics2D g = img.createGraphics();
                        map.paint(g);
                        g.dispose();
                    });
                    ImageIO.write(img, "png", out.resolve(n[0] + ("-" + mode.name().toLowerCase()) + "-z" + zoom + ".png").toFile());
                }
            }
        }
        SwingUtilities.invokeAndWait(() -> Theme.setDark(false));
    }
}
