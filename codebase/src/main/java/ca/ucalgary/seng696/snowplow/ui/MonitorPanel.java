package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivitySink;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityType;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.simulation.ClockService;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.imageio.ImageIO;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Live monitor of what the agents are doing: one row per agent (role, state, last decision,
 * message counts), the ACL message feed, the decision log and the simulated clock.
 *
 * <p>It is just another {@link ActivitySink}: it shows exactly the records that go to the
 * CSV log and SQLite store, nothing more. {@link MonitorFrame} puts it in a window; it can
 * also be rendered off-screen to a PNG ({@link #writeSnapshot}).</p>
 */
public final class MonitorPanel extends JPanel implements ActivitySink {

    private static final int MAX_ROWS = 5000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
            .withZone(ZoneId.systemDefault());
    private static final Map<String, Color> PERFORMATIVE_COLORS = Map.ofEntries(
            Map.entry("REQUEST", new Color(0x1f5fbf)), Map.entry("CFP", new Color(0x1f5fbf)),
            Map.entry("SUBSCRIBE", new Color(0x6a3fb5)), Map.entry("PROPOSE", new Color(0xb36200)),
            Map.entry("AGREE", new Color(0x0f7f7f)), Map.entry("INFORM", new Color(0x2e7d32)),
            Map.entry("ACCEPT-PROPOSAL", new Color(0x2e7d32)),
            Map.entry("REFUSE", new Color(0xc62828)), Map.entry("FAILURE", new Color(0xc62828)),
            Map.entry("REJECT-PROPOSAL", new Color(0xc62828)), Map.entry("NOT-UNDERSTOOD", new Color(0xc62828)));

    private final RunContext ctx;
    private final ClockService clock;

    private final AgentTableModel agents;
    private final RowTableModel<ActivityEvent> messages;
    private final RowTableModel<ActivityEvent> decisions;
    private final TableRowSorter<RowTableModel<ActivityEvent>> messageSorter;
    private final JTable messageTable;
    private final JTable decisionTable;
    private final JTextArea detail = new JTextArea();
    private final DistrictMapView map;
    private final RouteBoardTableModel routes;
    private final JTable routeTable;
    private final JLabel routesTitle = new JLabel();
    private final JTabbedPane tabs = new JTabbedPane();

    private final JLabel clockValue = value("–");
    private final JLabel eventValue = value("Monitoring");
    private final JLabel demandValue = value("0 / 0");
    private final JLabel snowValue = value("0.0 cm");
    private final JLabel boardValue = value("no plan");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel status = new JLabel(" ");
    private final JToggleButton pause = new JToggleButton("Pause");
    private final JCheckBox showPlatform = new JCheckBox("DF/AMS");
    private final JCheckBox showRoutineWeather = new JCheckBox("Routine weather");
    private final JCheckBox follow = new JCheckBox("Follow", true);

    /** Creates the panel on the Swing thread. */
    public static MonitorPanel create(RunContext ctx, Path runDir) {
        MonitorPanel[] holder = new MonitorPanel[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                lookAndFeel();
                holder[0] = new MonitorPanel(ctx, runDir);
            });
        } catch (Exception e) {
            throw new IllegalStateException("cannot create monitor panel", e);
        }
        return holder[0];
    }

    static void lookAndFeel() {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return; // Nimbus queries the mouse position, which fails without a display
        }
        try {
            for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                if ("Nimbus".equals(info.getName())) {
                    UIManager.setLookAndFeel(info.getClassName());
                    return;
                }
            }
        } catch (Exception ignored) {
            // default look and feel is fine
        }
    }

    private MonitorPanel(RunContext ctx, Path runDir) {
        super(new BorderLayout(0, 6));
        this.ctx = ctx;
        this.clock = ctx.clock();

        agents = new AgentTableModel(ctx.agentNames());
        messages = new RowTableModel<>(MAX_ROWS,
                new String[]{"Tick", "From", "To", "Performative", "Protocol", "Conversation", "Content"},
                List.<Function<ActivityEvent, Object>>of(
                        ActivityEvent::tick, ActivityEvent::agent,
                        ActivityEvent::counterpart, ActivityEvent::performative, ActivityEvent::protocol,
                        ActivityEvent::conversationId, ActivityEvent::summary));
        decisions = new RowTableModel<>(MAX_ROWS,
                new String[]{"Tick", "Type", "Agent", "What happened"},
                List.<Function<ActivityEvent, Object>>of(
                        ActivityEvent::tick, e -> e.type().name(), ActivityEvent::agent, ActivityEvent::summary));

        JTable agentTable = new JTable(agents);
        agentTable.setFillsViewportHeight(true);
        agentTable.setDefaultRenderer(String.class, new AgentRenderer());
        widths(agentTable, 110, 190, 280, 540, 45, 45);

        messageTable = new JTable(messages);
        messageSorter = new TableRowSorter<>(messages);
        messageTable.setRowSorter(messageSorter);
        messageTable.setFillsViewportHeight(true);
        messageTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        messageTable.getColumnModel().getColumn(3).setCellRenderer(new PerformativeRenderer());
        widths(messageTable, 38, 105, 105, 115, 105, 160, 420);
        messageTable.getSelectionModel().addListSelectionListener(ev -> {
            int view = messageTable.getSelectedRow();
            if (!ev.getValueIsAdjusting() && view >= 0) {
                showDetail(messages.row(messageTable.convertRowIndexToModel(view)));
            }
        });
        applyPlatformFilter();

        decisionTable = new JTable(decisions);
        decisionTable.setFillsViewportHeight(true);
        decisionTable.setDefaultRenderer(Object.class, new DecisionRenderer());
        widths(decisionTable, 45, 90, 110, 600);

        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        detail.setText("Select a message to see its full envelope and FIPA-SL content.");

        JSplitPane messagePane = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                titled("ACL messages", scroll(messageTable)),
                titled("Message detail", new JScrollPane(detail)));
        messagePane.setResizeWeight(0.75);

        // District map + route board: selecting a package draws its route on the map.
        map = new DistrictMapView(ctx.world().network(), ctx.world());
        routes = new RouteBoardTableModel(ctx.world().network());
        routeTable = new JTable(routes);
        routeTable.setFillsViewportHeight(true);
        routeTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        widths(routeTable, 120, 45, 55, 50, 90, 70, 70, 80, 80);
        routeTable.getSelectionModel().addListSelectionListener(ev -> {
            if (!ev.getValueIsAdjusting()) {
                int row = routeTable.getSelectedRow();
                map.setSelectedPackage(row < 0 ? null : routes.row(routeTable.convertRowIndexToModel(row)));
            }
        });
        routesTitle.setText("Route board \u2014 no plan yet");
        JPanel routePanel = new JPanel(new BorderLayout(0, 2));
        routePanel.add(routesTitle, BorderLayout.NORTH);
        routePanel.add(scroll(routeTable), BorderLayout.CENTER);
        JSplitPane mapPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, map, routePanel);
        mapPane.setResizeWeight(0.78);
        mapPane.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        tabs.addTab("District map", mapPane);
        tabs.addTab("ACL messages", messagePane);
        JSplitPane lower = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, tabs,
                titled("Decisions and lifecycle", scroll(decisionTable)));
        lower.setResizeWeight(0.62);
        JScrollPane agentScroll = scroll(agentTable);
        Dimension agentSize = new Dimension(1200, 30 + 18 * ctx.agentNames().size());
        agentScroll.setPreferredSize(agentSize);
        agentScroll.setMinimumSize(new Dimension(200, agentSize.height)); // never squeezed by the map
        JSplitPane center = new JSplitPane(JSplitPane.VERTICAL_SPLIT, titled("Agents", agentScroll), lower);
        center.setResizeWeight(0.0);

        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        add(header(), BorderLayout.NORTH);
        add(center, BorderLayout.CENTER);
        status.setText("Logging to " + runDir.resolve("events.csv") + "  ·  "
                + ctx.config().get("output.dir") + "/snowplow.db");
        add(status, BorderLayout.SOUTH);
    }

    String title() {
        return "Snow Plowing MAS — " + ctx.runId();
    }

    private JComponent header() {
        JLabel title = new JLabel("Multi-Agent Snow Plowing Planner — " + ctx.inputs().network().name());
        title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
        JLabel sub = new JLabel(String.format("%s  ·  %d plows  ·  scenario '%s'  ·  seed %d",
                ctx.runId(), ctx.inputs().fleet().size(), ctx.inputs().scenario().name(),
                ctx.inputs().scenario().seed()));
        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(title);
        titles.add(sub);

        JSlider speed = new JSlider(0, 1000, (int) Math.min(1000, clock.tickWallMillis()));
        speed.setPreferredSize(new Dimension(110, speed.getPreferredSize().height));
        JLabel speedLabel = new JLabel(clock.tickWallMillis() + " ms/tick");
        speed.addChangeListener(e -> {
            clock.setTickWallMillis(speed.getValue());
            speedLabel.setText(speed.getValue() + " ms/tick");
        });
        pause.addActionListener(e -> {
            clock.setPaused(pause.isSelected());
            pause.setText(pause.isSelected() ? "Resume" : "Pause");
        });
        showPlatform.addActionListener(e -> applyPlatformFilter());
        showRoutineWeather.addActionListener(e -> applyPlatformFilter());

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.add(pause);
        controls.add(new JLabel("Speed"));
        controls.add(speed);
        controls.add(speedLabel);
        controls.add(new JLabel("Show:"));
        controls.add(showRoutineWeather);
        controls.add(showPlatform);
        controls.add(follow);

        JPanel top = new JPanel(new BorderLayout());
        top.add(titles, BorderLayout.WEST);
        top.add(controls, BorderLayout.EAST);

        JPanel stats = new JPanel(new GridLayout(1, 5, 8, 0));
        stats.add(stat("Simulated clock", clockValue));
        stats.add(stat("Snow event (Orchestrator)", eventValue));
        stats.add(stat("Service demands done / total", demandValue));
        stats.add(stat("Route board", boardValue));
        stats.add(stat("Snow fallen", snowValue));

        progress.setMaximum(Math.max(1, clock.lastTick()));
        progress.setStringPainted(true);
        progress.setString("waiting for agents");

        JPanel header = new JPanel(new BorderLayout(0, 6));
        header.add(top, BorderLayout.NORTH);
        header.add(stats, BorderLayout.CENTER);
        header.add(progress, BorderLayout.SOUTH);
        return header;
    }

    // ---- ActivitySink ---------------------------------------------------------------------

    @Override
    public void accept(ActivityEvent e) {
        SwingUtilities.invokeLater(() -> apply(e));
    }

    private void apply(ActivityEvent e) {
        switch (e.type()) {
            case TICK -> {
                clockValue.setText(String.format("tick %d / %d  ·  %s", e.tick(), clock.lastTick(),
                        clock.clockText(e.tick())));
                progress.setValue(e.tick());
                progress.setString(clock.clockText(e.tick()) + " of " + clock.clockText(clock.lastTick() + 1));
                demandValue.setText(ctx.world().ledger().completedCount() + " / " + ctx.world().ledger().size());
                snowValue.setText(String.format("%.1f cm", ctx.world().totalSnowfallCm()));
                updateBoard();
                refreshRoutes();
                map.repaint();
            }
            case AGENT_STATE -> {
                agents.setState(e.agent(), e.summary());
                if (e.agent() != null && e.agent().startsWith(SnowVocabulary.PLOW_PREFIX)) {
                    map.repaint();
                }
                if (SnowVocabulary.AGENT_ORCHESTRATOR.equals(e.agent())) {
                    eventValue.setText(e.summary());
                }
            }
            case MESSAGE -> {
                agents.countSent(e.agent());
                agents.countReceived(e.counterpart());
                messages.add(e);
                if (follow.isSelected()) {
                    scrollToEnd(messageTable);
                }
            }
            case DECISION, LIFECYCLE, ERROR -> {
                agents.setLastActivity(e.agent(), e.summary());
                if (SnowVocabulary.AGENT_ORCHESTRATOR.equals(e.agent())) {
                    updateBoard();
                    refreshRoutes(); // a new plan may have been published
                }
                decisions.add(e);
                if (follow.isSelected()) {
                    scrollToEnd(decisionTable);
                }
            }
        }
    }

    /** Pulls the route board into the table; selects the first package of a new plan. */
    private void refreshRoutes() {
        String keep = map.selectedPackage() == null ? null : map.selectedPackage().packageId();
        boolean newPlan = routes.refresh(ctx.world().routeBoard());
        routesTitle.setText("Route board \u2014 " + routes.planLabel()
                + (routes.getRowCount() > 0 ? "  \u00b7  select a package to draw its route" : ""));
        if (newPlan) {
            int select = 0;
            for (int i = 0; i < routes.getRowCount(); i++) {
                if (routes.row(i).packageId().equals(keep)) {
                    select = i;
                }
            }
            if (routes.getRowCount() > 0) {
                routeTable.setRowSelectionInterval(select, select);
            } else {
                map.setSelectedPackage(null);
            }
        }
    }

    private void updateBoard() {
        RouteBoard board = ctx.world().routeBoard();
        if (board.planId() != null) {
            boardValue.setText(String.format("%s \u00b7 %d pkgs \u00b7 %d awarded", board.planId(),
                    board.packages().size(), board.count(RouteBoard.PackageStatus.AWARDED)));
        }
    }

    /** Called when the run is over. */
    public void runFinished(String outcome) {
        SwingUtilities.invokeLater(() -> {
            updateBoard();
            pause.setEnabled(false);
            progress.setString("finished — " + outcome);
        });
    }

    void setStatusSuffix(String suffix) {
        status.setText(status.getText() + suffix);
    }

    /**
     * Renders the panel off-screen to PNGs (works without a display), one per tab:
     * {@code name.png} shows the district map, {@code name-messages.png} the ACL messages.
     * Pending UI updates are flushed first so the images match the log.
     *
     * @return the files written
     */
    public List<Path> writeSnapshot(Path png, int width, int height) throws Exception {
        SwingUtilities.invokeAndWait(() -> { }); // drain queued updates
        String name = png.getFileName().toString().replaceFirst("\\.png$", "");
        Path dir = png.toAbsolutePath().getParent();
        List<Path> written = new java.util.ArrayList<>();
        Exception[] failure = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            int before = tabs.getSelectedIndex();
            try {
                Files.createDirectories(dir);
                for (int i = 0; i < tabs.getTabCount(); i++) {
                    tabs.setSelectedIndex(i);
                    setSize(width, height);
                    layoutTree(this);
                    BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = img.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    printAll(g);
                    g.dispose();
                    Path out = i == 0 ? dir.resolve(name + ".png") : dir.resolve(name + "-"
                            + tabs.getTitleAt(i).toLowerCase().replaceAll("[^a-z]+", "-").replaceAll("^-|-$", "")
                            .replace("acl-", "") + ".png");
                    ImageIO.write(img, "png", out.toFile());
                    written.add(out);
                }
            } catch (Exception e) {
                failure[0] = e;
            } finally {
                tabs.setSelectedIndex(before);
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
        return written;
    }

    private static void layoutTree(Component c) {
        c.doLayout();
        if (c instanceof Container k) {
            for (Component child : k.getComponents()) {
                layoutTree(child);
            }
        }
    }

    // ---- helpers --------------------------------------------------------------------------

    private void applyPlatformFilter() {
        boolean platform = showPlatform.isSelected();
        boolean routine = showRoutineWeather.isSelected();
        messageSorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends RowTableModel<ActivityEvent>, ? extends Integer> entry) {
                ActivityEvent e = entry.getModel().row(entry.getIdentifier());
                return (platform || !e.platform()) && (routine || !isRoutineWeather(e));
            }
        });
    }

    /** A per-tick weather INFORM with no incidents, clearances or end-of-scenario flag. */
    static boolean isRoutineWeather(ActivityEvent e) {
        if (!"INFORM".equals(e.performative()) || !"fipa-subscribe".equals(e.protocol()) || e.detail() == null) {
            return false;
        }
        String d = e.detail();
        return !d.contains(":incidentList") && !d.contains(":clearanceList") && !d.contains(":scenarioEnded true");
    }

    private void showDetail(ActivityEvent e) {
        detail.setText(String.format("""
                tick           %d   (%s)
                from           %s
                to             %s
                performative   %s
                protocol       %s
                conversation   %s
                platform       %s

                content
                %s""", e.tick(), TIME.format(e.wallTime()), e.agent(), e.counterpart(), e.performative(),
                e.protocol(), e.conversationId(), e.platform(), e.detail() == null ? "(empty)" : e.detail()));
        detail.setCaretPosition(0);
    }

    private static void scrollToEnd(JTable table) {
        int last = table.getRowCount() - 1;
        if (last >= 0) {
            table.scrollRectToVisible(table.getCellRect(last, 0, true));
        }
    }

    /** Scroll pane with the column header attached up front (also when rendered off-screen). */
    private static JScrollPane scroll(JTable table) {
        JScrollPane sp = new JScrollPane(table);
        sp.setColumnHeaderView(table.getTableHeader());
        return sp;
    }

    private static void widths(JTable t, int... w) {
        for (int i = 0; i < w.length && i < t.getColumnCount(); i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        }
    }

    private static JComponent titled(String title, JComponent c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder(title));
        p.add(c, BorderLayout.CENTER);
        return p;
    }

    private static JLabel value(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, 14f));
        return l;
    }

    private static JComponent stat(String caption, JLabel value) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEtchedBorder(),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        JLabel c = new JLabel(caption);
        c.setFont(c.getFont().deriveFont(11f));
        p.add(c);
        p.add(Box.createVerticalStrut(2));
        p.add(value);
        return p;
    }

    /** Failed agents in red, terminated in grey. */
    private final class AgentRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            String state = agents.row(table.convertRowIndexToModel(row)).state;
            if (!isSelected) {
                c.setForeground(state.startsWith("Failed") ? new Color(0xc62828)
                        : state.startsWith("Terminated") ? Color.GRAY : table.getForeground());
            }
            setToolTipText(value == null ? null : value.toString());
            return c;
        }
    }

    private static final class PerformativeRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (!isSelected) {
                c.setForeground(PERFORMATIVE_COLORS.getOrDefault(String.valueOf(value), table.getForeground()));
            }
            c.setFont(c.getFont().deriveFont(Font.BOLD));
            return c;
        }
    }

    private final class DecisionRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            ActivityType type = decisions.row(row).type();
            if (!isSelected) {
                c.setForeground(type == ActivityType.ERROR ? new Color(0xc62828)
                        : type == ActivityType.LIFECYCLE ? Color.GRAY : table.getForeground());
            }
            setToolTipText(value == null ? null : value.toString());
            return c;
        }
    }
}
