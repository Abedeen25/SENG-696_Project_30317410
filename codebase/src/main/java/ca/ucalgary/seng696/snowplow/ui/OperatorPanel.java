package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.bootstrap.RunContext;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.PlowState;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.StreetInfo;
import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;
import ca.ucalgary.seng696.snowplow.operator.Directive;
import ca.ucalgary.seng696.snowplow.operator.DirectiveKind;
import ca.ucalgary.seng696.snowplow.operator.OperatorConsole;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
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
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Operator console: the person at the GUI gives input to the agents. Every action becomes a
 * {@link Directive} for the agent that owns the decision (Weather for the storm and the official
 * feed, the Orchestrator for closures, priorities and policy, the Planner, the Hazard Monitor,
 * each Plow), queued for the start of the next tick. The Operator agent delivers it as a
 * FIPA-REQUEST; the addressee applies or refuses it, and the answer appears in the directive log
 * at the bottom (and in the activity timeline).
 *
 * <p>Streets and Plows are picked on the map (click) or acted on directly (right-click); the
 * same menus open from the agent cards.</p>
 */
final class OperatorPanel extends JPanel {

    private final RunContext ctx;
    private final OperatorConsole console;
    private final DistrictMapView map;

    // selection
    private DirectedEdge street;
    private final JLabel streetLabel = new JLabel();
    private final JComboBox<String> plowBox = new JComboBox<>();
    private final JLabel plowLabel = new JLabel();
    private final List<JComponent> streetControls = new ArrayList<>();
    private final List<JComponent> allControls = new ArrayList<>();
    private final JComboBox<HazardCategory> category = new JComboBox<>(HazardCategory.values());
    private final JComboBox<Severity> severity = new JComboBox<>(Severity.values());
    private final JLabel feedback = new JLabel(" ");
    private final DirectiveTable log = new DirectiveTable();
    private final JTable logTable = new JTable(log);

    OperatorPanel(RunContext ctx, DistrictMapView map) {
        super(new BorderLayout(0, 8));
        this.ctx = ctx;
        this.console = ctx.operator();
        this.map = map;
        setOpaque(false);

        JPanel column = new WidthTrackingPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        column.add(header());
        column.add(gap());
        column.add(section("Street", streetSection()));
        column.add(gap());
        column.add(section("Weather · weather agent", weatherSection()));
        column.add(gap());
        column.add(section("Fleet · plow agents", fleetSection()));
        column.add(gap());
        column.add(section("Coordination · orchestrator, planner, monitor", coordinationSection()));
        JScrollPane scroll = new JScrollPane(column);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        logTable.setFillsViewportHeight(true);
        logTable.setRowHeight(22);
        logTable.getColumnModel().getColumn(0).setPreferredWidth(36);
        logTable.getColumnModel().getColumn(1).setPreferredWidth(34);
        logTable.getColumnModel().getColumn(2).setPreferredWidth(150);
        logTable.getColumnModel().getColumn(3).setPreferredWidth(230);
        logTable.getColumnModel().getColumn(3).setCellRenderer(new ResultRenderer());
        logTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        JScrollPane logScroll = new JScrollPane(logTable);
        logScroll.setColumnHeaderView(logTable.getTableHeader());
        JPanel logPanel = new JPanel(new BorderLayout(0, 4));
        logPanel.setOpaque(false);
        JLabel logTitle = new JLabel("Directives and answers");
        logTitle.setFont(Theme.font(Font.BOLD, 13f));
        logPanel.add(logTitle, BorderLayout.NORTH);
        logPanel.add(logScroll, BorderLayout.CENTER);
        logPanel.setPreferredSize(new Dimension(340, 200));

        add(scroll, BorderLayout.CENTER);
        add(logPanel, BorderLayout.SOUTH);
        setPreferredSize(new Dimension(340, 600));
        setMinimumSize(new Dimension(300, 300));

        console.addListener(() -> SwingUtilities.invokeLater(this::refreshLog));
        selectStreet(null);
        refreshPlows();
    }

    // ---- layout pieces ------------------------------------------------------------------------

    private JComponent header() {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        JLabel title = new JLabel("Give input to the agents");
        title.setFont(Theme.font(Font.BOLD, 14f));
        JLabel sub = new JLabel("<html><body style='width: 240px'>Each action is sent by the operator agent as a FIPA-REQUEST to the agent that "
                + "owns the decision, at the start of the next tick. That agent applies it or refuses it.</html>");
        sub.setFont(Theme.font(Font.PLAIN, 11.5f));
        feedback.setFont(Theme.font(Font.BOLD, 11.5f));
        p.add(title, BorderLayout.NORTH);
        p.add(sub, BorderLayout.CENTER);
        p.add(feedback, BorderLayout.SOUTH);
        p.setAlignmentX(LEFT_ALIGNMENT);
        p.setBorder(BorderFactory.createEmptyBorder(2, 4, 0, 4));
        return p;
    }

    private static Component gap() {
        return Box.createVerticalStrut(8);
    }

    private static JComponent section(String title, JComponent body) {
        JPanel c = new JPanel(new BorderLayout(0, 4));
        c.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 12.5f));
        c.add(t, BorderLayout.NORTH);
        c.add(body, BorderLayout.CENTER);
        c.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.p().hairline()),
                BorderFactory.createEmptyBorder(8, 0, 2, 0)));
        Theme.onChange(() -> c.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.p().hairline()),
                BorderFactory.createEmptyBorder(8, 0, 2, 0))));
        c.setAlignmentX(LEFT_ALIGNMENT);
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height + 400));
        return c;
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
        return p;
    }

    private JButton button(String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setFont(Theme.font(Font.PLAIN, 12f));
        b.setToolTipText(tip);
        b.setMargin(new java.awt.Insets(2, 8, 2, 8));
        b.addActionListener(e -> action.run());
        allControls.add(b);
        return b;
    }

    private static JLabel small(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(Font.PLAIN, 11.5f));
        return l;
    }

    // ---- sections -------------------------------------------------------------------------------

    private JComponent streetSection() {
        JPanel p = rows();
        streetLabel.setFont(Theme.font(Font.PLAIN, 12f));
        streetLabel.setAlignmentX(LEFT_ALIGNMENT);
        p.add(streetLabel);
        p.add(Box.createVerticalStrut(4));
        JButton close = button("✕ Close", DirectiveKind.CLOSE_STREET.help(), () -> street(DirectiveKind.CLOSE_STREET));
        JButton reopen = button("Reopen", DirectiveKind.REOPEN_STREET.help(), () -> street(DirectiveKind.REOPEN_STREET));
        JButton prio = button("Priority 1", DirectiveKind.PRIORITIZE_STREET.help(),
                () -> street(DirectiveKind.PRIORITIZE_STREET));
        p.add(grid(close, reopen, prio));
        p.add(Box.createVerticalStrut(6));
        category.setSelectedItem(HazardCategory.STALLED_VEHICLE);
        severity.setSelectedItem(Severity.HIGH);
        allControls.add(category);
        allControls.add(severity);
        p.add(row(small("Incident"), category, severity));
        JButton report = button("Report", DirectiveKind.REPORT_INCIDENT.help() + " (weather agent)",
                () -> incident(DirectiveKind.REPORT_INCIDENT));
        JButton hide = button("Hide for plows", DirectiveKind.HIDDEN_HAZARD.help() + " (weather agent)",
                () -> incident(DirectiveKind.HIDDEN_HAZARD));
        JButton clear = button("Clear", DirectiveKind.CLEAR_STREET.help() + " (weather agent)",
                () -> street(DirectiveKind.CLEAR_STREET));
        p.add(grid(report, hide, clear));
        streetControls.addAll(List.of(close, reopen, prio, report, hide, clear, category, severity));
        return p;
    }

    private JComponent weatherSection() {
        JPanel p = rows();
        JSpinner cm = new JSpinner(new SpinnerNumberModel(2.0, 0.5, 20.0, 0.5));
        JSpinner over = new JSpinner(new SpinnerNumberModel(10, 1, 120, 1));
        allControls.add(cm);
        allControls.add(over);
        JButton burst = button("❄ Snow burst", DirectiveKind.SNOW_BURST.help(), () -> submit(Directive.of(DirectiveKind.SNOW_BURST)
                .amount(((Number) cm.getValue()).doubleValue()).ticks(((Number) over.getValue()).intValue())));
        p.add(row(cm, small("cm over"), over, small("ticks"), burst));
        JSlider rate = new JSlider(0, 300, 100);
        rate.setOpaque(false);
        rate.setPreferredSize(new Dimension(130, rate.getPreferredSize().height));
        JLabel rateLabel = small("×1.00");
        rate.addChangeListener(e -> rateLabel.setText(String.format(Locale.ROOT, "×%.2f", rate.getValue() / 100.0)));
        allControls.add(rate);
        JButton apply = button("Set rate", DirectiveKind.SNOW_RATE.help(),
                () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(rate.getValue() / 100.0)));
        p.add(row(small("Snowfall"), rate, rateLabel, apply));
        JButton stop = button("Stop the snow", "snowfall rate ×0: no more scripted snow",
                () -> submit(Directive.of(DirectiveKind.SNOW_RATE).amount(0)));
        p.add(row(stop));
        return p;
    }

    private JComponent fleetSection() {
        JPanel p = rows();
        plowBox.setPrototypeDisplayValue("plow-10");
        plowBox.addActionListener(e -> {
            Long id = selectedPlow();
            plowLabel.setText(plowText(id));
            if (id != null) {
                map.setSelectedPlow(id);
            }
        });
        allControls.add(plowBox);
        plowLabel.setFont(Theme.font(Font.PLAIN, 11.5f));
        p.add(row(plowBox, plowLabel));
        JButton breakdown = button("Break down", DirectiveKind.BREAKDOWN.help(), () -> plow(DirectiveKind.BREAKDOWN, null));
        JButton repair = button("Repair", DirectiveKind.REPAIR.help(), () -> plow(DirectiveKind.REPAIR, null));
        JButton leave = button("End shift", DirectiveKind.LEAVE_FLEET.help(), () -> plow(DirectiveKind.LEAVE_FLEET, null));
        JButton standbyOn = button("Standby", "standby on: " + DirectiveKind.STANDBY.help(),
                () -> plow(DirectiveKind.STANDBY, d -> d.value("on")));
        JButton standbyOff = button("Resume", "standby off: bid on packages again",
                () -> plow(DirectiveKind.STANDBY, d -> d.value("off")));
        JButton add = button("＋ Add plow", DirectiveKind.ADD_PLOW.help(), () -> submit(Directive.of(DirectiveKind.ADD_PLOW)));
        p.add(grid(breakdown, repair, leave, standbyOn, standbyOff, add));
        JSlider speed = new JSlider(20, 200, 100);
        speed.setOpaque(false);
        speed.setPreferredSize(new Dimension(120, speed.getPreferredSize().height));
        JLabel speedLabel = small("100%");
        speed.addChangeListener(e -> speedLabel.setText(speed.getValue() + "%"));
        allControls.add(speed);
        JButton setSpeed = button("Set speed", DirectiveKind.SET_SPEED.help(),
                () -> plow(DirectiveKind.SET_SPEED, d -> d.amount(speed.getValue() / 100.0)));
        p.add(row(small("Speed"), speed, speedLabel, setSpeed));
        return p;
    }

    private JComponent coordinationSection() {
        JPanel p = rows();
        JComboBox<String> policy = new JComboBox<>(new String[]{"adaptive", "fixed"});
        policy.setSelectedItem(ctx.config().get("allocation.policy"));
        allControls.add(policy);
        JButton apply = button("Apply", DirectiveKind.SET_POLICY.help(),
                () -> submit(Directive.of(DirectiveKind.SET_POLICY).value((String) policy.getSelectedItem())));
        JButton replan = button("↻ Re-plan now", DirectiveKind.REPLAN_NOW.help(), () -> submit(Directive.of(DirectiveKind.REPLAN_NOW)));
        p.add(row(small("Policy"), policy, apply, replan));
        JSpinner interval = new JSpinner(new SpinnerNumberModel(ctx.config().getInt("planning.replanIntervalTicks"), 1, 500, 1));
        allControls.add(interval);
        JButton setInterval = button("Set", DirectiveKind.SET_REPLAN_INTERVAL.help(), () -> submit(
                Directive.of(DirectiveKind.SET_REPLAN_INTERVAL).ticks(((Number) interval.getValue()).intValue())));
        p.add(row(small("Re-plan at most every"), interval, small("ticks"), setInterval));
        JSpinner threshold = new JSpinner(new SpinnerNumberModel(ctx.config().getDouble("hazard.verifyConfidence"),
                0.05, 1.0, 0.05));
        allControls.add(threshold);
        JButton setThreshold = button("Set", DirectiveKind.SET_VERIFY_THRESHOLD.help(), () -> submit(
                Directive.of(DirectiveKind.SET_VERIFY_THRESHOLD).amount(((Number) threshold.getValue()).doubleValue())));
        p.add(row(small("Verify hazards at confidence ≥"), threshold, setThreshold));
        JCheckBox local = new JCheckBox("Planner: local-search route improvement", ctx.config().getBool("planning.localSearch"));
        local.setOpaque(false);
        local.setFont(Theme.font(Font.PLAIN, 12f));
        local.setToolTipText(DirectiveKind.SET_LOCAL_SEARCH.help());
        local.addActionListener(e -> submit(Directive.of(DirectiveKind.SET_LOCAL_SEARCH).value(local.isSelected() ? "on" : "off")));
        allControls.add(local);
        p.add(row(local));
        JSpinner official = new JSpinner(new SpinnerNumberModel(ctx.config().getDouble("hazard.weightOfficial"), 0.0, 1.0, 0.05));
        JSpinner plowW = new JSpinner(new SpinnerNumberModel(ctx.config().getDouble("hazard.weightPlow"), 0.0, 1.0, 0.05));
        allControls.add(official);
        allControls.add(plowW);
        JButton setTrust = button("Set", DirectiveKind.SET_TRUST.help(), () -> {
            submit(Directive.of(DirectiveKind.SET_TRUST).value("official").amount(((Number) official.getValue()).doubleValue()));
            submit(Directive.of(DirectiveKind.SET_TRUST).value("plow").amount(((Number) plowW.getValue()).doubleValue()));
        });
        p.add(row(small("Monitor trust: official"), official, small("plow"), plowW, setTrust));
        return p;
    }

    // ---- actions ----------------------------------------------------------------------------------

    private void submit(Directive draft) {
        Directive d = console.submit(draft);
        if (d == null) {
            feedback.setForeground(Theme.p().critical());
            feedback.setText("✕ The run is over: no more directives.");
            return;
        }
        feedback.setForeground(Theme.p().ink());
        feedback.setText("→ " + d.directiveId() + " for " + d.target() + " queued for tick " + d.tick());
    }

    private void street(DirectiveKind kind) {
        if (street != null) {
            submit(Directive.of(kind).edge(street.edgeId()));
        }
    }

    private void incident(DirectiveKind kind) {
        if (street != null) {
            submit(Directive.of(kind).edge(street.edgeId()).hazard(((HazardCategory) category.getSelectedItem()).name(),
                    ((Severity) severity.getSelectedItem()).name()));
        }
    }

    private void plow(DirectiveKind kind, java.util.function.UnaryOperator<Directive> extra) {
        Long id = selectedPlow();
        if (id == null) {
            return;
        }
        Directive d = Directive.of(kind).plow(id);
        submit(extra == null ? d : extra.apply(d));
    }

    private Long selectedPlow() {
        Object s = plowBox.getSelectedItem();
        return s == null ? null : Long.parseLong(s.toString().substring(SnowVocabulary.PLOW_PREFIX.length()));
    }

    // ---- selection from the map ---------------------------------------------------------------------

    void selectStreet(DirectedEdge e) {
        street = e;
        if (e == null) {
            streetLabel.setText("<html><i>Click a street on the map to select it.</i></html>");
        } else {
            StreetInfo info = ctx.world().network().street(e.edgeId());
            streetLabel.setText(String.format("<html><b>%s</b><br>edge %d · %s · class %d · %.0f m%s</html>",
                    map.describe(e), e.edgeId(), info.roadClass(), e.basePriority(), e.lengthM(),
                    ctx.world().blockedEdges().contains(e.edgeId()) ? " · <b>✕ blocked</b>" : ""));
        }
        boolean on = e != null && !console.isClosed();
        streetControls.forEach(c -> c.setEnabled(on));
    }

    void selectPlow(long plowId) {
        refreshPlows();
        plowBox.setSelectedItem(SnowVocabulary.plowName(plowId));
    }

    /** Keeps the Plow list in step with the fleet (joins, operator additions). */
    void refreshPlows() {
        List<String> names = new ArrayList<>();
        ctx.allPlowIds().forEach(id -> names.add(SnowVocabulary.plowName(id)));
        Object keep = plowBox.getSelectedItem();
        if (names.size() != plowBox.getItemCount()) {
            plowBox.removeAllItems();
            names.forEach(plowBox::addItem);
            if (keep != null && names.contains(keep.toString())) {
                plowBox.setSelectedItem(keep);
            }
        }
        plowLabel.setText(plowText(selectedPlow()));
    }

    private String plowText(Long id) {
        if (id == null) {
            return "";
        }
        PlowState s = ctx.world().plowStates().get(id);
        return s == null ? "not started" : s.status().name().toLowerCase(Locale.ROOT)
                + (s.status() == PlowStatus.FAILED ? " ✕" : "");
    }

    /** Called on every tick and at the end of the run. */
    void refresh() {
        refreshPlows();
        if (street != null) {
            selectStreet(street);
        }
        if (console.isClosed()) {
            allControls.forEach(c -> c.setEnabled(false));
            feedback.setForeground(Theme.p().ink2());
            feedback.setText("The run is over: the console is read-only.");
        }
    }

    // ---- context menus (map and agent cards) ----------------------------------------------------------

    JPopupMenu streetMenu(DirectedEdge e) {
        selectStreet(e);
        JPopupMenu m = new JPopupMenu();
        JMenuItem title = new JMenuItem(map.describe(e) + " · edge " + e.edgeId());
        title.setEnabled(false);
        m.add(title);
        m.addSeparator();
        m.add(item("✕ Close street (orchestrator)", () -> submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(e.edgeId()))));
        m.add(item("Reopen street (orchestrator)", () -> submit(Directive.of(DirectiveKind.REOPEN_STREET).edge(e.edgeId()))));
        m.add(item("Make priority 1 (orchestrator)", () -> submit(Directive.of(DirectiveKind.PRIORITIZE_STREET).edge(e.edgeId()))));
        m.addSeparator();
        JMenu report = new JMenu("Report incident (weather, official feed)");
        JMenu hide = new JMenu("Hidden hazard for plows to find (weather)");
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
        enableMenu(m);
        return m;
    }

    JPopupMenu plowMenu(long plowId) {
        selectPlow(plowId);
        JPopupMenu m = new JPopupMenu();
        JMenuItem title = new JMenuItem(SnowVocabulary.plowName(plowId) + " · " + plowText(plowId));
        title.setEnabled(false);
        m.add(title);
        m.addSeparator();
        m.add(item("Break down", () -> submit(Directive.of(DirectiveKind.BREAKDOWN).plow(plowId))));
        m.add(item("Repair (tow to the depot)", () -> submit(Directive.of(DirectiveKind.REPAIR).plow(plowId))));
        m.add(item("Standby: take no new packages", () -> submit(Directive.of(DirectiveKind.STANDBY).plow(plowId).value("on"))));
        m.add(item("Resume bidding", () -> submit(Directive.of(DirectiveKind.STANDBY).plow(plowId).value("off"))));
        JMenu speed = new JMenu("Speed");
        for (int pct : new int[]{50, 75, 100, 125, 150}) {
            speed.add(item(pct + "%", () -> submit(Directive.of(DirectiveKind.SET_SPEED).plow(plowId).amount(pct / 100.0))));
        }
        m.add(speed);
        m.addSeparator();
        m.add(item("End shift (leave the fleet)", () -> submit(Directive.of(DirectiveKind.LEAVE_FLEET).plow(plowId))));
        enableMenu(m);
        return m;
    }

    /** Directives an agent card offers: what that agent can be asked to do. */
    JPopupMenu agentMenu(String agent) {
        if (agent.startsWith(SnowVocabulary.PLOW_PREFIX)) {
            return plowMenu(Long.parseLong(agent.substring(SnowVocabulary.PLOW_PREFIX.length())));
        }
        JPopupMenu m = new JPopupMenu();
        JMenuItem title = new JMenuItem("Ask " + agent + " to …");
        title.setEnabled(false);
        m.add(title);
        m.addSeparator();
        switch (agent) {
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
                m.add(item("Default trust (0.9 / 0.8)", () -> {
                    submit(Directive.of(DirectiveKind.SET_TRUST).value("official").amount(0.9));
                    submit(Directive.of(DirectiveKind.SET_TRUST).value("plow").amount(0.8));
                }));
            }
            case SnowVocabulary.AGENT_OPERATOR -> m.add(item("Add a plow to the fleet", () -> submit(Directive.of(DirectiveKind.ADD_PLOW))));
            default -> {
                return null;
            }
        }
        enableMenu(m);
        return m;
    }

    private JMenuItem item(String text, Runnable r) {
        JMenuItem i = new JMenuItem(text);
        i.addActionListener(e -> r.run());
        return i;
    }

    private void enableMenu(JPopupMenu m) {
        if (console.isClosed()) {
            for (Component c : m.getComponents()) {
                c.setEnabled(false);
            }
        }
    }

    // ---- directive log -------------------------------------------------------------------------------

    private void refreshLog() {
        log.set(console.entries());
        int last = log.getRowCount() - 1;
        if (last >= 0) {
            logTable.scrollRectToVisible(logTable.getCellRect(last, 0, true));
        }
        OperatorConsole.Entry newest = null;
        for (OperatorConsole.Entry e : console.entries()) {
            if (e.status() == OperatorConsole.Status.APPLIED || e.status() == OperatorConsole.Status.REFUSED
                    || e.status() == OperatorConsole.Status.FAILED) {
                newest = e;
            }
        }
        if (newest != null && !console.isClosed()) {
            boolean ok = newest.status() == OperatorConsole.Status.APPLIED;
            feedback.setForeground(ok ? Theme.mix(Theme.p().good(), Theme.p().ink(), 0.35) : Theme.p().critical());
            feedback.setText((ok ? "✓ " : "✕ ") + newest.directive().directiveId() + " " + newest.directive().target()
                    + ": " + shorten(newest.result(), 60));
        }
    }

    private static String shorten(String s, int n) {
        return s == null ? "" : s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }

    private static final class DirectiveTable extends AbstractTableModel {
        private static final String[] COLS = {"#", "Tick", "Request", "Answer"};
        private List<OperatorConsole.Entry> rows = List.of();

        void set(List<OperatorConsole.Entry> r) {
            rows = r;
            fireTableDataChanged();
        }

        OperatorConsole.Entry row(int i) {
            return rows.get(i);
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

    /** Answer with a status mark: ✓ applied, ✕ refused or failed, … queued or sent. */
    private static final class ResultRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            OperatorConsole.Entry e = (OperatorConsole.Entry) value;
            String mark = switch (e.status()) {
                case APPLIED -> "✓ ";
                case REFUSED, FAILED -> "✕ ";
                case QUEUED -> "… ";
                case SENT -> "→ ";
            };
            Component c = super.getTableCellRendererComponent(table, mark + e.result(), isSelected, hasFocus, row, column);
            setToolTipText("<html>" + e.status() + "<br>" + e.result() + "</html>");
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

    /** Column that always takes the viewport's width, so rows wrap instead of being clipped. */
    private static final class WidthTrackingPanel extends JPanel implements javax.swing.Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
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
