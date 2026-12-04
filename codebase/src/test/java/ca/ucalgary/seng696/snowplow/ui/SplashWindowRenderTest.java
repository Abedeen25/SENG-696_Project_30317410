package ca.ucalgary.seng696.snowplow.ui;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The splash paints off-screen in every theme, its progress shows, and it never opens without a display. */
class SplashWindowRenderTest {

    @Test
    void splashRendersInEveryThemeAndShowsProgress() throws Exception {
        Path out = Path.of("target", "map-render");
        Files.createDirectories(out);
        BufferedImage early = SplashWindow.render(Theme.Mode.LIGHT, "Loading the interface…", 0.1);
        BufferedImage late = SplashWindow.render(Theme.Mode.LIGHT, "Starting plow-4 (9 of 11)", 0.8);
        BufferedImage contrast = SplashWindow.render(Theme.Mode.CONTRAST, "Starting the JADE platform…", 0.6);
        ImageIO.write(early, "png", out.resolve("splash-early.png").toFile());
        ImageIO.write(late, "png", out.resolve("splash.png").toFile());
        ImageIO.write(contrast, "png", out.resolve("splash-contrast.png").toFile());

        assertEquals(SplashWindow.W, late.getWidth());
        assertEquals(SplashWindow.H, late.getHeight());
        // the progress bar is filled at 80 % but not at 10 %
        int x = (int) (36 + (SplashWindow.W - 72) * 0.5);
        int y = SplashWindow.H - 42;
        assertNotEquals(early.getRGB(x, y), late.getRGB(x, y), "progress bar advances");
        assertEquals(0xffffffff, contrast.getRGB(SplashWindow.W / 2, 4) | 0xff000000, "high contrast is on white");
    }

    @Test
    void noSplashWithoutADisplay() {
        // the test JVM runs headless (pom: java.awt.headless=true)
        assertNull(SplashWindow.open(Theme.Mode.LIGHT));
    }
}
