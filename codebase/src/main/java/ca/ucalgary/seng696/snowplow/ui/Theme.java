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
            Color halo,         // text halo over the map
            boolean highContrast) { // stronger ink and borders, textured status on the map

        Palette(boolean dark, Color surface, Color plane, Color ink, Color ink2, Color axis, Color hairline, Color ask,
                Color answer, Color good, Color warning, Color critical, Color halo) {
            this(dark, surface, plane, ink, ink2, axis, hairline, ask, answer, good, warning, critical, halo, false);
        }
    }

    /** The three themes, in the order the theme button cycles through them. */
    public enum Mode { LIGHT, DARK, CONTRAST }

    public static final Palette LIGHT = new Palette(false,
            Color.WHITE, new Color(0xf3f4f6), new Color(0x111827), new Color(0x6b7280),
            new Color(0xc9ced6), new Color(0xe5e7eb), new Color(0x2563eb), new Color(0x0d9488),
            new Color(0x16a34a), new Color(0xf59e0b), new Color(0xdc2626), new Color(255, 255, 255, 225));

    public static final Palette DARK = new Palette(true,
            new Color(0x181a1f), new Color(0x0f1013), new Color(0xf3f4f6), new Color(0x9ca3af),
            new Color(0x4b5563), new Color(0x2a2e36), new Color(0x3b82f6), new Color(0x14b8a6),
            new Color(0x22c55e), new Color(0xfbbf24), new Color(0xef4444), new Color(24, 26, 31, 225));

    /**
     * High contrast (light): black text, strong borders and darker status colours that keep at
     * least 4.5:1 against white, for projectors, print and low vision. Map lanes add textures.
     */
    public static final Palette CONTRAST = new Palette(false,
            Color.WHITE, Color.WHITE, Color.BLACK, new Color(0x262626), new Color(0x4d4d4d), new Color(0x4d4d4d),
            new Color(0x0037b3), new Color(0x00665a), new Color(0x0a6b1f), new Color(0x8a5300), new Color(0xb00020),
            new Color(255, 255, 255, 245), true);

    private static volatile Palette current = LIGHT;
    private static volatile Mode mode = Mode.LIGHT;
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

    public static Mode mode() {
        return mode;
    }

    /** Switches theme and refreshes every open window. EDT only. */
    public static void setMode(Mode m) {
        mode = m;
        apply(m);
        for (Window w : Window.getWindows()) {
            SwingUtilities.updateComponentTreeUI(w);
        }
        listeners.forEach(Runnable::run);
    }

    /** "light", "dark" or "contrast" (anything else: light). */
    public static Mode parse(String s) {
        if (s == null) {
            return Mode.LIGHT;
        }
        return switch (s.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "dark" -> Mode.DARK;
            case "contrast", "high-contrast", "highcontrast" -> Mode.CONTRAST;
            default -> Mode.LIGHT;
        };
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
        apply(mode);
    }

    /** Switches light/dark and refreshes every open window. EDT only. */
    public static void setDark(boolean dark) {
        setMode(dark ? Mode.DARK : Mode.LIGHT);
    }

    public static void onChange(Runnable r) {
        listeners.add(r);
    }

    private static void apply(Mode m) {
        boolean dark = m == Mode.DARK;
        current = switch (m) {
            case DARK -> DARK;
            case CONTRAST -> CONTRAST;
            default -> LIGHT;
        };
        // accent and neutral steps for every standard Swing component
        java.util.Map<String, String> extra = new java.util.HashMap<>();
        extra.put("@accentColor", hex(current.ask()));
        extra.put("@background", hex(current.plane()));
        FlatLaf.setGlobalExtraDefaults(extra);
        try {
            UIManager.setLookAndFeel(dark ? new FlatDarkLaf() : new FlatLightLaf());
        } catch (Exception e) {
            // keep the current look and feel
        }
        java.awt.Color hair = current.hairline();
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 10);
        UIManager.put("ToggleButton.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("Component.innerFocusWidth", 0);
        UIManager.put("Button.borderColor", hair);
        UIManager.put("Button.background", current.surface());
        UIManager.put("Button.hoverBackground", mix(current.surface(), current.ask(), 0.06));
        UIManager.put("Button.pressedBackground", mix(current.surface(), current.ask(), 0.12));
        UIManager.put("Component.borderColor", hair);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.track", current.surface());
        UIManager.put("ScrollPane.border", javax.swing.BorderFactory.createLineBorder(hair));
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabHeight", 38);
        UIManager.put("TabbedPane.tabType", "underlined");
        UIManager.put("TabbedPane.underlineColor", current.ask());
        UIManager.put("TabbedPane.inactiveUnderlineColor", current.axis());
        UIManager.put("TabbedPane.tabSelectionHeight", 2);
        UIManager.put("TabbedPane.contentSeparatorHeight", 1);
        UIManager.put("TabbedPane.contentAreaColor", hair);
        UIManager.put("TabbedPane.selectedBackground", null);
        UIManager.put("TabbedPane.hoverColor", mix(current.plane(), current.ink(), 0.04));
        UIManager.put("TabbedPane.selectedForeground", current.ink());
        UIManager.put("TabbedPane.foreground", current.ink2());
        UIManager.put("TabbedPane.tabInsets", new java.awt.Insets(4, 12, 4, 12));
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.gridColor", hair);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
        UIManager.put("Table.rowHeight", 26);
        UIManager.put("Table.selectionBackground", mix(current.surface(), current.ask(), current.dark() ? 0.28 : 0.14));
        UIManager.put("Table.selectionForeground", current.ink());
        UIManager.put("Table.selectionInactiveBackground", mix(current.surface(), current.ask(), current.dark() ? 0.2 : 0.09));
        UIManager.put("Table.selectionInactiveForeground", current.ink());
        UIManager.put("TableHeader.background", current.surface());
        UIManager.put("TableHeader.foreground", current.ink2());
        UIManager.put("TableHeader.separatorColor", current.surface());
        UIManager.put("TableHeader.bottomSeparatorColor", hair);
        UIManager.put("TableHeader.height", 28);
        UIManager.put("SplitPane.dividerSize", 8);
        UIManager.put("SplitPaneDivider.gripColor", current.axis());
        UIManager.put("Slider.trackWidth", 3);
        UIManager.put("Slider.thumbSize", new java.awt.Dimension(14, 14));
        UIManager.put("ToolTip.border", javax.swing.BorderFactory.createEmptyBorder(6, 8, 6, 8));
        UIManager.put("Panel.background", current.plane());
        if (current.highContrast()) {
            UIManager.put("Component.focusWidth", 2);
            UIManager.put("Component.borderColor", Color.BLACK);
            UIManager.put("Button.borderColor", Color.BLACK);
            UIManager.put("Table.gridColor", new Color(0x808080));
            UIManager.put("Label.foreground", Color.BLACK);
            UIManager.put("TabbedPane.foreground", Color.BLACK);
            UIManager.put("TabbedPane.underlineColor", Color.BLACK);
            UIManager.put("TabbedPane.tabSelectionHeight", 3);
            UIManager.put("ScrollPane.border", javax.swing.BorderFactory.createLineBorder(Color.BLACK));
        }
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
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
