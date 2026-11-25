package ca.ucalgary.seng696.snowplow.ui;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Append-only table model with a row cap (oldest rows dropped). EDT only. */
final class RowTableModel<T> extends AbstractTableModel {

    private final String[] columns;
    private final List<Function<T, Object>> getters;
    private final List<T> rows = new ArrayList<>();
    private final int maxRows;

    RowTableModel(int maxRows, String[] columns, List<Function<T, Object>> getters) {
        this.maxRows = maxRows;
        this.columns = columns;
        this.getters = getters;
    }

    void add(T row) {
        rows.add(row);
        int last = rows.size() - 1;
        fireTableRowsInserted(last, last);
        if (rows.size() > maxRows) {
            int drop = rows.size() - maxRows;
            rows.subList(0, drop).clear();
            fireTableRowsDeleted(0, drop - 1);
        }
    }

    T row(int index) {
        return rows.get(index);
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return columns.length;
    }

    @Override
    public String getColumnName(int column) {
        return columns[column];
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        return getters.get(columnIndex).apply(rows.get(rowIndex));
    }
}
