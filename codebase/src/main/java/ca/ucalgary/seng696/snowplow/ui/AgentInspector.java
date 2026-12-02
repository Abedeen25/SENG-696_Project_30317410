package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StreetInfo;
import ca.ucalgary.seng696.snowplow.environment.HazardBoard;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.operator.CommandParser;
import ca.ucalgary.seng696.snowplow.operator.Directive;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.operator.OperatorConsole;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The right-hand property panel: shows the agent selected in the agents list (or on the map, or
 * in the live network), or a street clicked on the map, and lets the person direct it.
 *
 * <ul>
 *   <li><b>Header:</b> avatar, name, Gaia role and current state.</li>
 *   <li><b>Properties:</b> what the agent publishes about itself (policy, speed, trust weights,
 *       snowfall rate, …) and, for a Plow, its position, salt, package and odometers.</li>
 *   <li><b>Direct:</b> controls for exactly what this agent can be asked to do.</li>
 *   <li><b>Command:</b> the same as typed input ("speed 150%", "close 19", "burst 3 10").</li>
 *   <li><b>Directives:</b> what was asked of this agent and its answers (✓ applied, ✕ refused).</li>
 * </ul>
 *
 * <p>Every action becomes a {@link Directive} for the start of the next tick; the Operator agent
 * delivers it as a FIPA-REQUEST, and the addressed agent applies or refuses it.</p>
 */
final class AgentInspector extends JPanel {

    private final RunContext ctx;
    private final OperatorConsole console;
    private final DistrictMapView map;
    private final Function<String, String> stateOf;
    private Consumer<String> agentSelected = a -> { };

    private String agent;          // selected agent, or null
    private DirectedEdge street;   // selected street (a subject itself, and the default edge)

    private final JPanel column = new WidthTrackingPanel();
    private final JPanel props = new JPanel(new GridBagLayout());
    private final Header header = new Header();
    private final JLabel feedback = new JLabel(" ");
    private final JComboBox<String> when = new JComboBox<>(new String[]{"Next tick", "At tick"});
    private final JSpinner atTick = new JSpinner(new SpinnerNumberModel(10, 0, 100_000, 1));
    private final JPanel deliverRow;
    private final JButton cancelButton = new JButton("Cancel");
    private final JButton undoButton = new JButton("Undo");
    private final ca.ucalgary.seng696.snowplow.operator.StreetNames streetNames;
    private final List<JComponent> controls = new ArrayList<>();
    private final DirectiveTable log = new DirectiveTable();
    private final JTable logTable = new JTable(log);
    private final JLabel logTitle = new JLabel();
    private Predicate<Directive> logFilter = d -> true;

    AgentInspector(RunContext ctx, DistrictMapView map, Function<String, String> stateOf) {
        super(new BorderLayout(0, 8));
        this.streetNames = new ca.ucalgary.seng696.snowplow.operator.StreetNames(ctx.world().network());
        when.setToolTipText("deliver what you ask at the start of the next tick, or at a tick you choose");
        atTick.setToolTipText("tick at whose start the directive is delivered");
        atTick.setEnabled(false);
        when.addActionListener(e -> {
            atTick.setEnabled(when.getSelectedIndex() == 1 && !ctx.operator().isClosed());
            if (when.getSelectedIndex() == 1 && ((Number) atTick.getValue()).intValue() <= ctx.clock().currentTick()) {
                atTick.setValue(Math.max(0, ctx.clock().currentTick()) + 10);
            }
        });
        this.deliverRow = row(small("Deliver"), when, atTick);
        this.ctx = ctx;
        this.console = ctx.operator();
        this.map = map;
        this.stateOf = stateOf;
        setOpaque(false);

        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        props.setOpaque(false);
        JScrollPane scroll = new JScrollPane(column);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        logTable.setFillsViewportHeight(true);
        logTable.setRowHeight(22);
        logTable.getColumnModel().getColumn(0).setPreferredWidth(32);
        logTable.getColumnModel().getColumn(1).setPreferredWidth(36);
        logTable.getColumnModel().getColumn(2).setPreferredWidth(150);
        logTable.getColumnModel().getColumn(3).setPreferredWidth(220);
        logTable.getColumnModel().getColumn(3).setCellRenderer(new ResultRenderer());
        JScrollPane logScroll = new JScrollPane(logTable);
        logScroll.setColumnHeaderView(logTable.getTableHeader());
        JPanel logPanel = new JPanel(new BorderLayout(0, 4));
        logPanel.setOpaque(false);
        logTitle.setFont(Theme.font(Font.BOLD, 10.5f));
        logPanel.add(logTitle, BorderLayout.NORTH);
        logPanel.add(logScroll, BorderLayout.CENTER);
        logPanel.add(logActions(), BorderLayout.SOUTH);
        logPanel.setPreferredSize(new Dimension(340, 200));

        add(scroll, BorderLayout.CENTER);
        add(logPanel, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(350, 600));

        console.addListener(() -> SwingUtilities.invokeLater(this::refreshLog));
        ctx.properties().addListener(a -> SwingUtilities.invokeLater(() -> {
            if (a.equals(agent)) {
                refreshProperties();
            }
        }));
        showOverview();
    }

    /** Called with the agent name whenever the inspector switches to an agent (to highlight its card). */
    void onAgentSelected(Consumer<String> c) {
        agentSelected = c;
    }

    private void setLogTitle(String t) {
        logTitle.setText(t.toUpperCase(Locale.ROOT));
        logTitle.setForeground(Theme.p().ink2());
    }

    String selectedAgent() {
        return agent;
    }

    // ---- subjects ---------------------------------------------------------------------------------

    void showOverview() {
        agent = null;
        street = null;
        begin();
        header.set(null, "Direct the agents", "Select an agent in the list on the left (or on the map, or in the live "
                + "network) to see its properties and give it input. Click a street on the map to act on that street.");
        JPanel how = rows();
        how.add(text("Every action is sent by the operator agent as a FIPA-REQUEST to the agent that owns the "
                + "decision, at the start of the next tick. That agent applies it or refuses it; its answer appears "
                + "below and in the activity timeline."));
        column.add(section("How it works", how));
        logFilter = d -> true;
        setLogTitle("All directives and answers");
        finish();
        agentSelected.accept(null);
    }

    void showAgent(String name) {
        agent = name;
        begin();
        header.set(name, name + "  ·  " + SnowVocabulary.gaiaRoles(name), null);
        column.add(section("Properties", new Well(props)));
        refreshProperties();
        JPanel direct = rows();
        if (name.startsWith(SnowVocabulary.PLOW_PREFIX)) {
            plowControls(direct, Long.parseLong(name.substring(SnowVocabulary.PLOW_PREFIX.length())));
        } else {
            switch (name) {
                case SnowVocabulary.AGENT_WEATHER -> weatherControls(direct);
                case SnowVocabulary.AGENT_ORCHESTRATOR -> orchestratorControls(direct);
                case SnowVocabulary.AGENT_PLANNER -> plannerControls(direct);
                case SnowVocabulary.AGENT_HAZARD_MONITOR -> monitorControls(direct);
                case SnowVocabulary.AGENT_OPERATOR -> operatorControls(direct);
                default -> direct.add(text("This agent takes no directives."));
            }
        }
        column.add(section("Direct " + name, direct));
        column.add(section("Command", commandBox(name)));
        logFilter = name.equals(SnowVocabulary.AGENT_OPERATOR) ? d -> true : d -> d.target().equals(name);
        setLogTitle(name.equals(SnowVocabulary.AGENT_OPERATOR) ? "All directives and answers"
                : "Directives to " + name + " and its answers");
        finish();
        agentSelected.accept(name);
    }

    void showStreet(DirectedEdge e) {
        agent = null;
        street = e;
        begin();
        header.set(null, map.describe(e), "edge " + e.edgeId() + " · street selected on the map");
        column.add(section("Properties", new Well(props)));
        refreshProperties();
        JPanel o = rows();
        o.add(grid(
                button(Icons.Glyph.BAN, "Close", DirectiveKind.CLOSE_STREET.help(), () -> submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(e.edgeId()))),
                button(Icons.Glyph.CHECKMARK, "Reopen", DirectiveKind.REOPEN_STREET.help(), () -> submit(Directive.of(DirectiveKind.REOPEN_STREET).edge(e.edgeId()))),
                button(Icons.Glyph.ARROW_UP, "Priority 1", DirectiveKind.PRIORITIZE_STREET.help(), () -> submit(Directive.of(DirectiveKind.PRIORITIZE_STREET).edge(e.edgeId())))));
        column.add(section("Ask the orchestrator", o));
        JPanel w = rows();
        incidentRow(w, () -> e.edgeId());
        column.add(section("Ask the weather agent (official feed)", w));
        long twin = e.twinEdgeId() == null ? -1 : e.twinEdgeId();
        logFilter = d -> d.edgeId() == e.edgeId() || d.edgeId() == twin;
        setLogTitle("Directives about this street");
        finish();
        agentSelected.accept(null);
    }

    private void begin() {
        column.removeAll();
        controls.clear();
        column.add(header);
        column.add(Box.createVerticalStrut(4));
        if (agent != null || street != null) {
            column.add(deliverRow);
            controls.add(when);
        }
        feedback.setText(" ");
    }

    /** Cancel (queued) and Undo (applied) for the directive selected in the log. */
    private JComponent logActions() {
        for (JButton b : new JButton[]{cancelButton, undoButton}) {
            b.putClientProperty("JButton.buttonType", "roundRect");
            b.setFont(Theme.font(Font.PLAIN, 12f));
            b.setMargin(new Insets(2, 8, 2, 8));
            b.setEnabled(false);
        }
        cancelButton.setIcon(Icons.icon(Icons.Glyph.X, 14));
        cancelButton.setToolTipText("withdraw the selected directive before it is delivered");
        undoButton.setIcon(Icons.icon(Icons.Glyph.REFRESH, 14));
        undoButton.setToolTipText("send a directive that reverses the selected one");
        cancelButton.addActionListener(e -> {
            OperatorConsole.Entry en = selectedEntry();
            if (en != null && console.cancel(en.directive().id())) {
                feedback.setForeground(Theme.p().ink());
                feedback.setText("<html><body style='width: 260px'>" + en.directive().directiveId() + " cancelled before delivery</body></html>");
            }
        });
        undoButton.addActionListener(e -> {
            OperatorConsole.Entry en = selectedEntry();
            if (en == null) {
                return;
            }
            ca.ucalgary.seng696.snowplow.operator.Undo.Plan plan = ca.ucalgary.seng696.snowplow.operator.Undo.of(en,
                    console.entries(), defaults());
            if (plan.possible()) {
                submit(plan.inverse());
            } else {
                feedback.setForeground(Theme.p().critical());
                feedback.setText("<html><body style='width: 260px'>✕ cannot undo " + en.directive().directiveId() + ": "
                        + esc(plan.reason()) + "</body></html>");
            }
        });
        logTable.getSelectionModel().addListSelectionListener(e -> updateLogActions());
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        p.setOpaque(false);
        p.add(cancelButton);
        p.add(undoButton);
        return p;
    }

    private OperatorConsole.Entry selectedEntry() {
        int r = logTable.getSelectedRow();
        return r < 0 || r >= log.getRowCount() ? null : (OperatorConsole.Entry) log.getValueAt(r, 3);
    }

    private void updateLogActions() {
        OperatorConsole.Entry en = selectedEntry();
        boolean open = !console.isClosed();
        cancelButton.setEnabled(open && en != null && en.status() == OperatorConsole.Status.QUEUED);
        undoButton.setEnabled(open && en != null && en.status() == OperatorConsole.Status.APPLIED);
    }

    /** Configured values an undo returns to when nothing was set before. */
    private Map<String, Double> defaults() {
        Map<String, Double> m = new java.util.HashMap<>();
        m.put("speed", 1.0);
        m.put("snowRate", 1.0);
        m.put("trustOfficial", ctx.config().getDouble("hazard.weightOfficial"));
        m.put("trustPlow", ctx.config().getDouble("hazard.weightPlow"));
        m.put("verify", ctx.config().getDouble("hazard.verifyConfidence"));
        m.put("interval", (double) ctx.config().getInt("planning.replanIntervalTicks"));
        return m;
    }

    private void finish() {
        column.add(Box.createVerticalStrut(6));
        feedback.setFont(Theme.font(Font.BOLD, 11.5f));
        feedback.setAlignmentX(LEFT_ALIGNMENT);
        column.add(feedback);
        column.add(Box.createVerticalGlue());
        refreshLog();
        applyClosed();
        column.revalidate();
        column.repaint();
        header.repaint();
    }

    /** Remembers the street clicked last, as the default edge of street commands. */
    void rememberStreet(DirectedEdge e) {
        street = e;
    }

    // ---- per-agent controls ---------------------------------------------------------------------------

    private void plowControls(JPanel p, long id) {
        p.add(grid(
                button(Icons.Glyph.WARNING, "Break down", DirectiveKind.BREAKDOWN.help(), () -> submit(Directive.of(DirectiveKind.BREAKDOWN).plow(id))),
                button(Icons.Glyph.WRENCH, "Repair", DirectiveKind.REPAIR.help(), () -> submit(Directive.of(DirectiveKind.REPAIR).plow(id))),
                button(Icons.Glyph.LOG_OUT, "End shift", DirectiveKind.LEAVE_FLEET.help(), () -> submit(Directive.of(DirectiveKind.LEAVE_FLEET).plow(id))),
                button(Icons.Glyph.PAUSE, "Standby", "standby on: " + DirectiveKind.STANDBY.help(), () -> submit(Directive.of(DirectiveKind.STANDBY).plow(id).value("on"))),
                button(Icons.Glyph.PLAY, "Resume", "standby off: bid on packages again", () -> submit(Directive.of(DirectiveKind.STANDBY).plow(id).value("off")))));
        double now = num(ctx.properties().get(agent, "Speed"), 1.0);
        JSlider speed = slider(20, 200, (int) Math.round(now * 100));
        JLabel value = small(speed.getValue() + "%");
        speed.addChangeListener(e -> value.setText(speed.getValue() + "%"));
        p.add(row(small("Speed"), speed, value, button("Set", DirectiveKind.SET_SPEED.help(),
                () -> submit(Directive.of(DirectiveKind.SET_SPEED).plow(id).amount(speed.getValue() / 100.0)))));
    }

    private void weatherControls(JPanel p) {
        JSpinner cm = spinner(new SpinnerNumberModel(2.0, 0.5, 20.0, 0.5));
        JSpinner over = spinner(new SpinnerNumberModel(10, 1, 120, 1));
        p.add(row(small("Snow burst"), cm, small("cm over"), over, small("ticks"),
                button(Icons.Glyph.SNOW, "Add", DirectiveKind.SNOW_BURST.help(), () -> submit(Directive.of(DirectiveKind.SNOW_BURST)
                        .amount(((Number) cm.getValue()).doubleValue()).ticks(((Number) over.getValue()).intValue())))));
        double now = num(ctx.properties().get(agent, "Snowfall rate"), 1.0);
        JSlider rate = slider(0, 300, (int) Math.round(now * 100));
        JLabel value = small(String.format(Locale.ROOT, "×%.2f", rate.getValue() / 100.0));
        rate.addChangeListener(e -> value.setText(String.format(Locale.ROOT, "×%.2f", rate.getValue() / 100.0)));
        p.add(row(small("Snowfall rate"), rate, value, button("Set", DirectiveKind.SNOW_RATE.help(),
                () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(rate.getValue() / 100.0)))));
        p.add(grid(
                button(Icons.Glyph.BAN, "Stop", "snowfall rate ×0", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(0))),
                button(Icons.Glyph.SNOW, "Normal", "snowfall rate ×1", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(1))),
                button(Icons.Glyph.PLUS, "Double", "snowfall rate ×2", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(2)))));
        p.add(Box.createVerticalStrut(6));
        JComboBox<EdgeItem> edges = edgeChooser();
        p.add(row(small("Street"), edges));
        incidentRow(p, () -> ((EdgeItem) edges.getSelectedItem()).edge().edgeId());
    }

    private void incidentRow(JPanel p, java.util.function.LongSupplier edge) {
        JComboBox<HazardCategory> category = new JComboBox<>(HazardCategory.values());
        JComboBox<Severity> severity = new JComboBox<>(Severity.values());
        category.setSelectedItem(HazardCategory.STALLED_VEHICLE);
        severity.setSelectedItem(Severity.HIGH);
        controls.add(category);
        controls.add(severity);
        p.add(row(small("Incident"), category, severity));
        p.add(grid(
                button(Icons.Glyph.FLAG, "Report", DirectiveKind.REPORT_INCIDENT.help(), () -> submit(Directive.of(DirectiveKind.REPORT_INCIDENT)
                        .edge(edge.getAsLong()).hazard(((HazardCategory) category.getSelectedItem()).name(),
                                ((Severity) severity.getSelectedItem()).name()))),
                button(Icons.Glyph.EYE_OFF, "Hide", DirectiveKind.HIDDEN_HAZARD.help(), () -> submit(Directive.of(DirectiveKind.HIDDEN_HAZARD)
                        .edge(edge.getAsLong()).hazard(((HazardCategory) category.getSelectedItem()).name(),
                                ((Severity) severity.getSelectedItem()).name()))),
                button(Icons.Glyph.CHECKMARK, "Clear", DirectiveKind.CLEAR_STREET.help(), () -> submit(Directive.of(DirectiveKind.CLEAR_STREET)
                        .edge(edge.getAsLong())))));
    }

    private void orchestratorControls(JPanel p) {
        JComboBox<String> policy = new JComboBox<>(new String[]{"adaptive", "fixed"});
        String now = ctx.properties().get(agent, "Allocation policy");
        policy.setSelectedItem(now != null && now.startsWith("fixed") ? "fixed" : "adaptive");
        controls.add(policy);
        p.add(row(small("Allocation policy"), policy, button("Apply", DirectiveKind.SET_POLICY.help(),
                () -> submit(Directive.of(DirectiveKind.SET_POLICY).value((String) policy.getSelectedItem())))));
        JSpinner interval = spinner(new SpinnerNumberModel((int) num(ctx.properties().get(agent, "Re-plan interval"),
                ctx.config().getInt("planning.replanIntervalTicks")), 1, 500, 1));
        p.add(row(small("Re-plan at most every"), interval, small("ticks"), button("Set", DirectiveKind.SET_REPLAN_INTERVAL.help(),
                () -> submit(Directive.of(DirectiveKind.SET_REPLAN_INTERVAL).ticks(((Number) interval.getValue()).intValue())))));
        JSpinner threshold = spinner(new SpinnerNumberModel(num(ctx.properties().get(agent, "Verification threshold"),
                ctx.config().getDouble("hazard.verifyConfidence")), 0.05, 1.0, 0.05));
        p.add(row(small("Verify hazards at confidence ≥"), threshold, button("Set", DirectiveKind.SET_VERIFY_THRESHOLD.help(),
                () -> submit(Directive.of(DirectiveKind.SET_VERIFY_THRESHOLD).amount(((Number) threshold.getValue()).doubleValue())))));
        p.add(row(button(Icons.Glyph.REFRESH, "Re-plan now", DirectiveKind.REPLAN_NOW.help(), () -> submit(Directive.of(DirectiveKind.REPLAN_NOW)))));
        p.add(Box.createVerticalStrut(6));
        JComboBox<EdgeItem> edges = edgeChooser();
        p.add(row(small("Street"), edges));
        p.add(grid(
                button(Icons.Glyph.BAN, "Close", DirectiveKind.CLOSE_STREET.help(), () -> submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(edgeOf(edges)))),
                button(Icons.Glyph.CHECKMARK, "Reopen", DirectiveKind.REOPEN_STREET.help(), () -> submit(Directive.of(DirectiveKind.REOPEN_STREET).edge(edgeOf(edges)))),
                button(Icons.Glyph.ARROW_UP, "Priority 1", DirectiveKind.PRIORITIZE_STREET.help(), () -> submit(Directive.of(DirectiveKind.PRIORITIZE_STREET).edge(edgeOf(edges))))));
    }

    private void plannerControls(JPanel p) {
        p.add(grid(
                button(Icons.Glyph.ROUTE, "Local search on", "plans are improved by 2-opt and relocate moves",
                        () -> submit(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value("on"))),
                button(Icons.Glyph.MINUS, "Local search off", "plans are the greedy construction",
                        () -> submit(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value("off")))));
        p.add(text("Takes effect from the next plan request. To get a new plan now, ask the orchestrator to re-plan."));
        p.add(row(button(Icons.Glyph.REFRESH, "Ask the orchestrator to re-plan", DirectiveKind.REPLAN_NOW.help(),
                () -> submit(Directive.of(DirectiveKind.REPLAN_NOW)))));
    }

    private void monitorControls(JPanel p) {
        JSpinner official = spinner(new SpinnerNumberModel(num(ctx.properties().get(agent, "Trust: official feed"),
                ctx.config().getDouble("hazard.weightOfficial")), 0.0, 1.0, 0.05));
        JSpinner plow = spinner(new SpinnerNumberModel(num(ctx.properties().get(agent, "Trust: plow sensors"),
                ctx.config().getDouble("hazard.weightPlow")), 0.0, 1.0, 0.05));
        p.add(row(small("Trust in the official feed"), official, button("Set", DirectiveKind.SET_TRUST.help(),
                () -> submit(Directive.of(DirectiveKind.SET_TRUST).value("official").amount(((Number) official.getValue()).doubleValue())))));
        p.add(row(small("Trust in plow sensors"), plow, button("Set", DirectiveKind.SET_TRUST.help(),
                () -> submit(Directive.of(DirectiveKind.SET_TRUST).value("plow").amount(((Number) plow.getValue()).doubleValue())))));
        p.add(text("Weights of equation 5 (noisy-OR): new evidence is scored with them."));
    }

    private void operatorControls(JPanel p) {
        p.add(row(button(Icons.Glyph.PLUS, "Add a plow", DirectiveKind.ADD_PLOW.help(), () -> submit(Directive.of(DirectiveKind.ADD_PLOW)))));
        p.add(text("The operator agent stands for you: it delivers every directive at the start of the next tick. "
                + "When the run ends, everything you asked is saved as output/" + ctx.runId()
                + "/operator-script.json; replay it with --operator FILE."));
    }

    private JComponent commandBox(String name) {
        JPanel p = rows();
        JTextField field = new JTextField();
        field.putClientProperty("JTextField.placeholderText", "e.g. " + CommandParser.help(name).get(0));
        field.putClientProperty("JTextField.leadingIcon", Icons.icon(Icons.Glyph.TERMINAL, 14, () -> Theme.p().ink2()));
        JButton send = button(Icons.Glyph.SEND, "Send", "send the command to " + name, () -> { });
        Runnable go = () -> {
            CommandParser.Result r = CommandParser.parse(name, field.getText(), street == null ? null : street.edgeId(),
                    streetNames);
            if (r.error() != null) {
                feedback.setForeground(Theme.p().critical());
                feedback.setText("<html><body style='width: 260px'>✕ " + r.error() + "</body></html>");
            } else {
                submit(r.directive());
                field.setText("");
            }
        };
        field.addActionListener(e -> go.run());
        for (java.awt.event.ActionListener l : send.getActionListeners()) {
            send.removeActionListener(l);
        }
        send.addActionListener(e -> go.run());
        controls.add(field);
        JPanel line = new JPanel(new BorderLayout(6, 0));
        line.setOpaque(false);
        line.add(field, BorderLayout.CENTER);
        line.add(send, BorderLayout.EAST);
        line.setAlignmentX(LEFT_ALIGNMENT);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        p.add(line);
        p.add(Box.createVerticalStrut(3));
        p.add(text("Try: " + String.join("  ·  ", CommandParser.help(name))
                + (name.equals(SnowVocabulary.AGENT_WEATHER) || name.equals(SnowVocabulary.AGENT_ORCHESTRATOR)
                ? ". A street is an edge id, words such as '17 ave at 8 st' or '8 st between 13 ave and 12 ave',"
                + " or, left out, the street selected on the map" : "")
                + ". Prefix @tick to schedule, e.g. '@150 " + CommandParser.help(name).get(0) + "'."));
        return p;
    }

    // ---- properties -------------------------------------------------------------------------------------

    /** Rebuilds the property rows from the agent's published properties and World. */
    void refreshProperties() {
        Map<String, String> rows = new LinkedHashMap<>();
        if (agent != null) {
            if (agent.startsWith(SnowVocabulary.PLOW_PREFIX)) {
                plowFacts(Long.parseLong(agent.substring(SnowVocabulary.PLOW_PREFIX.length())), rows);
            } else if (agent.equals(SnowVocabulary.AGENT_OPERATOR)) {
                rows.put("Directives", console.entries().size() + " given");
                for (OperatorConsole.Status s : OperatorConsole.Status.values()) {
                    long n = console.count(s);
                    if (n > 0) {
                        rows.put("  " + s.name().toLowerCase(Locale.ROOT), String.valueOf(n));
                    }
                }
            }
            rows.putAll(ctx.properties().of(agent));
        } else if (street != null) {
            streetFacts(street, rows);
        }
        props.removeAll();
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(1, 0, 2, 10);
        int y = 0;
        for (Map.Entry<String, String> e : rows.entrySet()) {
            c.gridy = y++;
            c.gridx = 0;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            JLabel k = small(e.getKey());
            k.setForeground(Theme.p().ink2());
            props.add(k, c);
            c.gridx = 1;
            c.weightx = 1;
            c.fill = GridBagConstraints.HORIZONTAL;
            JLabel v = new JLabel("<html>" + esc(e.getValue()) + "</html>");
            v.setFont(Theme.font(Font.PLAIN, 12f));
            props.add(v, c);
        }
        if (rows.isEmpty()) {
            c.gridy = 0;
            c.gridx = 0;
            props.add(small("(the agent has not published anything yet)"), c);
        }
        props.revalidate();
        props.repaint();
        header.repaint();
    }

    private void plowFacts(long id, Map<String, String> rows) {
        PlowState s = ctx.world().plowStates().get(id);
        if (s == null) {
            rows.put("Status", "not started");
            return;
        }
        rows.put("Status", s.status().name().toLowerCase(Locale.ROOT) + (s.status().name().equals("FAILED") ? " ✕" : ""));
        String where;
        if (s.currentEdgeId() != null && ctx.world().network().edge(s.currentEdgeId()) != null) {
            where = String.format(Locale.ROOT, "%s, %.0f m in", map.describe(ctx.world().network().edge(s.currentEdgeId())),
                    s.offsetM());
        } else if (s.currentNodeId() != null && s.currentNodeId() == ctx.world().network().depot().nodeId()) {
            where = "at the depot";
        } else {
            where = "at node " + s.currentNodeId();
        }
        rows.put("Position", where);
        rows.put("Salt", String.format(Locale.ROOT, "%.0f / %.0f kg", s.saltKg(), ctx.inputs().fleet().capacityKg()));
        String pkg = ctx.world().routeBoard().activeForPlow(id).map(Assignment::packageId).orElse(null);
        rows.put("Package", pkg == null ? "none" : pkg + " (" + s.assignmentId() + ", step " + (s.stepIndex() + 1) + ")");
        rows.put("Odometer", String.format(Locale.ROOT, "%.1f km plowing, %.1f km deadhead", s.serviceM() / 1000.0,
                s.deadheadM() / 1000.0));
    }

    private void streetFacts(DirectedEdge e, Map<String, String> rows) {
        StreetInfo info = ctx.world().network().street(e.edgeId());
        rows.put("Street", info.name() == null ? "edge " + e.edgeId() : info.name());
        rows.put("Edge", e.edgeId() + " (node " + e.fromNodeId() + " → " + e.toNodeId() + ")"
                + (e.twinEdgeId() == null ? ", one-way" : ", two-way (twin " + e.twinEdgeId() + ")"));
        rows.put("Class", info.roadClass() + " · service priority " + e.basePriority());
        rows.put("Length", String.format(Locale.ROOT, "%.0f m", e.lengthM()));
        rows.put("Per snowfall", e.basePasses() + " pass(es), " + String.format(Locale.ROOT, "%.0f kg salt each", e.saltKgPerPass()));
        int total = 0;
        int done = 0;
        for (ServiceDemand d : ctx.world().ledger().all()) {
            if (d.edgeId() == e.edgeId()) {
                total++;
                if (ctx.world().ledger().isDone(d.demandId())) {
                    done++;
                }
            }
        }
        rows.put("Passes", total == 0 ? "none yet (no snow event)" : done + " done of " + total);
        rows.put("Snow depth", String.format(Locale.ROOT, "%.1f cm on the lane", ctx.world().depthCm(e.edgeId())));
        rows.put("Blocked", ctx.world().blockedEdges().contains(e.edgeId()) ? "✕ yes" : "no");
        rows.put("Priority 1 override", ctx.world().priorityOneEdges().contains(e.edgeId()) ? "yes" : "no");
        List<String> hz = new ArrayList<>();
        for (HazardBoard.Entry h : ctx.world().hazards().all()) {
            if (h.edgeId() == e.edgeId()) {
                hz.add(h.hazardId() + " " + h.category().name().toLowerCase(Locale.ROOT) + " (" + h.status().name()
                        .toLowerCase(Locale.ROOT) + ")");
            }
        }
        rows.put("Hazards", hz.isEmpty() ? "none" : String.join(", ", hz));
    }

    /** Called on every tick and at the end of the run. */
    void refresh() {
        if (agent != null || street != null) {
            refreshProperties();
        }
        header.repaint();
        applyClosed();
    }

    private void applyClosed() {
        if (console.isClosed()) {
            controls.forEach(c -> c.setEnabled(false));
            feedback.setForeground(Theme.p().ink2());
            feedback.setText("The run is over: directives can no longer be sent.");
        }
    }

    // ---- actions ------------------------------------------------------------------------------------------

    private void submit(Directive draft) {
        if (draft.tick() < 0 && when.getSelectedIndex() == 1) {
            draft = draft.at(((Number) atTick.getValue()).intValue());
        }
        Directive d = console.submit(draft);
        if (d == null) {
            feedback.setForeground(Theme.p().critical());
            feedback.setText("✕ The run is over: no more directives.");
            return;
        }
        feedback.setForeground(Theme.p().ink());
        feedback.setText("<html><body style='width: 260px'>→ " + d.directiveId() + " to " + d.target() + ": "
                + esc(d.describe()) + " · queued for tick " + d.tick() + "</body></html>");
    }

    private JComboBox<EdgeItem> edgeChooser() {
        List<EdgeItem> items = new ArrayList<>();
        for (DirectedEdge e : ctx.world().network().edges().values()) {
            items.add(new EdgeItem(e, map.describe(e) + " · " + e.edgeId()));
        }
        items.sort(Comparator.comparing(EdgeItem::label));
        JComboBox<EdgeItem> box = new JComboBox<>(items.toArray(new EdgeItem[0]));
        box.setMaximumRowCount(18);
        box.setPrototypeDisplayValue(new EdgeItem(null, "12 Ave SW (14 St SW → 12 St SW) · 999"));
        if (street != null) {
            for (EdgeItem i : items) {
                if (i.edge().edgeId() == street.edgeId()) {
                    box.setSelectedItem(i);
                }
            }
        }
        box.setToolTipText("the street to act on (clicking a street on the map selects it)");
        controls.add(box);
        return box;
    }

    private static long edgeOf(JComboBox<EdgeItem> box) {
        return ((EdgeItem) box.getSelectedItem()).edge().edgeId();
    }

    private record EdgeItem(DirectedEdge edge, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    // ---- context menus (map and agent cards) ----------------------------------------------------------

    JPopupMenu streetMenu(DirectedEdge e) {
        JPopupMenu m = new JPopupMenu();
        title(m, map.describe(e) + " · edge " + e.edgeId());
        m.add(item("✕ Close street (orchestrator)", () -> submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(e.edgeId()))));
        m.add(item("Reopen street (orchestrator)", () -> submit(Directive.of(DirectiveKind.REOPEN_STREET).edge(e.edgeId()))));
        m.add(item("Make priority 1 (orchestrator)", () -> submit(Directive.of(DirectiveKind.PRIORITIZE_STREET).edge(e.edgeId()))));
        m.addSeparator();
        JMenu report = new JMenu("Report incident (weather, official feed)");
        report.setIcon(Icons.icon(Icons.Glyph.FLAG, 14));
        JMenu hide = new JMenu("Hidden hazard for plows to find (weather)");
        hide.setIcon(Icons.icon(Icons.Glyph.EYE_OFF, 14));
        for (HazardCategory c : HazardCategory.values()) {
            String label = c.name().charAt(0) + c.name().substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
            report.add(item(label, () -> submit(Directive.of(DirectiveKind.REPORT_INCIDENT).edge(e.edgeId())
                    .hazard(c.name(), Severity.HIGH.name()))));
            hide.add(item(label, () -> submit(Directive.of(DirectiveKind.HIDDEN_HAZARD).edge(e.edgeId())
                    .hazard(c.name(), Severity.HIGH.name()))));
        }
        m.add(report);
        m.add(hide);
        m.add(item("Clear incidents on this street (weather)", () -> submit(Directive.of(DirectiveKind.CLEAR_STREET).edge(e.edgeId()))));
        closedMenu(m);
        return m;
    }

    JPopupMenu agentMenu(String name) {
        JPopupMenu m = new JPopupMenu();
        title(m, "Ask " + name + " to …");
        if (name.startsWith(SnowVocabulary.PLOW_PREFIX)) {
            long id = Long.parseLong(name.substring(SnowVocabulary.PLOW_PREFIX.length()));
            m.add(item("Break down", () -> submit(Directive.of(DirectiveKind.BREAKDOWN).plow(id))));
            m.add(item("Repair (tow to the depot)", () -> submit(Directive.of(DirectiveKind.REPAIR).plow(id))));
            m.add(item("Standby: take no new packages", () -> submit(Directive.of(DirectiveKind.STANDBY).plow(id).value("on"))));
            m.add(item("Resume bidding", () -> submit(Directive.of(DirectiveKind.STANDBY).plow(id).value("off"))));
            JMenu speed = new JMenu("Speed");
            speed.setIcon(Icons.icon(Icons.Glyph.GAUGE, 14));
            for (int pct : new int[]{50, 75, 100, 125, 150}) {
                speed.add(item(pct + "%", () -> submit(Directive.of(DirectiveKind.SET_SPEED).plow(id).amount(pct / 100.0))));
            }
            m.add(speed);
            m.add(item("End shift (leave the fleet)", () -> submit(Directive.of(DirectiveKind.LEAVE_FLEET).plow(id))));
        } else {
            switch (name) {
                case SnowVocabulary.AGENT_WEATHER -> {
                    m.add(item("Snow burst: 2 cm over 10 ticks", () -> submit(Directive.of(DirectiveKind.SNOW_BURST).amount(2).ticks(10))));
                    m.add(item("Snow burst: 5 cm over 30 ticks", () -> submit(Directive.of(DirectiveKind.SNOW_BURST).amount(5).ticks(30))));
                    m.add(item("Double the snowfall", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(2))));
                    m.add(item("Normal snowfall", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(1))));
                    m.add(item("Stop the snow", () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(0))));
                }
                case SnowVocabulary.AGENT_ORCHESTRATOR -> {
                    m.add(item("Re-plan now", () -> submit(Directive.of(DirectiveKind.REPLAN_NOW))));
                    m.add(item("Policy: adaptive repair", () -> submit(Directive.of(DirectiveKind.SET_POLICY).value("adaptive"))));
                    m.add(item("Policy: fixed assignments (baseline)", () -> submit(Directive.of(DirectiveKind.SET_POLICY).value("fixed"))));
                }
                case SnowVocabulary.AGENT_PLANNER -> {
                    m.add(item("Local search on", () -> submit(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value("on"))));
                    m.add(item("Local search off", () -> submit(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value("off"))));
                }
                case SnowVocabulary.AGENT_HAZARD_MONITOR -> {
                    m.add(item("Trust plow sensors less (0.5)", () -> submit(Directive.of(DirectiveKind.SET_TRUST).value("plow").amount(0.5))));
                    m.add(item("Trust plow sensors fully (1.0)", () -> submit(Directive.of(DirectiveKind.SET_TRUST).value("plow").amount(1.0))));
                }
                case SnowVocabulary.AGENT_OPERATOR -> m.add(item("Add a plow to the fleet", () -> submit(Directive.of(DirectiveKind.ADD_PLOW))));
                default -> {
                    return null;
                }
            }
        }
        m.addSeparator();
        m.add(item("Show properties…", () -> showAgent(name)));
        closedMenu(m);
        return m;
    }

    /** Icon for a menu entry, from what it does. */
    private static Icons.Glyph menuGlyph(String text) {
        String t = text.replace("✕ ", "").toLowerCase(Locale.ROOT);
        if (t.startsWith("close") || t.startsWith("stop")) {
            return Icons.Glyph.BAN;
        } else if (t.startsWith("reopen") || t.startsWith("clear")) {
            return Icons.Glyph.CHECKMARK;
        } else if (t.startsWith("make priority")) {
            return Icons.Glyph.ARROW_UP;
        } else if (t.startsWith("break")) {
            return Icons.Glyph.WARNING;
        } else if (t.startsWith("repair")) {
            return Icons.Glyph.WRENCH;
        } else if (t.startsWith("standby")) {
            return Icons.Glyph.PAUSE;
        } else if (t.startsWith("resume")) {
            return Icons.Glyph.PLAY;
        } else if (t.startsWith("end shift")) {
            return Icons.Glyph.LOG_OUT;
        } else if (t.contains("snow")) {
            return Icons.Glyph.SNOW;
        } else if (t.startsWith("re-plan")) {
            return Icons.Glyph.REFRESH;
        } else if (t.startsWith("policy") || t.startsWith("show properties") || t.startsWith("trust")
                || t.startsWith("default trust")) {
            return Icons.Glyph.SLIDERS;
        } else if (t.startsWith("local search")) {
            return Icons.Glyph.ROUTE;
        } else if (t.startsWith("add")) {
            return Icons.Glyph.PLUS;
        }
        return null;
    }

    private static void title(JPopupMenu m, String text) {
        JMenuItem t = new JMenuItem(text);
        t.setEnabled(false);
        m.add(t);
        m.addSeparator();
    }

    private JMenuItem item(String text, Runnable r) {
        JMenuItem i = new JMenuItem(text.replace("✕ ", ""));
        Icons.Glyph glyph = menuGlyph(text);
        if (glyph != null) {
            i.setIcon(Icons.icon(glyph, 14));
        }
        i.addActionListener(e -> r.run());
        return i;
    }

    private void closedMenu(JPopupMenu m) {
        if (console.isClosed()) {
            for (Component c : m.getComponents()) {
                if (c instanceof JMenuItem i && !i.getText().startsWith("Show")) {
                    i.setEnabled(false);
                }
            }
        }
    }

    // ---- directive log ------------------------------------------------------------------------------

    private void refreshLog() {
        List<OperatorConsole.Entry> all = console.entries();
        OperatorConsole.Entry keep = selectedEntry();
        log.set(all.stream().filter(e -> logFilter.test(e.directive())).toList());
        int last = log.getRowCount() - 1;
        if (keep != null) { // keep the selected directive selected while its status changes
            for (int r = 0; r <= last; r++) {
                if (((OperatorConsole.Entry) log.getValueAt(r, 3)).directive().id() == keep.directive().id()) {
                    logTable.setRowSelectionInterval(r, r);
                }
            }
        } else if (last >= 0) {
            logTable.scrollRectToVisible(logTable.getCellRect(last, 0, true));
        }
        updateLogActions();
        if (agent != null && agent.equals(SnowVocabulary.AGENT_OPERATOR)) {
            refreshProperties();
        }
        // report the newest answer in the feedback line
        OperatorConsole.Entry newest = null;
        for (OperatorConsole.Entry e : all) {
            if (logFilter.test(e.directive()) && e.status() != OperatorConsole.Status.QUEUED
                    && e.status() != OperatorConsole.Status.SENT) {
                newest = e;
            }
        }
        if (newest != null && !console.isClosed() && feedback.getText().contains(newest.directive().directiveId())) {
            boolean ok = newest.status() == OperatorConsole.Status.APPLIED;
            feedback.setForeground(ok ? Theme.mix(Theme.p().good(), Theme.p().ink(), 0.35) : Theme.p().critical());
            feedback.setText("<html><body style='width: 260px'>" + (ok ? "✓ " : "✕ ") + newest.directive().directiveId()
                    + " " + newest.directive().target() + ": " + esc(newest.result()) + "</body></html>");
        }
    }

    private static final class DirectiveTable extends AbstractTableModel {
        private static final String[] COLS = {"#", "Tick", "Request", "Answer"};
        private List<OperatorConsole.Entry> rows = List.of();

        void set(List<OperatorConsole.Entry> r) {
            rows = r;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLS.length;
        }

        @Override
        public String getColumnName(int c) {
            return COLS[c];
        }

        @Override
        public Object getValueAt(int r, int c) {
            OperatorConsole.Entry e = rows.get(r);
            return switch (c) {
                case 0 -> e.directive().id();
                case 1 -> e.directive().tick();
                case 2 -> e.directive().target() + ": " + e.directive().describe();
                default -> e;
            };
        }
    }

    /** Answer with a status mark: ✓ applied, ✕ refused or failed, … queued, → sent. */
    private static final class ResultRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            OperatorConsole.Entry e = (OperatorConsole.Entry) value;
            String mark = switch (e.status()) {
                case APPLIED -> "✓ ";
                case REFUSED, FAILED -> "✕ ";
                case QUEUED -> "… ";
                case CANCELLED -> "– ";
                case SENT -> "→ ";
            };
            Component c = super.getTableCellRendererComponent(table, mark + e.result(), isSelected, hasFocus, row, column);
            setToolTipText("<html>" + e.status() + "<br>" + esc(e.result()) + "</html>");
            if (!isSelected) {
                Theme.Palette p = Theme.p();
                c.setForeground(switch (e.status()) {
                    case APPLIED -> p.dark() ? p.good() : Theme.mix(p.good(), Color.BLACK, 0.3);
                    case REFUSED, FAILED -> p.critical();
                    default -> p.ink2();
                });
            }
            return c;
        }
    }

    // ---- small widgets ---------------------------------------------------------------------------

    /** Avatar, name, role and current state of the subject. */
    private final class Header extends JComponent {
        private String who;
        private String title = "";
        private String note;

        Header() {
            setAlignmentX(LEFT_ALIGNMENT);
        }

        void set(String agentName, String title, String note) {
            this.who = agentName;
            this.title = title;
            this.note = note;
            int h = agentName != null ? 70 : note == null ? 34 : 34 + 16 * lines(note);
            setPreferredSize(new Dimension(300, h));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
            setMinimumSize(new Dimension(100, h));
            revalidate();
            repaint();
        }

        private int lines(String s) {
            return Math.max(1, (int) Math.ceil(s.length() / 52.0));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Theme.Palette p = Theme.p();
            int x = 0;
            if (who != null) {
                String state = stateOf.apply(who);
                AgentAvatar.paint(g, who, 26, 32, 48, AgentAvatar.activity(state), 0);
                x = 60;
                g.setColor(p.ink());
                g.setFont(Theme.font(Font.BOLD, 15f));
                g.drawString(who, x, 22);
                g.setColor(p.ink2());
                g.setFont(Theme.font(Font.PLAIN, 11.5f));
                g.drawString(KpiTile.fit(g, SnowVocabulary.gaiaRoles(who), getWidth() - x - 4), x, 39);
                g.setColor(AgentAvatar.activity(state) == AgentAvatar.Activity.FAILED ? p.critical() : p.ink());
                g.setFont(Theme.font(Font.PLAIN, 12f));
                g.drawString(KpiTile.fit(g, state == null ? "Starting" : state, getWidth() - x - 4), x, 58);
            } else {
                g.setColor(p.ink());
                g.setFont(Theme.font(Font.BOLD, 14.5f));
                g.drawString(KpiTile.fit(g, title, getWidth() - 4), 0, 20);
                if (note != null) {
                    g.setColor(p.ink2());
                    g.setFont(Theme.font(Font.PLAIN, 11.5f));
                    int y = 38;
                    for (String line : wrap(g, note, getWidth() - 4)) {
                        g.drawString(line, 0, y);
                        y += 16;
                    }
                }
            }
            g.dispose();
        }

        private List<String> wrap(Graphics2D g, String s, int w) {
            List<String> out = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String word : s.split(" ")) {
                String next = line.isEmpty() ? word : line + " " + word;
                if (g.getFontMetrics().stringWidth(next) > w && !line.isEmpty()) {
                    out.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(next);
                }
            }
            if (!line.isEmpty()) {
                out.add(line.toString());
            }
            return out;
        }
    }

    private static JComponent section(String title, JComponent body) {
        JPanel c = new JPanel(new BorderLayout(0, 6));
        c.setOpaque(false);
        JLabel t = new JLabel(title.toUpperCase(Locale.ROOT));
        t.setFont(Theme.font(Font.BOLD, 10.5f));
        t.setForeground(Theme.p().ink2());
        c.add(t, BorderLayout.NORTH);
        c.add(body, BorderLayout.CENTER);
        c.setBorder(BorderFactory.createEmptyBorder(10, 0, 6, 0));
        c.setAlignmentX(LEFT_ALIGNMENT);
        return c;
    }

    /** A softly tinted rounded panel (the property list sits in one). */
    private static final class Well extends JPanel {
        Well(JComponent body) {
            super(new BorderLayout());
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
            add(body, BorderLayout.CENTER);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Theme.Palette p = Theme.p();
            g.setColor(Theme.mix(p.surface(), p.ink(), p.dark() ? 0.05 : 0.03));
            g.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 12, 12));
            g.dispose();
        }
    }

    private static JPanel rows() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    private static JPanel row(Component... cs) {
        JPanel p = new JPanel(new WrapLayout(FlowLayout.LEFT, 5, 2));
        p.setOpaque(false);
        p.setAlignmentX(LEFT_ALIGNMENT);
        for (Component c : cs) {
            p.add(c);
        }
        return p;
    }

    private static JPanel grid(Component... cs) {
        JPanel p = new JPanel(new GridLayout(0, 3, 4, 4));
        p.setOpaque(false);
        p.setAlignmentX(LEFT_ALIGNMENT);
        for (Component c : cs) {
            p.add(c);
        }
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        return p;
    }

    private JButton button(String text, String tip, Runnable action) {
        return button(null, text, tip, action);
    }

    private JButton button(Icons.Glyph glyph, String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        if (glyph != null) {
            b.setIcon(Icons.icon(glyph, 14));
            b.setIconTextGap(6);
        }
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setFont(Theme.font(Font.PLAIN, 12f));
        b.setToolTipText(tip);
        b.setMargin(new Insets(2, 8, 2, 8));
        b.addActionListener(e -> action.run());
        controls.add(b);
        return b;
    }

    private JSpinner spinner(SpinnerNumberModel m) {
        JSpinner s = new JSpinner(m);
        controls.add(s);
        return s;
    }

    private JSlider slider(int min, int max, int value) {
        JSlider s = new JSlider(min, max, Math.max(min, Math.min(max, value)));
        s.setOpaque(false);
        s.setPreferredSize(new Dimension(120, s.getPreferredSize().height));
        controls.add(s);
        return s;
    }

    private static JLabel small(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(Font.PLAIN, 11.5f));
        return l;
    }

    private static JComponent text(String s) {
        JLabel l = new JLabel("<html><body style='width: 255px'>" + esc(s) + "</body></html>");
        l.setFont(Theme.font(Font.PLAIN, 11.5f));
        l.setAlignmentX(LEFT_ALIGNMENT);
        return l;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;");
    }

    private static final Pattern NUMBER = Pattern.compile("(\\d+(?:\\.\\d+)?)");

    /** First number in a published property ("×1.50 (…)" → 1.5), or the fallback. */
    private static double num(String s, double fallback) {
        if (s == null) {
            return fallback;
        }
        Matcher m = NUMBER.matcher(s);
        return m.find() ? Double.parseDouble(m.group(1)) : fallback;
    }

    /** Column that always takes the viewport's width, so rows wrap instead of being clipped. */
    private static final class WidthTrackingPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) {
            return r.height - 32;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
