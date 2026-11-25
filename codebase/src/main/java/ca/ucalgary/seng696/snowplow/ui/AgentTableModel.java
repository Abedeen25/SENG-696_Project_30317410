package ca.ucalgary.seng696.snowplow.ui;

import ca.ucalgary.seng696.snowplow.ontology.SnowVocabulary;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One row per application agent: roles, current state, last decision, message counts. EDT only. */
final class AgentTableModel extends AbstractTableModel {

    static final class Row {
        final String name;
        final String roles;
        String state = "Starting";
        String lastActivity = "";
        int sent;
        int received;

        Row(String name) {
            this.name = name;
            this.roles = SnowVocabulary.gaiaRoles(name);
        }
    }

    private static final String[] COLUMNS = {"Agent", "Gaia role(s)", "State", "Last decision", "Sent", "Recv"};

    private final Map<String, Row> byName = new LinkedHashMap<>();
    private final List<Row> rows = new ArrayList<>();

    AgentTableModel(List<String> names) {
        for (String n : names) {
            Row r = new Row(n);
            byName.put(n, r);
            rows.add(r);
        }
    }

    Row row(int i) {
        return rows.get(i);
    }

    void setState(String agent, String state) {
        update(agent, r -> r.state = state);
    }

    void setLastActivity(String agent, String text) {
        update(agent, r -> r.lastActivity = text);
    }

    void countSent(String agent) {
        update(agent, r -> r.sent++);
    }

    void countReceived(String agent) {
        update(agent, r -> r.received++);
    }

    private void update(String agent, java.util.function.Consumer<Row> change) {
        Row r = byName.get(agent);
        if (r != null) {
            change.accept(r);
            int i = rows.indexOf(r);
            fireTableRowsUpdated(i, i);
        }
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
    public Class<?> getColumnClass(int columnIndex) {
        return columnIndex >= 4 ? Integer.class : String.class;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        Row r = rows.get(rowIndex);
        return switch (columnIndex) {
            case 0 -> r.name;
            case 1 -> r.roles;
            case 2 -> r.state;
            case 3 -> r.lastActivity;
            case 4 -> r.sent;
            default -> r.received;
        };
    }
}
