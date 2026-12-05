/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Holds typed columns and rows independently of a UI toolkit. */
public class DataTable {
    private final List<DataColumn<?>> columns = new ArrayList<>();
    private final Map<String, Integer> columnIndexes = new LinkedHashMap<>();
    private final List<DataRow> rows = new ArrayList<>();
    private final List<Runnable> listeners = new ArrayList<>();

    //  ● Construction
    /** Creates a table with no columns or rows. */
    public DataTable() {
    }

    //  ● Column definition
    /** Adds a column and initializes its value to null in existing rows. */
    public void addColumn(DataColumn<?> col) {
        appendColumn(col);
        changed();
    }
    /** Adds a column and extends existing rows before the caller notifies listeners. */
    private void appendColumn(DataColumn<?> col) {
        Objects.requireNonNull(col, "column");
        if (columnIndexes.putIfAbsent(col.name(), columns.size()) != null) {
            throw new IllegalArgumentException("Duplicate column: " + col.name());
        }
        columns.add(col);
        rows.forEach(DataRow::appendColumn);
    }

    //  ● List loading
    /**
     * Creates a table from property maps. The first map defines the columns
     * and their order. A null first value produces an Object column.
     * Missing properties load as null. Additional properties are ignored.
     */
    public static DataTable createFromList(List<? extends Map<String, ?>> source) {
        DataTable tbl = new DataTable();
        tbl.loadObjectList(source);
        return tbl;
    }
    /**
     * Appends property maps using the existing columns and their order.
     * If there are no columns, infers them from the first map.
     */
    public void loadObjectList(List<? extends Map<String, ?>> source) {
        Objects.requireNonNull(source, "source");
        if (source.isEmpty()) {
            return;
        }

        List<DataColumn<?>> loadColumns = columns;
        if (columns.isEmpty()) {
            loadColumns = new ArrayList<>();
            for (var entry : Objects.requireNonNull(source.getFirst(), "source row").entrySet()) {
                Object value = entry.getValue();
                Class<?> type = value == null ? Object.class : value.getClass();
                loadColumns.add(new DataColumn<>(entry.getKey(), type));
            }
        }

        List<DataRow> loaded = new ArrayList<>();
        for (Map<String, ?> properties : source) {
            Objects.requireNonNull(properties, "source row");
            Object[] values = new Object[loadColumns.size()];
            for (int index = 0; index < loadColumns.size(); index++) {
                DataColumn<?> col = loadColumns.get(index);
                values[index] = col.type().cast(properties.get(col.name()));
            }
            loaded.add(new DataRow(this, values, DataRowState.Unchanged));
        }

        if (loadColumns != columns) {
            loadColumns.forEach(this::appendColumn);
        }
        rows.addAll(loaded);
        changed();
    }

    //  ● Table contents
    /** Returns a snapshot of the columns in table order. */
    public List<DataColumn<?>> columns() {
        return List.copyOf(columns);
    }
    /** Returns a snapshot of the rows in table order. */
    public List<DataRow> rows() {
        return List.copyOf(rows);
    }

    //  ● Row creation
    /** Appends an existing row in the unchanged state. */
    public DataRow loadRow(Object... values) {
        return appendRow(DataRowState.Unchanged, values);
    }
    /** Appends a new row in the added state. */
    public DataRow addRow(Object... values) {
        return appendRow(DataRowState.Added, values);
    }

    //  ● Subscriptions
    /** Registers a listener for table changes. */
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a registered table listener. */
    public void removeChangeListener(Runnable listener) {
        listeners.remove(listener);
    }

    //  ● Column lookup
    /** Returns the index of the named column. */
    int columnIndex(String name) {
        Integer index = columnIndexes.get(name);
        if (index == null) {
            throw new IllegalArgumentException("Unknown column: " + name);
        }
        return index;
    }
    /** Returns the column index after validating its declared type. */
    int columnIndex(DataColumn<?> col) {
        int index = columnIndex(col.name());
        if (!columns.get(index).equals(col)) {
            throw new IllegalArgumentException("Column type does not match: " + col.name());
        }
        return index;
    }

    //  ● Table updates
    /** Notifies a snapshot of the table listeners. */
    void changed() {
        List.copyOf(listeners).forEach(Runnable::run);
    }
    /** Validates and appends a row, then notifies the table listeners. */
    private DataRow appendRow(DataRowState state, Object[] values) {
        if (values.length != columns.size()) {
            throw new IllegalArgumentException("Expected " + columns.size() + " column values");
        }
        for (int index = 0; index < values.length; index++) {
            columns.get(index).type().cast(values[index]);
        }
        DataRow row = new DataRow(this, values, state);
        rows.add(row);
        changed();
        return row;
    }
}
