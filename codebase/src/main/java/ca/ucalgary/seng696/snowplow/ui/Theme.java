package ca.ucalgary.seng696.snowplow.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.fonts.inter.FlatInterFont;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Light and dark palettes for every custom-painted component, plus the FlatLaf look and feel.
 *
 * <p>Colours follow the reference data-viz palette: neutral ink steps for structure, one series
 * blue for "asking" traffic and selected routes, series aqua for answers, and reserved status
 * colours (good / warning / critical) that always appear with an icon or label. Dark values are
 * their own steps for the dark surface, not an inverted light palette.</p>
 */
public final class Theme {

    /** Colour roles used by the custom components. */
    public record Palette(
            boolean dark,
            Color surface,      // card / chart surface
            Color plane,        // page background behind cards
            Color ink,          // primary text and class-1 streets
            Color ink2,         // secondary text and class-2 streets
            Color axis,         // connectors, idle rings, node dots
            Color hairline,     // card borders and dividers
            Color ask,          // series 1: requests, CFPs, subscriptions, selected route
            Color answer,       // series 3: informs, agrees, accepts
            Color good,         // status good: serviced, done
            Color warning,      // status warning
            Color critical,     // status critical: failed, blocked, refusals
            Color halo) {       // text halo over the map
    }

    public static final Palette LIGHT = new Palette(false,
            Color.WHITE, new Color(0xf4f5f7), new Color(0x191919), new Color(0x666666),
            new Color(0xc2c2c2), new Color(0xe7e7e7), new Color(0x257de0), new Color(0x00b894),
            new Color(0x0aac23), new Color(0xfbb315), new Color(0xdc3c3d), new Color(255, 255, 255, 220));

    public static final Palette DARK = new Palette(true,
            new Color(0x1f2023), new Color(0x141517), new Color(0xefefef), new Color(0x9c9c9c),
            new Color(0x474747), new Color(0x303030), new Color(0x338ced), new Color(0x00a888),
            new Color(0x0aac23), new Color(0xfbb315), new Color(0xdc3c3d), new Color(31, 32, 35, 220));

    private static volatile Palette current = LIGHT;
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static boolean fontsInstalled;

    private Theme() {
    }

    public static Palette p() {
        return current;
    }

    public static boolean isDark() {
        return current.dark();
    }

    /** Installs FlatLaf (light) and the Inter font. Safe without a display. */
    public static void install() {
        if (!fontsInstalled) {
            try {
                FlatInterFont.install();
                FlatLaf.setPreferredFontFamily(FlatInterFont.FAMILY);
            } catch (RuntimeException e) {
                // fall back to the platform font
            }
            fontsInstalled = true;
        }
        apply(false);
    }

    /** Switches light/dark and refreshes every open window. EDT only. */
    public static void setDark(boolean dark) {
        apply(dark);
        for (Window w : Window.getWindows()) {
            SwingUtilities.updateComponentTreeUI(w);
        }
        listeners.forEach(Runnable::run);
    }

    public static void onChange(Runnable r) {
        listeners.add(r);
    }

    private static void apply(boolean dark) {
        current = dark ? DARK : LIGHT;
        UIManager.put("Component.arc", 12);
        UIManager.put("Button.arc", 999);
        UIManager.put("ToggleButton.arc", 999);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabHeight", 34);
        UIManager.put("TabbedPane.selectedBackground", current.surface());
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
        UIManager.put("Table.rowHeight", 24);
        UIManager.put("SplitPane.dividerSize", 6);
        UIManager.put("Panel.background", current.plane());
        try {
            UIManager.setLookAndFeel(dark ? new FlatDarkLaf() : new FlatLightLaf());
        } catch (Exception e) {
            // keep the current look and feel
        }
        UIManager.put("Panel.background", current.plane());
    }

    // ---- helpers ---------------------------------------------------------------------------

    public static Font font(int style, float size) {
        Font base = UIManager.getFont("Label.font");
        if (base == null) {
            base = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
        }
        return base.deriveFont(style, size);
    }

    /** {@code c} with alpha 0..1. */
    public static Color alpha(Color c, double a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(255 * Math.max(0, Math.min(1, a))));
    }

    /** Linear blend of two colours, t in 0..1. */
    public static Color mix(Color a, Color b, double t) {
        t = Math.max(0, Math.min(1, t));
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
