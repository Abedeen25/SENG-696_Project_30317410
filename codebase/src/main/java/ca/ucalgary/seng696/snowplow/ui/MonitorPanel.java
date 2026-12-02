package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;
import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivitySink;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.simulation.ClockService;

import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The live GUI: what every agent is doing, shown as visually as possible.
 *
 * <ul>
 *   <li>Top bar: run identity, play/pause, speed, light/dark theme.</li>
 *   <li>Figure tiles: simulated time, event state, passes done, plan, fleet health, snow.</li>
 *   <li>Left: one card per agent with its avatar, status ring, state chip and message counters.</li>
 *   <li>Centre tabs: <b>Live network</b> (avatars with messages flying between them),
 *       <b>City map</b> (Calgary street map with lanes, depot, plows, hazards, the
 *       selected route and the route board) and
 *       <b>Message log</b> (every ACL message with its full content).</li>
 *   <li>Right: the <b>agent property panel</b> of the agent selected on the left (its properties,
 *       controls to direct or modify it, a command box and its directives with answers) and the
 *       activity timeline of decisions with avatars.</li>
 * </ul>
 *
 * <p>It is one {@link ActivitySink}: it shows exactly the records that go to the CSV log and
 * SQLite store. {@link MonitorFrame} puts it in a window; {@link #writeSnapshot} renders it
 * off-screen.</p>
 */
public final class MonitorPanel extends JPanel implements ActivitySink {

    private static final int MAX_ROWS = 5000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
            .withZone(ZoneId.systemDefault());

    private final RunContext ctx;
    private final ClockService clock;

    // agents
    private final Map<String, AgentCard> cards = new LinkedHashMap<>();
    private final JPanel cardList = new JPanel();
    private final AgentNetworkView network;
    private AgentInspector operator;
    private JTabbedPane side;

    // map + route board
    private final DistrictMapView map;
    private final RouteBoardTableModel routes;
    private final JTable routeTable;
    private final JLabel routesTitle = new JLabel();

    // message log
    private final RowTableModel<ActivityEvent> messages;
    private final TableRowSorter<RowTableModel<ActivityEvent>> messageSorter;
    private final JTable messageTable;
    private final JTextArea detail = new JTextArea();
    private final JCheckBox showPlatform = new JCheckBox("DF/AMS traffic");
    private final JCheckBox showRoutineWeather = new JCheckBox("Routine weather updates");
    private final JCheckBox follow = new JCheckBox("Follow", true);

    // activity
    private final ActivityFeed feed;

    // figures
    private final KpiTile clockTile = new KpiTile(Icons.Glyph.CLOCK, "Simulated time");
    private final KpiTile eventTile = new KpiTile(Icons.Glyph.FLAG, "Snow event");
    private final KpiTile passTile = new KpiTile(Icons.Glyph.CHECK, "Passes done");
    private final KpiTile planTile = new KpiTile(Icons.Glyph.ROUTE, "Route plan");
    private final KpiTile fleetTile = new KpiTile(Icons.Glyph.FLEET, "Fleet");
    private final KpiTile snowTile = new KpiTile(Icons.Glyph.SNOW, "Snow fallen");
    private final KpiTile hazardTile = new KpiTile(Icons.Glyph.WARNING, "Hazards");
    private final JCheckBox routeHistory = new JCheckBox("Show superseded and ended packages");

    private final JTabbedPane tabs = new JTabbedPane();
    private final JButton pause = new JButton("Pause");
    private final JLabel status = new JLabel(" ");
    private String outcome;

    /** Creates the panel on the Swing thread. */
    public static MonitorPanel create(RunContext ctx, Path runDir) {
        MonitorPanel[] holder = new MonitorPanel[1];
        try {
            SwingUtilities.invokeAndWait(() -> {
                Theme.install();
                if (Theme.parse(ctx.config().get("ui.theme")) != Theme.Mode.LIGHT) {
                    Theme.setMode(Theme.parse(ctx.config().get("ui.theme")));
                }
                holder[0] = new MonitorPanel(ctx, runDir);
            });
        } catch (Exception e) {
            throw new IllegalStateException("cannot create monitor panel", e);
        }
        return holder[0];
    }

    private MonitorPanel(RunContext ctx, Path runDir) {
        super(new BorderLayout(0, 12));
        this.ctx = ctx;
        this.clock = ctx.clock();
        setBorder(BorderFactory.createEmptyBorder(14, 18, 10, 18));

        // ---- agents column
        cardList.setOpaque(false);
        cardList.setLayout(new BoxLayout(cardList, BoxLayout.Y_AXIS));
        for (String a : ctx.agentNames()) {
            addCard(a);
        }
        JScrollPane cardScroll = bare(new JScrollPane(cardList));
        cardScroll.setPreferredSize(new Dimension(300, 400));
        JPanel agentsColumn = Card.titled(Icons.Glyph.NETWORK, "Agents", "click one to direct it", cardScroll);

        // ---- live network
        network = new AgentNetworkView(ctx.agentNames());

        // ---- city map + route board
        map = new DistrictMapView(ctx.world().network(), ctx.world());
        routes = new RouteBoardTableModel(ctx.world().network());
        routeTable = new JTable(routes);
        routeTable.setFillsViewportHeight(true);
        routeTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        widths(routeTable, 120, 45, 55, 50, 90, 70, 70, 80, 70, 70);
        routeTable.getSelectionModel().addListSelectionListener(ev -> {
            if (!ev.getValueIsAdjusting()) {
                int row = routeTable.getSelectedRow();
                map.setSelectedPackage(row < 0 ? null : routes.row(routeTable.convertRowIndexToModel(row)));
            }
        });
        routesTitle.setFont(Theme.font(Font.BOLD, 12.5f));
        routesTitle.setText("Route board — no plan yet");
        JPanel routePanel = new JPanel(new BorderLayout(0, 4));
        routePanel.setOpaque(false);
        JPanel routeHeader = new JPanel(new BorderLayout());
        routeHeader.setOpaque(false);
        routeHeader.add(routesTitle, BorderLayout.WEST);
        routeHistory.setOpaque(false);
        routeHistory.addActionListener(e -> {
            routes.setShowHistory(routeHistory.isSelected());
            refreshRoutes();
        });
        routeHeader.add(routeHistory, BorderLayout.EAST);
        routePanel.add(routeHeader, BorderLayout.NORTH);
        routePanel.add(scroll(routeTable), BorderLayout.CENTER);
        routePanel.setPreferredSize(new Dimension(600, 170));
        JSplitPane mapPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, map, routePanel);
        mapPane.setResizeWeight(0.8);
        mapPane.setBorder(null);
        mapPane.setOpaque(false);

        // ---- operator console beside the map
        operator = new AgentInspector(ctx, map, a -> cards.containsKey(a) ? cards.get(a).state() : null);
        operator.onAgentSelected(a -> cards.forEach((name, card) -> card.setSelected(name.equals(a))));
        network.onSelect(this::selectAgent);
        map.setListener(new DistrictMapView.MapListener() {
            @Override
            public void streetClicked(ca.ucalgary.seng696.snowplow.domain.DirectedEdge edge, java.awt.event.MouseEvent e,
                                      boolean popup) {
                operator.rememberStreet(edge);
                if (!popup) {
                    operator.showStreet(edge);
                    showInspector();
                } else {
                    operator.streetMenu(edge).show(map, e.getX(), e.getY());
                }
            }

            @Override
            public void plowClicked(long plowId, java.awt.event.MouseEvent e, boolean popup) {
                if (popup) {
                    operator.agentMenu(SnowVocabulary.plowName(plowId)).show(map, e.getX(), e.getY());
                } else {
                    selectAgent(SnowVocabulary.plowName(plowId));
                }
            }

            @Override
            public void cleared() {
                map.setSelectedEdge(null);
            }
        });


        // ---- message log
        messages = new RowTableModel<>(MAX_ROWS,
                new String[]{"Tick", "From", "To", "Performative", "Protocol", "Conversation", "Content"},
                List.<Function<ActivityEvent, Object>>of(
                        ActivityEvent::tick, ActivityEvent::agent, ActivityEvent::counterpart,
                        ActivityEvent::performative, ActivityEvent::protocol, ActivityEvent::conversationId,
                        ActivityEvent::summary));
        messageTable = new JTable(messages);
        messageSorter = new TableRowSorter<>(messages);
        messageTable.setRowSorter(messageSorter);
        messageTable.setFillsViewportHeight(true);
        messageTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        messageTable.getColumnModel().getColumn(3).setCellRenderer(new PerformativeRenderer());
        widths(messageTable, 40, 105, 105, 120, 105, 160, 420);
        messageTable.getSelectionModel().addListSelectionListener(ev -> {
            int view = messageTable.getSelectedRow();
            if (!ev.getValueIsAdjusting() && view >= 0) {
                showDetail(messages.row(messageTable.convertRowIndexToModel(view)));
            }
        });
        applyMessageFilter();
        showPlatform.addActionListener(e -> applyMessageFilter());
        showRoutineWeather.addActionListener(e -> applyMessageFilter());
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        detail.setText("Select a message to see its full envelope and FIPA-SL content.");
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        filters.setOpaque(false);
        filters.add(new JLabel("Show:"));
        filters.add(showRoutineWeather);
        filters.add(showPlatform);
        filters.add(follow);
        JSplitPane messageSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll(messageTable),
                new JScrollPane(detail));
        messageSplit.setResizeWeight(0.75);
        messageSplit.setBorder(null);
        JPanel messagePane = new JPanel(new BorderLayout(0, 6));
        messagePane.setOpaque(false);
        messagePane.add(filters, BorderLayout.NORTH);
        messagePane.add(messageSplit, BorderLayout.CENTER);

        tabs.putClientProperty("JTabbedPane.tabType", "underlined");
        tabs.putClientProperty("JTabbedPane.tabIconPlacement", javax.swing.SwingConstants.LEADING);
        tabs.addTab("City map", Icons.icon(Icons.Glyph.MAP, 16), padded(mapPane));
        tabs.addTab("Live network", Icons.icon(Icons.Glyph.NETWORK, 16), padded(network));
        tabs.addTab("Message log", Icons.icon(Icons.Glyph.LIST, 16), padded(messagePane));

        // ---- activity timeline
        feed = new ActivityFeed(clock::clockText);
        JScrollPane feedScroll = bare(new JScrollPane(feed));
        feedScroll.setPreferredSize(new Dimension(360, 400));
        // right column: the operator console (input to the agents) and the activity timeline
        side = new JTabbedPane();
        side.putClientProperty("JTabbedPane.tabType", "underlined");
        side.addTab("Agent", Icons.icon(Icons.Glyph.SLIDERS, 16), padded(operator));
        side.addTab("Activity", Icons.icon(Icons.Glyph.ACTIVITY, 16), padded(feedScroll));
        side.setToolTipTextAt(0, "Properties of the selected agent, and directions to it");
        side.setPreferredSize(new Dimension(372, 400));
        JPanel activityColumn = new JPanel(new BorderLayout());
        activityColumn.setOpaque(false);
        activityColumn.add(side, BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(12, 0));
        body.setOpaque(false);
        body.add(agentsColumn, BorderLayout.WEST);
        body.add(tabs, BorderLayout.CENTER);
        body.add(activityColumn, BorderLayout.EAST);

        JPanel north = new JPanel(new BorderLayout(0, 12));
        north.setOpaque(false);
        north.add(topBar(), BorderLayout.NORTH);
        north.add(tiles(), BorderLayout.CENTER);

        add(north, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
        status.setFont(Theme.font(Font.PLAIN, 11.5f));
        status.setText("Logging to " + runDir.resolve("events.csv") + "  ·  "
                + ctx.config().get("output.dir") + "/snowplow.db");
        add(status, BorderLayout.SOUTH);

        refreshTiles();
        String inspect = ctx.config().get("ui.inspect");
        if (inspect != null && !inspect.isBlank() && cards.containsKey(inspect.trim())) {
            selectAgent(inspect.trim());
        }
        Theme.onChange(this::themeChanged);
        themeChanged();

        // ~25 fps animation for flying messages and card glows
        new Timer(40, e -> {
            network.animate();
            cards.values().forEach(AgentCard::decay);
        }).start();
    }

    private static final int MAX_TICK_MILLIS = 3000;

    /** "1.0 s / tick" or "max speed". */
    private static String pace(long ms) {
        return ms == 0 ? "max speed" : String.format(java.util.Locale.ROOT, "%.1f s / tick", ms / 1000.0);
    }

    String title() {
        return "Snow Plowing MAS — " + ctx.runId();
    }

    private JComponent topBar() {
        JComponent mark = new JComponent() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                AgentAvatar.paintAppMark((Graphics2D) g, 0, 2, 38);
            }
        };
        mark.setPreferredSize(new Dimension(38, 42));
        JLabel title = new JLabel("Snow Plowing MAS");
        title.setFont(Theme.font(Font.BOLD, 18f));
        JLabel sub = new JLabel(String.format("%s  ·  %d plows  ·  %s  ·  seed %d  ·  %s",
                ctx.inputs().network().name(), ctx.inputs().fleet().size(), ctx.inputs().scenario().name(),
                ctx.inputs().scenario().seed(), ctx.runId()));
        sub.setFont(Theme.font(Font.PLAIN, 12f));
        Runnable subColor = () -> sub.setForeground(Theme.p().ink2());
        subColor.run();
        Theme.onChange(subColor);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(title);
        titles.add(Box.createVerticalStrut(1));
        titles.add(sub);
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brand.setOpaque(false);
        brand.add(mark);
        brand.add(titles);

        pause.putClientProperty("JButton.buttonType", "toolBarButton");
        pause.setFont(Theme.font(Font.BOLD, 12.5f));
        pause.setIcon(Icons.icon(Icons.Glyph.PAUSE, 14));
        pause.setIconTextGap(7);
        pause.setToolTipText("Pause or resume the clock (results do not depend on it)");
        pause.addActionListener(e -> {
            boolean p = !clock.isPaused();
            clock.setPaused(p);
            pause.setText(p ? "Resume" : "Pause");
            pause.setIcon(Icons.icon(p ? Icons.Glyph.PLAY : Icons.Glyph.PAUSE, 14));
        });

        // wall time per tick: 3 s (left, slowest) … 0 s (right, as fast as possible)
        JSlider speed = new JSlider(0, MAX_TICK_MILLIS, MAX_TICK_MILLIS
                - (int) Math.min(MAX_TICK_MILLIS, clock.tickWallMillis()));
        speed.setPreferredSize(new Dimension(140, speed.getPreferredSize().height));
        speed.setOpaque(false);
        speed.setToolTipText("Simulation speed: wall time per tick of 60 simulated seconds (right = faster)");
        JLabel speedValue = new JLabel(pace(clock.tickWallMillis()));
        speedValue.setFont(Theme.font(Font.PLAIN, 12f));
        speedValue.setPreferredSize(new Dimension(72, speedValue.getPreferredSize().height));
        speed.addChangeListener(e -> {
            long ms = MAX_TICK_MILLIS - speed.getValue();
            clock.setTickWallMillis(ms);
            speedValue.setText(pace(ms));
        });
        JLabel speedLabel = new JLabel(Icons.icon(Icons.Glyph.GAUGE, 16, () -> Theme.p().ink2()));
        speedLabel.setToolTipText("Simulation speed");

        // cycles light → dark → high contrast; the icon shows the theme you get next
        JButton themeButton = new JButton();
        themeButton.putClientProperty("JButton.buttonType", "toolBarButton");
        Runnable themeLook = () -> {
            Theme.Mode next = Theme.Mode.values()[(Theme.mode().ordinal() + 1) % Theme.Mode.values().length];
            themeButton.setIcon(Icons.icon(switch (next) {
                case LIGHT -> Icons.Glyph.SUN;
                case DARK -> Icons.Glyph.MOON;
                case CONTRAST -> Icons.Glyph.CONTRAST;
            }, 16));
            themeButton.setToolTipText("Theme: " + Theme.mode().name().toLowerCase() + " · click for "
                    + (next == Theme.Mode.CONTRAST ? "high contrast" : next.name().toLowerCase()));
        };
        themeLook.run();
        themeButton.addActionListener(e -> {
            Theme.setMode(Theme.Mode.values()[(Theme.mode().ordinal() + 1) % Theme.Mode.values().length]);
            themeLook.run();
        });

        // the controls sit together in one rounded toolbar
        Card controls = new Card(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        controls.add(pause);
        controls.add(divider());
        controls.add(speedLabel);
        controls.add(speed);
        controls.add(speedValue);
        controls.add(divider());
        controls.add(themeButton);
        JPanel right = new JPanel(new java.awt.GridBagLayout());
        right.setOpaque(false);
        right.add(controls);

        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.add(brand, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    /** Thin vertical rule between toolbar groups. */
    private static JComponent divider() {
        JComponent d = new JComponent() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                g.setColor(Theme.p().hairline());
                g.fillRect(getWidth() / 2, 4, 1, getHeight() - 8);
            }
        };
        d.setPreferredSize(new Dimension(9, 26));
        return d;
    }

    private JComponent tiles() {
        JPanel row = new JPanel(new GridLayout(1, 7, 12, 0));
        row.setOpaque(false);
        row.add(clockTile);
        row.add(eventTile);
        row.add(passTile);
        row.add(planTile);
        row.add(fleetTile);
        row.add(hazardTile);
        row.add(snowTile);
        return row;
    }

    // ---- ActivitySink ---------------------------------------------------------------------

    @Override
    public void accept(ActivityEvent e) {
        SwingUtilities.invokeLater(() -> apply(e));
    }

    private void apply(ActivityEvent e) {
        if (isPlow(e.agent()) && !cards.containsKey(e.agent())) {
            addCard(e.agent()); // a Plow the operator added during the run
            network.addAgent(e.agent());
            cardList.revalidate();
        }
        switch (e.type()) {
            case TICK -> {
                refreshTiles();
                refreshRoutes();
                map.repaint();
                operator.refresh();
            }
            case AGENT_STATE -> {
                AgentCard c = cards.get(e.agent());
                if (c != null) {
                    c.setState(e.summary());
                }
                network.setState(e.agent(), e.summary());
                if (SnowVocabulary.AGENT_ORCHESTRATOR.equals(e.agent()) || isPlow(e.agent())) {
                    refreshTiles();
                    map.repaint();
                }
            }
            case MESSAGE -> {
                if (!e.platform()) {
                    AgentCard from = cards.get(e.agent());
                    AgentCard to = cards.get(e.counterpart());
                    if (from != null) {
                        from.sent();
                    }
                    if (to != null) {
                        to.received();
                    }
                    network.message(e.agent(), e.counterpart(), e.performative(), e.summary(),
                            isRoutineWeather(e) || SnowVocabulary.PROTOCOL_PROGRESS.equals(e.protocol()));
                }
                messages.add(e);
                if (follow.isSelected()) {
                    scrollToEnd(messageTable);
                }
            }
            case RECORD -> {
                // structured log records are for replay; the decisions describe them
            }
            case DECISION, LIFECYCLE, ERROR -> {
                AgentCard c = cards.get(e.agent());
                if (c != null) {
                    c.setLast(e.summary());
                }
                feed.add(e);
                feed.scrollToEnd();
                if (SnowVocabulary.AGENT_ORCHESTRATOR.equals(e.agent())) {
                    refreshTiles();
                    refreshRoutes(); // a new plan may have been published
                }
            }
        }
    }

    private void addCard(String agent) {
        AgentCard c = new AgentCard(agent);
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    selectAgent(agent);
                }
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger() && operator != null) {
                    javax.swing.JPopupMenu m = operator.agentMenu(agent);
                    if (m != null) {
                        m.show(c, e.getX(), e.getY());
                    }
                }
            }
        });
        cards.put(agent, c);
        cardList.add(c);
        cardList.add(Box.createVerticalStrut(2));
    }

    /** Shows an agent's properties and directions in the right panel and highlights its card. */
    void selectAgent(String agent) {
        if (agent == null) {
            return;
        }
        operator.showAgent(agent);
        if (isPlow(agent)) {
            map.setSelectedPlow(Long.parseLong(agent.substring(SnowVocabulary.PLOW_PREFIX.length())));
        }
        AgentCard c = cards.get(agent);
        if (c != null) {
            c.scrollRectToVisible(new java.awt.Rectangle(0, 0, c.getWidth(), c.getHeight()));
        }
        showInspector();
    }

    private void showInspector() {
        if (side != null) {
            side.setSelectedIndex(0);
        }
    }

    private static boolean isPlow(String agent) {
        return agent != null && agent.startsWith(SnowVocabulary.PLOW_PREFIX);
    }

    private void refreshTiles() {
        Theme.Palette p = Theme.p();
        int t = Math.max(0, clock.currentTick());
        clockTile.set(clock.clockText(t), outcome != null ? "finished — " + outcome
                : "tick " + t + " of " + clock.lastTick());
        clockTile.progress((double) t / Math.max(1, clock.lastTick()), p.ask());

        AgentCard o = cards.get(SnowVocabulary.AGENT_ORCHESTRATOR);
        String os = o == null ? "Monitoring" : o.state();
        String rest = os.contains(" · ") ? os.substring(os.indexOf(" · ") + 3) : "waiting for the forecast";
        eventTile.set(AgentAvatar.shortState(os), rest);
        eventTile.progress(-1, AgentAvatar.activity(os) == AgentAvatar.Activity.ACTIVE ? p.ask() : p.ink2());

        int total = ctx.world().ledger().size();
        int done = ctx.world().ledger().completedCount();
        passTile.set(done + " / " + total, total == 0 ? "no event yet" : (total - done) + " outstanding");
        passTile.progress(total == 0 ? 0 : (double) done / total, p.good());

        RouteBoard board = ctx.world().routeBoard();
        if (board.planId() == null) {
            planTile.set("–", "no plan yet");
        } else {
            planTile.set(board.packages().size() + " packages", String.format("%s  ·  %d driving · %d done · %d queued",
                    board.planId(), board.count(RouteBoard.PackageStatus.AWARDED),
                    board.count(RouteBoard.PackageStatus.COMPLETED), board.count(RouteBoard.PackageStatus.OPEN)));
        }
        int pk = board.packages().size();
        planTile.progress(pk == 0 ? -1 : (double) board.count(RouteBoard.PackageStatus.COMPLETED) / pk, p.ask());

        Map<Long, PlowState> plows = ctx.world().plowStates();
        long failed = plows.values().stream().filter(s -> s.status() == PlowStatus.FAILED).count();
        long fleet = plows.values().stream().filter(s -> s.status() != PlowStatus.LEFT).count();
        long returning = plows.values().stream().filter(s -> s.status() == PlowStatus.RETURNING).count();
        fleetTile.set((fleet - failed) + " / " + fleet + " healthy", (failed == 0 ? "all plows available"
                : "✕ " + failed + " failed") + (returning > 0 ? " · " + returning + " returning" : ""));
        fleetTile.progress(-1, failed == 0 ? p.good() : p.critical());

        snowTile.set(String.format("%.1f cm", ctx.world().totalSnowfallCm()), String.format("%d pass(es) from new snow",
                ctx.world().ledger().all().stream().filter(d -> d.generation() > 1).count()));
        snowTile.progress(-1, p.answer());

        java.util.List<ca.ucalgary.seng696.snowplow.environment.HazardBoard.Entry> hz = ctx.world().hazards().all();
        long review = hz.stream().filter(h -> h.status() == ca.ucalgary.seng696.snowplow.domain.HazardStatus.NEW).count();
        long verified = hz.stream().filter(h -> h.status() == ca.ucalgary.seng696.snowplow.domain.HazardStatus.VERIFIED).count();
        long resolved = hz.stream().filter(h -> h.status() == ca.ucalgary.seng696.snowplow.domain.HazardStatus.RESOLVED).count();
        long blocked = ctx.world().blockedEdges().size();
        hazardTile.set(verified > 0 ? "✕ " + verified + " active" : hz.isEmpty() ? "none" : "✓ none active",
                hz.isEmpty() ? "no hazards reported" : String.format("%d under review · %d resolved · %d blocked street(s)",
                        review, resolved, blocked));
        hazardTile.progress(-1, verified > 0 ? p.critical() : review > 0 ? p.warning() : p.good());
    }

    /** Pulls the route board into the table; selects the first package of a new plan. */
    private void refreshRoutes() {
        String keep = map.selectedPackage() == null ? null : map.selectedPackage().packageId();
        boolean newPlan = routes.refresh(ctx.world().routeBoard(), ctx.world().ledger().receipts().values());
        routesTitle.setText("Route board — " + routes.planLabel()
                + (routes.getRowCount() > 0 ? "   ·   select a package to draw its route" : ""));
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

    /** Called when the run is over. */
    public void runFinished(String result) {
        SwingUtilities.invokeLater(() -> {
            outcome = result;
            refreshTiles();
            refreshRoutes();
            pause.setEnabled(false);
            pause.setText("Finished");
            pause.setIcon(Icons.icon(Icons.Glyph.CHECKMARK, 14));
            operator.refresh();
        });
    }

    void setStatusSuffix(String suffix) {
        status.setText(status.getText() + suffix);
    }

    private void themeChanged() {
        Theme.Palette p = Theme.p();
        setBackground(p.plane());
        setOpaque(true);
        status.setForeground(p.ink2());
        detail.setBackground(p.surface());
        repaint();
    }

    // ---- snapshots ---------------------------------------------------------------------------

    /**
     * Renders the GUI off-screen to PNGs (works without a display), one per tab:
     * {@code name-map.png} (city map), {@code name.png} (live network) and
     * {@code name-messages.png} (message log). Pending updates are flushed first.
     *
     * @return the files written
     */
    public List<Path> writeSnapshot(Path png, int width, int height) throws Exception {
        SwingUtilities.invokeAndWait(() -> { }); // drain queued updates
        String name = png.getFileName().toString().replaceFirst("\\.png$", "");
        Path dir = png.toAbsolutePath().getParent();
        String[] suffix = {"-map", "", "-messages"};
        List<Path> written = new ArrayList<>();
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
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    printAll(g);
                    g.dispose();
                    Path out = dir.resolve(name + (i < suffix.length ? suffix[i] : "-" + i) + ".png");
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

    // ---- message log helpers ---------------------------------------------------------------

    private void applyMessageFilter() {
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

    private static void widths(JTable t, int... w) {
        for (int i = 0; i < w.length && i < t.getColumnCount(); i++) {
            t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
        }
    }

    /** Scroll pane with the column header attached up front (also when rendered off-screen). */
    private static JScrollPane scroll(JTable table) {
        JScrollPane sp = new JScrollPane(table);
        sp.setColumnHeaderView(table.getTableHeader());
        return sp;
    }

    private static JScrollPane bare(JScrollPane sp) {
        sp.setBorder(null);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return sp;
    }

    private static JComponent padded(JComponent c) {
        JPanel p = new Card(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        p.add(c, BorderLayout.CENTER);
        JPanel gap = new JPanel(new BorderLayout());
        gap.setOpaque(false);
        gap.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0)); // space under the tab strip
        gap.add(p, BorderLayout.CENTER);
        return gap;
    }

    /** Performative in the same three tones as the live network. */
    private static final class PerformativeRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            AgentNetworkView.Tone tone = AgentNetworkView.tone(String.valueOf(value));
            if (!isSelected) {
                Theme.Palette p = Theme.p();
                c.setForeground(switch (tone) {
                    case ASK -> p.ask();
                    case ANSWER -> p.dark() ? p.answer() : Theme.mix(p.answer(), Color.BLACK, 0.25);
                    case NEGATIVE -> p.critical();
                });
            }
            c.setFont(c.getFont().deriveFont(Font.BOLD));
            if (tone == AgentNetworkView.Tone.NEGATIVE) {
                setText("✕ " + value);
            }
            return c;
        }
    }
}
