package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.domain.Assignment;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceReceipt;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Read-only view of the route board: one row per package of the current plan, with its award
 * status, active holder and passes done (from World receipts). EDT only.
 */
final class RouteBoardTableModel extends AbstractTableModel {

    private static final String[] COLUMNS = {"Package", "Class", "Passes", "Steps", "Distance (km)",
            "Deadhead", "Salt (kg)", "Status", "Holder", "Done"};

    private final StreetNetwork network;
    private List<RoutePackage> rows = List.of();
    private final List<String> status = new ArrayList<>();
    private final List<String> holder = new ArrayList<>();
    private final List<String> done = new ArrayList<>();
    private String planId;
    private int revision = -1;

    RouteBoardTableModel(StreetNetwork network) {
        this.network = network;
    }

    /** Pulls the board; returns true when a new plan revision replaced the rows. */
    boolean refresh(RouteBoard board, Collection<ServiceReceipt> receipts) {
        boolean newPlan = board.revision() != revision || !Objects.equals(board.planId(), planId);
        if (newPlan) {
            planId = board.planId();
            revision = board.revision();
            rows = board.packages();
        }
        List<Assignment> assignments = board.assignments();
        status.clear();
        holder.clear();
        done.clear();
        Map<String, Integer> donePerPackage = new HashMap<>();
        receipts.forEach(r -> donePerPackage.merge(r.packageId(), 1, Integer::sum));
        for (RoutePackage p : rows) {
            long passes = p.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count();
            int d = donePerPackage.getOrDefault(p.packageId(), 0);
            done.add(d == 0 ? "–" : (d == passes ? "\u2713 " : "") + d + " / " + passes);
            RouteBoard.PackageStatus s = board.status(p.packageId());
            status.add(s == null ? "–" : s.name().charAt(0) + s.name().substring(1).toLowerCase());
            holder.add(assignments.stream()
                    .filter(a -> a.packageId().equals(p.packageId()) && a.status() == Assignment.Status.ACTIVE)
                    .map(a -> "plow-" + a.plowId()).findFirst().orElse("–"));
        }
        if (newPlan) {
            fireTableDataChanged();
        } else if (!rows.isEmpty()) {
            fireTableRowsUpdated(0, rows.size() - 1);
        }
        return newPlan;
    }

    RoutePackage row(int i) {
        return rows.get(i);
    }

    String planLabel() {
        return planId == null ? "no plan yet" : planId + " (revision " + revision + ")";
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int c) {
        return switch (c) {
            case 1, 2, 3 -> Integer.class;
            default -> String.class;
        };
    }

    @Override
    public Object getValueAt(int r, int c) {
        RoutePackage p = rows.get(r);
        return switch (c) {
            case 0 -> p.packageId();
            case 1 -> p.priority();
            case 2 -> (int) p.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count();
            case 3 -> p.steps().size();
            case 4 -> String.format("%.1f", p.distanceM() / 1000.0);
            case 5 -> String.format("%.0f%%", 100.0 * deadhead(p) / Math.max(1e-9, p.distanceM()));
            case 6 -> String.format("%.0f", p.saltRequiredKg());
            case 7 -> status.get(r);
            case 8 -> holder.get(r);
            default -> done.get(r);
        };
    }

    private double deadhead(RoutePackage p) {
        double d = 0;
        for (RouteStep s : p.steps()) {
            if (s.mode() == StepMode.DEADHEAD) {
                d += network.edge(s.edgeId()).lengthM();
            }
        }
        return d;
    }
}
