package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunConfiguration;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Start dialog: choose the district, the storm, the fleet, the allocation policy, the pace, the
 * theme and an optional operator script before the agents start. Shown when the window is used
 * and the command line chose no inputs; {@code --no-dialog} skips it. It only fills in
 * {@link RunConfiguration} keys, exactly as the command-line options would.
 */
public final class StartDialog {

    /** A labelled choice backed by a file path (or "browse" when path is null). */
    private record Choice(String label, String path) {
        @Override
        public String toString() {
            return label;
        }
    }

    private StartDialog() {
    }

    /** Shows the dialog on the Swing thread. Returns false when the user quits. */
    public static boolean ask(RunConfiguration cfg) {
        AtomicBoolean start = new AtomicBoolean();
        try {
            SwingUtilities.invokeAndWait(() -> start.set(show(cfg)));
        } catch (Exception e) {
            throw new IllegalStateException("cannot show the start dialog", e);
        }
        return start.get();
    }

    private static boolean show(RunConfiguration cfg) {
        Theme.install();
        Theme.Mode configured = Theme.parse(cfg.get("ui.theme"));
        if (configured != Theme.Mode.LIGHT) {
            Theme.setMode(configured);
        }
        JDialog d = new JDialog((java.awt.Frame) null, "Snow Plowing MAS — start a run", true);
        d.setIconImages(AgentAvatar.appIcons());
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        AtomicBoolean start = new AtomicBoolean();
        d.setContentPane(content(cfg, d, start));
        d.pack();
        d.setMinimumSize(new Dimension(600, d.getHeight()));
        d.setLocationRelativeTo(null);
        d.setVisible(true); // modal: returns when closed
        return start.get();
    }

    /**
     * The dialog's content. {@code d} may be null (an off-screen preview): file browsing and
     * closing are then no-ops.
     */
    static JPanel content(RunConfiguration cfg, JDialog d, AtomicBoolean start) {
        Theme.Mode configured = Theme.parse(cfg.get("ui.theme"));

        JComboBox<Choice> network = combo(
                new Choice("Calgary Beltline — 288 streets, real names", "data/calgary/beltline-district.json"),
                new Choice("5 × 5 test grid — 72 streets (tests, experiments)", "data/sample/district-grid.json"),
                new Choice("Other network file…", null));
        JComboBox<Choice> scenario = new JComboBox<>();
        JComboBox<Choice> fleet = combo(
                new Choice("6 plows", "data/sample/fleet-6.json"),
                new Choice("3 plows", "data/sample/fleet-3.json"),
                new Choice("Other fleet file…", null));
        JComboBox<String> policy = new JComboBox<>(new String[]{"adaptive repair", "fixed assignments (baseline)"});
        JSpinner pace = new JSpinner(new SpinnerNumberModel(cfg.getLong("clock.tickWallMillis") / 1000.0, 0.0, 3.0, 0.1));
        JComboBox<String> theme = new JComboBox<>(new String[]{"Light", "Dark", "High contrast"});
        JComboBox<Choice> operator = combo(new Choice("None — direct the agents live", ""),
                new Choice("Operator acceptance script (test grid)", "data/test/operator-directives.json"),
                new Choice("Other operator script…", null));

        Runnable scenarios = () -> {
            Choice n = (Choice) network.getSelectedItem();
            scenario.removeAllItems();
            String dir = n != null && n.path() != null && n.path().startsWith("data/sample") ? "data/sample" : "data/calgary";
            scenario.addItem(new Choice("Six-hour storm with three disruptions", dir + "/storm-6h.json"));
            scenario.addItem(new Choice("Same storm without disruptions (control)", dir + "/calm-6h.json"));
            scenario.addItem(new Choice("Other scenario file…", null));
        };
        select(network, cfg.get("input.network"));
        scenarios.run();
        select(scenario, cfg.get("input.scenario"));
        select(fleet, cfg.get("input.fleet"));
        policy.setSelectedIndex("fixed".equalsIgnoreCase(cfg.get("allocation.policy")) ? 1 : 0);
        theme.setSelectedIndex(configured.ordinal());
        network.addActionListener(e -> {
            browseIfNeeded(d, network, "network");
            scenarios.run();
        });
        scenario.addActionListener(e -> browseIfNeeded(d, scenario, "storm scenario"));
        fleet.addActionListener(e -> browseIfNeeded(d, fleet, "fleet"));
        operator.addActionListener(e -> browseIfNeeded(d, operator, "operator script"));
        theme.addActionListener(e -> {
            Theme.setMode(Theme.Mode.values()[theme.getSelectedIndex()]);
            if (d != null) {
                d.pack();
            }
        });

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        int row = 0;
        row = field(form, row, "District", network, "the street network the plows clear");
        row = field(form, row, "Storm", scenario, "snowfall and scripted disruptions");
        row = field(form, row, "Fleet", fleet, "identical trucks starting at the depot");
        row = field(form, row, "Allocation", policy, "adaptive repair re-plans after disruptions; the baseline does not");
        row = field(form, row, "Pace", withUnit(pace, "s per tick"), "wall time per simulated minute (0 = full speed); "
                + "the slider in the window changes it later");
        row = field(form, row, "Theme", theme, "can be changed in the window");
        field(form, row, "Operator script", operator, "directives to replay; you can still add your own");

        JComponent header = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0;
                g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                AgentAvatar.paintAppMark(g, 0, 4, 44);
                g.setColor(Theme.p().ink());
                g.setFont(Theme.font(Font.BOLD, 19f));
                g.drawString("Snow Plowing MAS", 58, 24);
                g.setColor(Theme.p().ink2());
                g.setFont(Theme.font(Font.PLAIN, 12.5f));
                g.drawString("Multi-agent snow plowing for Calgary · choose what to run", 58, 44);
            }
        };
        header.setPreferredSize(new Dimension(520, 56));

        JButton go = new JButton("Start run", Icons.icon(Icons.Glyph.PLAY, 14));
        go.putClientProperty("JButton.buttonType", "roundRect");
        go.setFont(Theme.font(Font.BOLD, 13f));
        JButton quit = new JButton("Quit");
        quit.putClientProperty("JButton.buttonType", "roundRect");
        JLabel error = new JLabel(" ");
        error.setForeground(Theme.p().critical());
        go.addActionListener(e -> {
            List<String> missing = new ArrayList<>();
            for (JComboBox<Choice> c : List.of(network, scenario, fleet)) {
                Choice ch = (Choice) c.getSelectedItem();
                if (ch == null || ch.path() == null || !Files.isRegularFile(Path.of(ch.path()))) {
                    missing.add(ch == null ? "?" : ch.label());
                }
            }
            if (!missing.isEmpty()) {
                error.setText("✕ choose existing files for: " + String.join(", ", missing));
                return;
            }
            cfg.set("input.network", ((Choice) network.getSelectedItem()).path());
            cfg.set("input.scenario", ((Choice) scenario.getSelectedItem()).path());
            cfg.set("input.fleet", ((Choice) fleet.getSelectedItem()).path());
            cfg.set("allocation.policy", policy.getSelectedIndex() == 1 ? "fixed" : "adaptive");
            cfg.set("clock.tickWallMillis", String.valueOf(Math.round(((Number) pace.getValue()).doubleValue() * 1000)));
            cfg.set("ui.theme", Theme.Mode.values()[theme.getSelectedIndex()].name().toLowerCase(Locale.ROOT));
            Choice op = (Choice) operator.getSelectedItem();
            cfg.set("operator.script", op == null || op.path() == null ? "" : op.path());
            start.set(true);
            if (d != null) {
                d.dispose();
            }
        });
        quit.addActionListener(e -> {
            if (d != null) {
                d.dispose();
            }
        });
        if (d != null) {
            d.getRootPane().setDefaultButton(go);
        }

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(quit);
        buttons.add(go);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(error, BorderLayout.WEST);
        south.add(buttons, BorderLayout.EAST);

        Card body = new Card(new BorderLayout(0, 14));
        body.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        body.add(header, BorderLayout.NORTH);
        body.add(form, BorderLayout.CENTER);
        body.add(south, BorderLayout.SOUTH);
        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        root.add(body);
        return root;
    }

    @SafeVarargs
    private static <T> JComboBox<T> combo(T... items) {
        return new JComboBox<>(items);
    }

    private static void select(JComboBox<Choice> box, String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        for (int i = 0; i < box.getItemCount(); i++) {
            if (path.equals(box.getItemAt(i).path())) {
                box.setSelectedIndex(i);
                return;
            }
        }
        box.insertItemAt(new Choice(Path.of(path).getFileName().toString(), path), 0);
        box.setSelectedIndex(0);
    }

    /** "Other … file…" opens a file chooser; the chosen file becomes a new selected entry. */
    private static void browseIfNeeded(JDialog owner, JComboBox<Choice> box, String what) {
        Choice c = (Choice) box.getSelectedItem();
        if (c == null || c.path() != null || owner == null) {
            return;
        }
        JFileChooser fc = new JFileChooser(Path.of("data").toFile());
        fc.setDialogTitle("Choose a " + what + " (JSON)");
        fc.setFileFilter(new FileNameExtensionFilter("JSON files", "json"));
        if (fc.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) {
            Path chosen = fc.getSelectedFile().toPath().toAbsolutePath();
            Path here = Path.of("").toAbsolutePath();
            String p = chosen.startsWith(here) ? here.relativize(chosen).toString() : chosen.toString();
            Choice added = new Choice(chosen.getFileName().toString(), p);
            box.insertItemAt(added, 0);
            box.setSelectedItem(added);
        } else {
            box.setSelectedIndex(0);
        }
    }

    private static int field(JPanel form, int row, String label, JComponent input, String help) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(5, 0, 0, 14);
        c.anchor = GridBagConstraints.WEST;
        JLabel l = new JLabel(label);
        l.setFont(Theme.font(Font.BOLD, 12.5f));
        form.add(l, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(5, 0, 0, 0);
        form.add(input, c);
        c.gridy = row + 1;
        c.insets = new Insets(1, 2, 4, 0);
        JLabel h = new JLabel(help);
        h.setFont(Theme.font(Font.PLAIN, 11f));
        h.setForeground(Theme.p().ink2());
        form.add(h, c);
        return row + 2;
    }

    private static JComponent withUnit(JComponent c, String unit) {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        c.setMaximumSize(new Dimension(90, 30));
        p.add(c);
        p.add(Box.createHorizontalStrut(8));
        p.add(new JLabel(unit));
        p.add(Box.createHorizontalGlue());
        return p;
    }
}
