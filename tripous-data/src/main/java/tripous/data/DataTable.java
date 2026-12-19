/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/** Holds typed columns and rows independently of a UI toolkit. */
public class DataTable implements AutoCloseable {
    private DataSet dataSet;
    private DataView defaultView;
    private final Set<DataView> openViews = new HashSet<>();
    private boolean closed;
    private final List<DataColumn<?>> columns = new ArrayList<>();
    private final Map<String, Integer> columnIndexes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final List<DataRow> rows = new ArrayList<>();
    private final List<DataRow> deletedRows = new ArrayList<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Consumer<DataTableEvent>> tableListeners = new ArrayList<>();
    private long nextInsertionOrder;
    private String name = "";
    private final List<String> keyFields = new ArrayList<>(List.of("Id"));
    private final List<String> keyFieldsView = Collections.unmodifiableList(keyFields);
    private final List<String> masterFields = new ArrayList<>(List.of("Id"));
    private final List<String> masterFieldsView = Collections.unmodifiableList(masterFields);
    private final List<String> detailFields = new ArrayList<>(List.of("Id"));
    private final List<String> detailFieldsView = Collections.unmodifiableList(detailFields);
    private String masterTableName = "";
    private int batchDepth;
    private boolean batchChanged;

    //  ● Private methods
    /** Replaces a field list in place so existing read-only views stay live. */
    private static boolean replaceFields(List<String> target, List<String> source) {
        var names = List.copyOf(source);
        if (names.isEmpty() || names.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Expected nonblank field names");
        }
        if (target.equals(names)) {
            return false;
        }
        target.clear();
        target.addAll(names);
        return true;
    }
    /** Rejects requests for new views after the table releases its default view. */
    private void requireOpenForViews() {
        if (closed) {
            throw new IllegalStateException("DataTable is closed");
        }
    }
    /** Adds a column and extends existing rows before the caller notifies listeners. */
    private void appendColumn(DataColumn<?> col) {
        insertColumn(columns.size(), col);
    }
    /** Inserts a validated column and updates the row layouts. */
    private void insertColumn(int index, DataColumn<?> col) {
        Objects.requireNonNull(col, "column");
        col.validateSchema();
        if (containsColumn(col.name())) {
            throw new IllegalArgumentException("Duplicate column: " + col.name());
        }
        if (col.unique() && (rows.size() > 1 || baselineRows().size() > 1)) {
            throw duplicateValue(col, null);
        }
        Objects.checkIndex(index, columns.size() + 1);
        col.register(this);
        columns.add(index, col);
        rebuildColumnIndexes();
        rows.forEach(row -> row.insertColumn(index));
        deletedRows.forEach(row -> row.insertColumn(index));
    }
    /** Rebuilds the name index after a schema change. */
    private void rebuildColumnIndexes() {
        columnIndexes.clear();
        for (int index = 0; index < columns.size(); index++) {
            columnIndexes.put(columns.get(index).name(), index);
        }
    }
    /** Reads and validates a property map in schema order. */
    private static Object[] readValues(List<DataColumn<?>> schema, Map<String, ?> properties) {
        Map<String, Object> namedValues = indexProperties(properties);
        Object[] values = new Object[schema.size()];
        for (int index = 0; index < schema.size(); index++) {
            DataColumn<?> col = schema.get(index);
            values[index] = col.validateValue(namedValues.get(col.name()));
        }
        return values;
    }
    /** Creates a detached row and publishes it after its initial values are ready. */
    private DataRow createDetachedRow(Object[] values, Consumer<DataRow> initialize) {
        DataRow row = new DataRow(this, values, DataRowState.Detached, 0);
        if (initialize != null) {
            initialize.accept(row);
        }
        applyNewRowContext(row);
        notifyOperation(DataTableEvent.Kind.RowCreated, row, null, null, null);
        return row;
    }
    /** Applies the change-tracking rules for a row removed from the active collection. */
    private void markRowRemoved(DataRow row) {
        row.markRemoved();
        if (row.state() == DataRowState.Deleted) {
            deletedRows.add(row);
        }
    }
    /** Detaches existing rows and clears the internal collections. */
    private void resetContents() {
        resetRows();
        columns.forEach(DataColumn::unregister);
        columns.clear();
        columnIndexes.clear();
    }
    /** Detaches all stored rows and resets their insertion order. */
    private void resetRows() {
        rows.forEach(DataRow::detach);
        deletedRows.forEach(DataRow::detach);
        rows.clear();
        deletedRows.clear();
        nextInsertionOrder = 0;
    }
    /** Notifies a snapshot of the detailed listeners. */
    private void notifyTableListeners(DataTableEvent event) {
        List.copyOf(tableListeners).forEach(listener -> listener.accept(event));
    }
    /** Validates and appends a row, then notifies the table listeners. */
    private DataRow appendLoadedRow(Object[] values) {
        validateValues(values);
        validateUniqueValues(null, values);
        for (int index = 0; index < columns.size(); index++) {
            DataColumn<?> col = columns.get(index);
            if (col.unique()) {
                validateBaselineValue(null, col, values[index]);
            }
        }
        DataRow row = new DataRow(this, values, DataRowState.Unchanged, nextInsertionOrder++);
        rows.add(row);
        changed(DataTableEvent.Kind.RowAdded, row, null, null, null);
        return row;
    }
    /** Validates the number and types of the supplied column values. */
    private void validateValues(Object[] values) {
        if (values.length != columns.size()) {
            throw new IllegalArgumentException("Expected " + columns.size() + " column values");
        }
        for (int index = 0; index < values.length; index++) {
            columns.get(index).validateValue(values[index]);
        }
    }
    /** Returns the rows that would remain after rejecting pending changes. */
    private List<DataRow> baselineRows() {
        List<DataRow> baseline = new ArrayList<>(deletedRows);
        for (DataRow row : rows) {
            if (row.state() != DataRowState.Added) {
                baseline.add(row);
            }
        }
        return baseline;
    }
    /** Checks a proposed baseline value against the other original values. */
    private void validateBaselineValue(DataRow row, DataColumn<?> col, Object value) {
        for (DataRow existing : baselineRows()) {
            if (existing != row && Objects.equals(existing.getOriginal(col), value)) {
                throw duplicateValue(col, value);
            }
        }
    }
    /** Checks a batch against the existing active or baseline values. */
    private void validateUniqueRows(List<DataRow> existing, List<DataRow> incoming, boolean baseline) {
        for (int index = 0; index < columns.size(); index++) {
            DataColumn<?> col = columns.get(index);
            if (!col.unique()) {
                continue;
            }
            Set<Object> values = new HashSet<>();
            for (DataRow row : existing) {
                values.add(baseline ? row.getOriginal(col) : row.get(index));
            }
            for (DataRow row : incoming) {
                Object value = row.get(index);
                if (!values.add(value)) {
                    throw duplicateValue(col, value);
                }
            }
        }
    }
    /** Creates the error for a duplicate value in a unique column. */
    private IllegalArgumentException duplicateValue(DataColumn<?> col, Object value) {
        return new IllegalArgumentException("Duplicate value in column " + col.name() + ": " + value);
    }

    //  ● Construction
    /** Creates a table with no columns or rows. */
    public DataTable() {
    }

    //  ● Table metadata
    /** Returns the containing data set, or null when the table stands alone. */
    public DataSet dataSet() {
        return dataSet;
    }
    /** Updates membership on behalf of the containing data set. */
    void setDataSet(DataSet dataSet) {
        this.dataSet = dataSet;
    }
    /** Returns the table name. */
    public String name() {
        return name;
    }
    /** Sets the table name. */
    public void setName(String name) {
        String newName = Objects.requireNonNullElse(name, "");
        if (!this.name.equals(newName)) {
            if (dataSet != null) {
                dataSet.validateTableName(this, newName);
            }
            String previousName = this.name;
            notifyOperation(DataTableEvent.Kind.NameChanging, null, null, previousName, newName);
            if (dataSet != null) {
                dataSet.validateTableName(this, newName);
            }
            this.name = newName;
            changed(DataTableEvent.Kind.NameChanged, null, null, previousName, newName);
        }
    }
    /** Returns the name of the key column. */
    public String keyField() {
        return keyFields.getFirst();
    }
    /** Sets the key column name. A blank name restores the default. */
    public void setKeyField(String name) {
        String newKey = name == null || name.isBlank() ? "Id" : name;
        if (!keyField().equals(newKey)) {
            keyFields.set(0, newKey);
            changed();
        }
    }
    /** Returns a live read-only view of the key fields in key order. */
    public List<String> keyFields() {
        return keyFieldsView;
    }
    /** Replaces the key fields, including the first field used by the single-field API. */
    public void setKeyFields(List<String> fields) {
        if (replaceFields(keyFields, fields)) {
            changed();
        }
    }
    /** Returns the key column index, or -1 if the column is absent. */
    public int keyFieldIndex() {
        return indexOfColumn(keyField());
    }
    /** Returns the key column, or null if the column is absent. */
    public DataColumn<?> keyFieldColumn() {
        return findColumn(keyField());
    }
    /** Returns the field name used on the master side of a relation. */
    public String masterField() {
        return masterFields.getFirst();
    }
    /** Sets the master field name. A blank name restores the default. */
    public void setMasterField(String name) {
        String field = name == null || name.isBlank() ? "Id" : name;
        if (!masterField().equals(field)) {
            masterFields.set(0, field);
            changed();
        }
    }
    /** Returns a live read-only view of the master fields in key order. */
    public List<String> masterFields() {
        return masterFieldsView;
    }
    /** Replaces the master fields, including the first field used by the single-field API. */
    public void setMasterFields(List<String> fields) {
        if (replaceFields(masterFields, fields)) {
            changed();
        }
    }
    /** Returns the field name used on the detail side of a relation. */
    public String detailField() {
        return detailFields.getFirst();
    }
    /** Sets the detail field name. A blank name uses the current key field. */
    public void setDetailField(String name) {
        String field = name == null || name.isBlank() ? keyField() : name;
        if (!detailField().equals(field)) {
            detailFields.set(0, field);
            changed();
        }
    }
    /** Returns a live read-only view of the detail fields in key order. */
    public List<String> detailFields() {
        return detailFieldsView;
    }
    /** Replaces the detail fields, including the first field used by the single-field API. */
    public void setDetailFields(List<String> fields) {
        if (replaceFields(detailFields, fields)) {
            changed();
        }
    }
    /** Returns the name of the master table. */
    public String masterTableName() {
        return masterTableName;
    }
    /** Sets the name of the master table. */
    public void setMasterTableName(String name) {
        String tableName = Objects.requireNonNullElse(name, "");
        if (!masterTableName.equals(tableName)) {
            masterTableName = tableName;
            changed();
        }
    }
    /** Returns the table name. */
    @Override
    public String toString() {
        return name;
    }

    //  ● Data views
    /** Returns the shared view, creating it on first use. The table owns this view. */
    public DataView defaultView() {
        requireOpenForViews();
        if (defaultView == null) {
            defaultView = createDataView();
        }
        return defaultView;
    }
    /** Creates an independent view that the caller is responsible for closing. */
    public DataView createDataView() {
        requireOpenForViews();
        DataView view = new DataView(this);
        openViews.add(view);
        return view;
    }

    //  ● Lifecycle
    /** Closes every view created by the table. */
    @Override
    public void close() {
        closed = true;
        RuntimeException failure = null;
        for (DataView view : List.copyOf(openViews)) {
            try {
                view.close();
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = exception;
                } else if (failure != exception) {
                    failure.addSuppressed(exception);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
    /** Reports whether the table has started closing its views. */
    boolean isClosed() {
        return closed;
    }
    /** Stops tracking a closed view and releases it if it was the default. */
    void releaseView(DataView view) {
        openViews.remove(view);
        if (defaultView == view) {
            defaultView = null;
        }
    }

    //  ● Column definition
    /** Adds a column and initializes its value to null in existing rows. */
    public void addColumn(DataColumn<?> col) {
        addColumn(columns.size(), col);
    }
    /** Inserts a column at the given position in the schema. */
    public void addColumn(int index, DataColumn<?> col) {
        insertColumn(index, col);
        changed(DataTableEvent.Kind.ColumnAdded, null, col, null, null);
    }
    /** Removes a named column and its values from both versions of every row. */
    public boolean removeColumn(String name) {
        return removeColumn(indexOfColumn(name));
    }
    /** Removes the given column instance if it belongs to this table. */
    public boolean removeColumn(DataColumn<?> col) {
        return removeColumn(indexOfColumn(col));
    }
    /** Removes the column at the given position and updates all row versions. */
    public boolean removeColumn(int index) {
        if (!containsColumn(index)) {
            return false;
        }
        DataColumn<?> col = columns.remove(index);
        col.unregister();
        rebuildColumnIndexes();
        rows.forEach(row -> row.removeColumn(index));
        deletedRows.forEach(row -> row.removeColumn(index));
        changed(DataTableEvent.Kind.ColumnRemoved, null, col, null, null);
        return true;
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
            Object[] values = readValues(loadColumns, properties);
            loaded.add(new DataRow(this, values, DataRowState.Unchanged, nextInsertionOrder + loaded.size()));
        }

        if (loadColumns != columns) {
            loadColumns.forEach(this::appendColumn);
        }
        validateUniqueRows(rows, loaded, false);
        validateUniqueRows(baselineRows(), loaded, true);
        rows.addAll(loaded);
        nextInsertionOrder += loaded.size();
        changed();
    }
    /**
     * Replaces all rows and pending row changes using the existing schema.
     * An empty input clears the rows. Loaded rows form a new baseline.
     */
    public void assignRows(List<? extends Map<String, ?>> source) {
        Objects.requireNonNull(source, "source");
        List<DataRow> loaded = new ArrayList<>();
        for (Map<String, ?> properties : source) {
            Object[] values = readValues(columns, properties);
            loaded.add(new DataRow(this, values, DataRowState.Unchanged, loaded.size()));
        }
        validateUniqueRows(List.of(), loaded, false);
        if (!loaded.isEmpty() || !rows.isEmpty() || !deletedRows.isEmpty()) {
            resetRows();
            rows.addAll(loaded);
            nextInsertionOrder = loaded.size();
            changed();
        }
    }
    /** Indexes property names without case distinctions and rejects ambiguous names. */
    static Map<String, Object> indexProperties(Map<String, ?> properties) {
        Objects.requireNonNull(properties, "source row");
        Map<String, Object> indexed = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        properties.forEach((name, value) -> {
            if (indexed.containsKey(name)) {
                throw new IllegalArgumentException("Duplicate property name: " + name);
            }
            indexed.put(name, value);
        });
        return indexed;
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
    /** Returns the number of columns. */
    public int columnCount() {
        return columns.size();
    }
    /** Returns the number of active rows. */
    public int rowCount() {
        return rows.size();
    }
    /** Projects active rows to property maps in column order. */
    public List<Map<String, Object>> toObjectList() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (DataRow row : rows) {
            result.add(row.toObject());
        }
        return result;
    }

    //  ● Row creation
    /** Creates a detached row initialized with the column defaults. */
    public DataRow newRow() {
        return newInitializedRow(null);
    }
    /** Applies initial values over the column defaults before publishing RowCreated. */
    DataRow newInitializedRow(Consumer<DataRow> initialize) {
        Object[] values = columns.stream().map(DataColumn::defaultValue).toArray();
        return createDetachedRow(values, initialize);
    }
    /** Creates a detached row from values in column order. */
    public DataRow newRow(Object... values) {
        validateValues(values);
        return createDetachedRow(values, null);
    }
    /** Adds a detached row created for this table. */
    public DataRow addRow(DataRow row) {
        row.validateAttachment(this);
        applyNewRowContext(row);
        notifyOperation(DataTableEvent.Kind.RowAdding, row, null, null, null);
        row.attach(this, nextInsertionOrder);
        nextInsertionOrder++;
        rows.add(row);
        changed(DataTableEvent.Kind.RowAdded, row, null, null, null);
        return row;
    }
    /** Creates and adds a row initialized with the column defaults. */
    public DataRow addEmptyRow() {
        return addRow(newRow());
    }
    /** Applies table-specific values when creating or attaching a new row. */
    void applyNewRowContext(DataRow row) {
    }
    /** Appends an existing row in the unchanged state. */
    public DataRow loadRow(Object... values) {
        return appendLoadedRow(values);
    }
    /** Appends a new row in the added state. */
    public DataRow addRow(Object... values) {
        return values.length == 0 ? addEmptyRow() : addRow(newRow(values));
    }

    //  ● Row deletion
    /** Returns the existing rows that have been deleted, in deletion order. */
    public List<DataRow> deletedRows() {
        return List.copyOf(deletedRows);
    }
    /**
     * Removes an active row. A new row is detached, while an existing row
     * is retained in the deleted rows. Returns false if the row is absent.
     */
    public boolean deleteRow(DataRow row) {
        if (!rows.contains(row)) {
            return false;
        }
        notifyOperation(DataTableEvent.Kind.RowRemoving, row, null, null, null);
        if (!rows.remove(row)) {
            return false;
        }
        markRowRemoved(row);
        changed(DataTableEvent.Kind.RowRemoved, row, null, null, null);
        return true;
    }
    /** Deletes every active row as a single change notification. */
    public void clearRows() {
        if (rows.isEmpty()) {
            return;
        }
        notifyOperation(DataTableEvent.Kind.RowsClearing, null, null, null, null);
        rows.forEach(this::markRowRemoved);
        rows.clear();
        changed(DataTableEvent.Kind.RowsCleared, null, null, null, null);
    }
    /** Discards all rows and pending deletions while preserving the schema. */
    void discardRows() {
        if (!rows.isEmpty() || !deletedRows.isEmpty()) {
            resetRows();
            changed();
        }
    }
    /** Clears the schema and data, including any pending changes. */
    public void clear() {
        if (!columns.isEmpty() || !rows.isEmpty() || !deletedRows.isEmpty()) {
            resetContents();
            changed();
        }
    }

    //  ● Copying and assignment
    /** Creates a new table with the same schema and no rows. */
    @Override
    public DataTable clone() {
        DataTable tbl = new DataTable();
        tbl.assignSchema(this);
        return tbl;
    }
    /** Creates an independent copy of the schema, rows, and pending changes. */
    public DataTable copy() {
        DataTable tbl = new DataTable();
        tbl.assign(this);
        return tbl;
    }
    /** Replaces the contents with the source schema and starts with no rows. */
    public void assignSchema(DataTable tblSource) {
        Objects.requireNonNull(tblSource, "source");
        if (dataSet != null) {
            dataSet.validateTableName(this, tblSource.name);
        }
        List<DataColumn<?>> sourceColumns = new ArrayList<>();
        for (DataColumn<?> col : tblSource.columns) {
            DataColumn<?> colCopy = col.copy();
            colCopy.register(this);
            sourceColumns.add(colCopy);
        }
        resetContents();
        name = tblSource.name;
        replaceFields(keyFields, tblSource.keyFields);
        replaceFields(masterFields, tblSource.masterFields);
        replaceFields(detailFields, tblSource.detailFields);
        masterTableName = tblSource.masterTableName;
        columns.addAll(sourceColumns);
        rebuildColumnIndexes();
        changed();
    }
    /** Replaces this table with a copy of the source schema and row state. */
    public void assign(DataTable tblSource) {
        Objects.requireNonNull(tblSource, "source");
        if (tblSource == this) {
            return;
        }
        beginBatch();
        try {
            assignSchema(tblSource);
            tblSource.rows.forEach(row -> rows.add(row.copyFor(this)));
            tblSource.deletedRows.forEach(row -> deletedRows.add(row.copyFor(this)));
            nextInsertionOrder = tblSource.nextInsertionOrder;
        } finally {
            endBatch();
        }
    }

    //  ● Change tracking
    /** Reports whether active rows have changed or existing rows were deleted. */
    public boolean hasChanges() {
        return !deletedRows.isEmpty() || rows.stream().anyMatch(row -> row.state() != DataRowState.Unchanged);
    }
    /** Accepts changes to one row and notifies listeners if its state changes. */
    void acceptRowChanges(DataRow row) {
        switch (row.state()) {
            case Added, Modified -> {
                for (int index = 0; index < columns.size(); index++) {
                    DataColumn<?> col = columns.get(index);
                    if (col.unique()) {
                        validateBaselineValue(row, col, row.get(index));
                    }
                }
                row.acceptValues();
            }
            case Deleted -> {
                deletedRows.remove(row);
                row.detach();
            }
            default -> {
                return;
            }
        }
        changed();
    }
    /** Takes a new baseline and detaches rows whose deletions are accepted. */
    public void acceptChanges() {
        if (!hasChanges()) {
            return;
        }
        for (DataRow row : rows) {
            if (row.state() != DataRowState.Unchanged) {
                row.acceptValues();
            }
        }
        deletedRows.forEach(DataRow::detach);
        deletedRows.clear();
        changed();
    }
    /** Restores the baseline rows and values and discards newly added rows. */
    public void rejectChanges() {
        if (!hasChanges()) {
            return;
        }
        if (!deletedRows.isEmpty()) {
            rows.addAll(deletedRows);
            rows.sort(Comparator.comparingLong(DataRow::insertionOrder));
            deletedRows.clear();
        }
        rows.removeIf(row -> {
            if (row.state() == DataRowState.Added) {
                row.markRemoved();
                return true;
            }
            if (row.state() != DataRowState.Unchanged) {
                row.restoreValues();
            }
            return false;
        });
        changed();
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
    /** Registers a listener for detailed table lifecycle events. */
    public void addTableListener(Consumer<DataTableEvent> listener) {
        tableListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a registered detailed table listener. */
    public void removeTableListener(Consumer<DataTableEvent> listener) {
        tableListeners.remove(listener);
    }
    /** Starts a batch and defers the change notification until its end. */
    public void beginBatch() {
        batchDepth++;
    }
    /** Ends a batch and publishes any changes when the outer batch ends. */
    public void endBatch() {
        if (batchDepth == 0) {
            throw new IllegalStateException("No table batch is active");
        }
        batchDepth--;
        if (batchDepth == 0 && batchChanged) {
            batchChanged = false;
            changed(DataTableEvent.Kind.BatchModified, null, null, null, null);
        }
    }
    /** Reports whether notifications are currently batched. */
    public boolean isBatch() {
        return batchDepth > 0;
    }

    //  ● Column lookup
    /** Returns the column position ignoring case, or -1 if the name is absent. */
    public int indexOfColumn(String name) {
        return name == null ? -1 : columnIndexes.getOrDefault(name, -1);
    }
    /** Returns the column position if valid, or -1. */
    public int indexOfColumn(int index) {
        return index >= 0 && index < columns.size() ? index : -1;
    }
    /** Returns the position of this exact column instance, or -1. */
    public int indexOfColumn(DataColumn<?> col) {
        int index = col == null ? -1 : indexOfColumn(col.name());
        return index >= 0 && columns.get(index) == col ? index : -1;
    }
    /** Returns the column at the given position. */
    DataColumn<?> columnAt(int index) {
        return columns.get(index);
    }
    /** Reports whether a named column exists. */
    public boolean containsColumn(String name) {
        return indexOfColumn(name) >= 0;
    }
    /** Reports whether a column exists at the given position. */
    public boolean containsColumn(int index) {
        return indexOfColumn(index) >= 0;
    }
    /** Reports whether this exact column instance belongs to the table. */
    public boolean containsColumn(DataColumn<?> col) {
        return indexOfColumn(col) >= 0;
    }
    /** Returns a named column, or null if it is absent. */
    public DataColumn<?> findColumn(String name) {
        return findColumn(indexOfColumn(name));
    }
    /** Returns the column at the given position, or null if absent. */
    public DataColumn<?> findColumn(int index) {
        return containsColumn(index) ? columns.get(index) : null;
    }
    /** Returns the supplied column if it belongs to the table, or null. */
    public DataColumn<?> findColumn(DataColumn<?> col) {
        return containsColumn(col) ? col : null;
    }
    /** Returns the index of the named column. */
    int columnIndex(String name) {
        int index = indexOfColumn(name);
        if (index < 0) {
            throw new IllegalArgumentException("Unknown column: " + name);
        }
        return index;
    }
    /** Returns the column index after validating its declared type. */
    int columnIndex(DataColumn<?> col) {
        int index = columnIndex(col.name());
        if (columns.get(index).type() != col.type()) {
            throw new IllegalArgumentException("Column type does not match: " + col.name());
        }
        return index;
    }

    //  ● Row lookup
    /** Returns the first active row matching a named column value. */
    public DataRow findRow(String columnName, Object value) {
        return findRow(indexOfColumn(columnName), value);
    }
    /** Returns the first active row matching a value in the given column. */
    public DataRow findRow(DataColumn<?> col, Object value) {
        return findRow(indexOfColumn(col), value);
    }
    /** Returns the first active row matching a value at the given column position. */
    public DataRow findRow(int index, Object value) {
        if (containsColumn(index)) {
            for (DataRow row : rows) {
                if (Objects.equals(row.get(index), value)) {
                    return row;
                }
            }
        }
        return null;
    }
    /** Returns the first active row matching the configured key value. */
    public DataRow findRowByKey(Object keyValue) {
        return findRow(keyField(), keyValue);
    }
    /** Returns all active rows matching a named column value. */
    public List<DataRow> selectRows(String columnName, Object value) {
        return selectRows(indexOfColumn(columnName), value);
    }
    /** Returns all active rows matching a value in the given column. */
    public List<DataRow> selectRows(DataColumn<?> col, Object value) {
        return selectRows(indexOfColumn(col), value);
    }
    /** Returns all active rows matching a value at the given column position. */
    public List<DataRow> selectRows(int index, Object value) {
        if (!containsColumn(index)) {
            return List.of();
        }
        return rows.stream().filter(row -> Objects.equals(row.get(index), value)).toList();
    }

    //  ● Value lookup
    /** Looks up a value by key column name and result column name. */
    public Object lookup(String keyColumn, Object keyValue, String resultColumn) {
        return lookup(indexOfColumn(keyColumn), keyValue, indexOfColumn(resultColumn));
    }
    /** Looks up a value by key column name and typed result column reference. */
    public <T> T lookup(String keyColumn, Object keyValue, DataColumn<T> colResult) {
        return lookup(indexOfColumn(keyColumn), keyValue, colResult);
    }
    /** Looks up a value by key column name and result column position. */
    public Object lookup(String keyColumn, Object keyValue, int resultIndex) {
        return lookup(indexOfColumn(keyColumn), keyValue, resultIndex);
    }
    /** Looks up a value by key column reference and result column name. */
    public Object lookup(DataColumn<?> colKey, Object keyValue, String resultColumn) {
        return lookup(indexOfColumn(colKey), keyValue, indexOfColumn(resultColumn));
    }
    /** Looks up a value by key column reference and typed result column reference. */
    public <T> T lookup(DataColumn<?> colKey, Object keyValue, DataColumn<T> colResult) {
        return lookup(indexOfColumn(colKey), keyValue, colResult);
    }
    /** Looks up a value by key column reference and result column position. */
    public Object lookup(DataColumn<?> colKey, Object keyValue, int resultIndex) {
        return lookup(indexOfColumn(colKey), keyValue, resultIndex);
    }
    /** Looks up a value by key column position and result column name. */
    public Object lookup(int keyIndex, Object keyValue, String resultColumn) {
        return lookup(keyIndex, keyValue, indexOfColumn(resultColumn));
    }
    /** Looks up a value by key column position and typed result column reference. */
    public <T> T lookup(int keyIndex, Object keyValue, DataColumn<T> colResult) {
        return colResult == null ? null : colResult.type().cast(lookup(keyIndex, keyValue, indexOfColumn(colResult)));
    }
    /** Looks up a value by key column position and result column position. */
    public Object lookup(int keyIndex, Object keyValue, int resultIndex) {
        DataRow row = containsColumn(resultIndex) ? findRow(keyIndex, keyValue) : null;
        return row == null ? null : row.get(resultIndex);
    }

    //  ● Table updates
    /** Notifies a snapshot of the table listeners. */
    void changed() {
        changed(DataTableEvent.Kind.TableChanged, null, null, null, null);
    }
    /** Publishes a lifecycle event without refreshing views or marking the batch dirty. */
    void notifyOperation(DataTableEvent.Kind kind, DataRow row, DataColumn<?> col, Object oldValue, Object newValue) {
        notifyOperation(new DataTableEvent(this, kind, row, col, oldValue, newValue));
    }
    /** Publishes an event carrying the operation's full details. */
    void notifyOperation(DataTableEvent event) {
        if (!isBatch() && !tableListeners.isEmpty()) {
            notifyTableListeners(event);
        }
    }
    /** Publishes a completed operation or defers it to the outer batch. */
    void changed(DataTableEvent.Kind kind, DataRow row, DataColumn<?> col, Object oldValue, Object newValue) {
        changed(new DataTableEvent(this, kind, row, col, oldValue, newValue));
    }
    /** Refreshes views before publishing the details of a completed operation. */
    void changed(DataTableEvent event) {
        if (isBatch()) {
            batchChanged = true;
            return;
        }
        List.copyOf(listeners).forEach(Runnable::run);
        if (!tableListeners.isEmpty()) {
            notifyTableListeners(event);
        }
    }

    //  ● Unique columns
    /** Checks all proposed values against other active rows. */
    void validateUniqueValues(DataRow row, Object[] values) {
        for (int index = 0; index < columns.size(); index++) {
            validateUniqueValue(row, index, values[index]);
        }
    }
    /** Checks a proposed value against the active rows in a unique column. */
    void validateUniqueValue(DataRow row, int index, Object value) {
        DataColumn<?> col = columns.get(index);
        if (col.unique()) {
            for (DataRow existing : rows) {
                if (existing != row && Objects.equals(existing.get(index), value)) {
                    throw duplicateValue(col, value);
                }
            }
        }
    }
}
