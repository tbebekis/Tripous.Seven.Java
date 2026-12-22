/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.data.internal.DataValueComparer;
import tripous.data.internal.expressions.DataExpression;
import tripous.data.internal.expressions.ExpressionManager;
import tripous.data.internal.expressions.RowFilterExpression;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Holds typed columns and rows independently of a UI toolkit. */
public class DataTable implements AutoCloseable {
    private final Map<String, Object> extendedProperties = new LinkedHashMap<>();
    private DataSet dataSet;
    private DataView defaultView;
    private ExpressionManager expressionManager;
    private DataValueComparer comparer;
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
    private int batchDepth;
    private boolean batchChanged;

    //  ● Private methods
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
        Objects.checkIndex(index, columns.size() + 1);
        if (col.isComputed()) {
            col.register(this, () -> insertComputedColumn(index, col));
            return;
        }
        Object initial = col.allowDbNull() ? null : col.defaultValue();
        if (!defersDataConstraints()) {
            if (!rows.isEmpty() || !deletedRows.isEmpty()) {
                col.checkNull(initial);
            }
            if (col.unique() && (rows.size() > 1 || baselineRows().size() > 1)) {
                throw duplicateValue(col, initial);
            }
        }
        col.register(this);
        columns.add(index, col);
        rebuildColumnIndexes();
        rows.forEach(row -> row.insertColumn(index, initial));
        deletedRows.forEach(row -> row.insertColumn(index, initial));
    }
    /** Exposes the prospective schema to binding and restores the old layout on failure. */
    private void insertComputedColumn(int index, DataColumn<?> col) {
        columns.add(index, col);
        rebuildColumnIndexes();
        try {
            applyExpressionChange(col, col.formula(), index);
        } catch (RuntimeException | Error ex) {
            columns.remove(index);
            rebuildColumnIndexes();
            throw ex;
        }
    }
    /** Stages the entire table before publishing a new plan or any of its calculated values. */
    private void applyExpressionChange(DataColumn<?> col, DataExpression formula, int insertion) {
        var manager = expressionManager == null ? new ExpressionManager(this) : expressionManager;
        var next = formula == null ? manager.withoutExpression(col) : manager.withExpression(col, formula);
        int target = columnIndex(col);
        Consumer<Object[]> calculate = values -> {
            if (formula == null) {
                values[target] = col.validateStoredValue(col.defaultValue());
            }
            calculateExpressions(next, values);
        };
        var updates = new ArrayList<Runnable>(rows.size() + deletedRows.size());
        for (var row : rows) {
            updates.add(row.stageSchemaUpdate(insertion, calculate));
        }
        for (var row : deletedRows) {
            updates.add(row.stageSchemaUpdate(insertion, calculate));
        }
        updates.forEach(Runnable::run);
        expressionManager = next.hasExpressions() ? next : null;
    }
    /** Rebuilds the name index after a schema change. */
    private void rebuildColumnIndexes() {
        columnIndexes.clear();
        for (int index = 0; index < columns.size(); index++) {
            columnIndexes.put(columns.get(index).name(), index);
        }
    }
    /** Fills computed slots in a private buffer using the specified calculation plan. */
    private void calculateExpressions(ExpressionManager manager, Object[] values) {
        calculateExpressions(manager, values, comparer);
    }
    /** Uses proposed settings without publishing them during validation. */
    private void calculateExpressions(ExpressionManager manager, Object[] values, DataValueComparer rules) {
        manager.evaluateAll(source -> values[columnIndex(source)], rules).forEach((result, value) ->
                values[columnIndex(result)] = result.validateStoredValue(value));
    }
    /** Reads ordinary inputs in schema order and computes the baseline before publishing the row. */
    private Object[] readValues(List<DataColumn<?>> schema, Map<String, ?> properties) {
        Map<String, Object> namedValues = indexProperties(properties);
        Object[] values = new Object[schema.size()];
        for (int index = 0; index < schema.size(); index++) {
            DataColumn<?> col = schema.get(index);
            if (!col.isComputed()) {
                values[index] = col.validateStoredValue(namedValues.get(col.name()));
            }
        }
        calculateExpressions(values);
        return values;
    }
    /** Creates a detached row and publishes it after its initial values are ready. */
    private DataRow createDetachedRow(Object[] values, Consumer<DataRow> initialize) {
        DataRow row = new DataRow(this, values, DataRowState.Detached, 0);
        if (initialize != null) {
            initialize.accept(row);
        }
        applyNewRowContext(row);
        onNewRowAdding(row);
        return row;
    }
    /** Applies the change-tracking rules for a row removed from the active collection. */
    private void markRowRemoved(DataRow row) {
        row.markRemoved();
        if (row.state() == DataRowState.Deleted) {
            deletedRows.add(row);
        }
    }
    /** Releases filter bindings before the table discards its schema. */
    void resetRowFilters() {
        openViews.forEach(DataView::resetRowFilter);
    }
    /** Detaches existing rows and clears the internal collections. */
    private void resetContents() {
        resetRowFilters();
        resetRows();
        columns.forEach(DataColumn::unregister);
        expressionManager = null;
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
    /** Maps one version by destination name, leaving calculated slots for the destination plan. */
    private Object[] importValues(DataRow source, boolean original) {
        var values = new Object[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            var col = columns.get(i);
            if (!col.isComputed()) {
                var colSource = source.findColumn(col.name());
                Object value = colSource == null ? col.defaultValue()
                        : original ? source.getOriginal(colSource) : source.get(colSource);
                value = importValue(value, col.type());
                values[i] = original ? col.validateStoredValue(value) : col.validateValue(value);
            }
        }
        return values;
    }
    /** Copies binary data and converts numeric widths without silently truncating integer values. */
    private static Object importValue(Object value, Class<?> type) {
        if (value instanceof byte[] bytes) {
            return bytes.clone();
        }
        if (value instanceof Number number && !type.isInstance(value)) {
            var decimal = number instanceof BigDecimal amount ? amount : new BigDecimal(number.toString());
            if (type == Long.class) {
                return decimal.longValueExact();
            }
            if (type == Integer.class) {
                return decimal.intValueExact();
            }
            if (type == Short.class) {
                return decimal.shortValueExact();
            }
            if (type == Byte.class) {
                return decimal.byteValueExact();
            }
            if (type == BigDecimal.class) {
                return decimal;
            }
            if (type == Double.class && Double.isFinite(number.doubleValue())) {
                return number.doubleValue();
            }
            if (type == Float.class && Float.isFinite(number.floatValue())) {
                return number.floatValue();
            }
        }
        return value;
    }
    /** Appends a fully calculated baseline after checking its schema and constraints. */
    DataRow appendLoadedRow(Object[] values) {
        validateValues(values, false);
        validateRowValues(null, values);
        validateBaselineKeys(values);
        DataRow row = new DataRow(this, values, DataRowState.Unchanged, nextInsertionOrder++);
        rows.add(row);
        onRowAdded(row);
        return row;
    }
    /** Checks row layout and optionally ignores placeholders for calculated columns. */
    private void validateValues(Object[] values, boolean inputsOnly) {
        if (values.length != columns.size()) {
            throw new IllegalArgumentException("Expected " + columns.size() + " column values");
        }
        for (int index = 0; index < values.length; index++) {
            var col = columns.get(index);
            if (!inputsOnly || !col.isComputed()) {
                col.validateValue(values[index]);
            }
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
    /** Checks unique keys against the values that rejecting all changes would restore. */
    void validateBaselineKeys(Object[] values) {
        for (int index = 0; index < columns.size(); index++) {
            var col = columns.get(index);
            if (col.unique()) {
                validateBaselineValue(null, col, values[index]);
            }
        }
    }
    /** Checks a proposed baseline value against the other original values. */
    private void validateBaselineValue(DataRow row, DataColumn<?> col, Object value) {
        if (defersDataConstraints()) {
            return;
        }
        for (DataRow existing : baselineRows()) {
            if (existing != row && valuesEqual(existing.getOriginal(col), value)) {
                throw duplicateValue(col, value);
            }
        }
    }
    /** Checks a batch against the existing active or baseline values. */
    private void validateUniqueRows(List<DataRow> existing, List<DataRow> incoming, boolean baseline) {
        if (!defersDataConstraints()) {
            checkUniqueRows(existing, incoming, baseline);
        }
    }
    /** Checks uniqueness against either the current or original values. */
    private void checkUniqueRows(List<DataRow> existing, List<DataRow> incoming, boolean baseline) {
        checkUniqueRows(existing, incoming, baseline, comparer);
    }
    /** Checks the proposed collation before changing the table or any row versions. */
    private void checkUniqueRows(List<DataRow> existing, List<DataRow> incoming, boolean baseline, DataValueComparer rules) {
        for (int index = 0; index < columns.size(); index++) {
            DataColumn<?> col = columns.get(index);
            if (!col.unique()) {
                continue;
            }
            Set<Object> values = new HashSet<>();
            for (DataRow row : existing) {
                values.add(rules.key(baseline ? row.getOriginal(col) : row.get(index)));
            }
            for (DataRow row : incoming) {
                Object value = baseline ? row.getOriginal(col) : row.get(index);
                if (!values.add(rules.key(value))) {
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
        this(Locale.getDefault(Locale.Category.FORMAT));
    }
    /** Initializes the default comparison culture before any views exist. */
    DataTable(Locale locale) {
        comparer = new DataValueComparer(locale, false);
    }

    //  ● Value comparisons
    /** Reports whether text values distinguish case. Column names always ignore case. */
    public boolean caseSensitive() {
        return comparer.caseSensitive();
    }
    /** Revalidates unique keys and recalculates both row versions before publishing a change. */
    public void setCaseSensitive(boolean value) {
        stageComparison(locale(), value).run();
    }
    /** Returns the locale used to compare text values in this table. */
    public Locale locale() {
        return comparer.locale();
    }
    /** Changes the text comparison culture without converting stored input values. */
    public void setLocale(Locale value) {
        stageComparison(value, caseSensitive()).run();
    }
    /** Compares row values for lookup and relationships, independently of edit detection. */
    boolean valuesEqual(Object left, Object right) {
        return comparer.matches(left, right);
    }
    /** Prepares an atomic change for this table or for a branch being activated. */
    Runnable stageComparison(Locale locale, boolean caseSensitive) {
        if (locale().equals(locale) && caseSensitive() == caseSensitive) {
            return () -> {};
        }
        var next = new DataValueComparer(locale, caseSensitive);
        checkUniqueRows(List.of(), rows, false, next);
        checkUniqueRows(List.of(), baselineRows(), true, next);
        var updates = new ArrayList<Runnable>();
        if (hasExpressions()) {
            Consumer<Object[]> calculate = values -> calculateExpressions(expressionManager, values, next);
            rows.forEach(row -> updates.add(row.stageSchemaUpdate(-1, calculate)));
            deletedRows.forEach(row -> updates.add(row.stageSchemaUpdate(-1, calculate)));
        }
        return () -> {
            comparer = next;
            updates.forEach(Runnable::run);
            changed();
        };
    }

    //  ● Table metadata
    /** Returns live metadata. Schema copies have a separate map with the same values. */
    public Map<String, Object> extendedProperties() {
        return extendedProperties;
    }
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
    /** Adds a column, using its default for a required ordinary column and null for a nullable one. */
    public void addColumn(DataColumn<?> col) {
        addColumn(columns.size(), col);
    }
    /** Inserts a column at the given position in the schema. */
    public void addColumn(int index, DataColumn<?> col) {
        insertColumn(index, col);
        changed(DataTableEvent.Kind.ColumnAdded, null, col, null, null);
    }
    /** Recalculates an attached column before its new definition is published to listeners. */
    void replaceExpression(DataColumn<?> col, DataExpression formula) {
        applyExpressionChange(col, formula, -1);
    }
    /** Keeps ordinary single-cell edits on the direct path when no calculations are configured. */
    boolean hasExpressions() {
        return expressionManager != null;
    }
    /** Calculates a complete row in a private buffer before attachment or loading. */
    void calculateExpressions(Object[] values) {
        if (expressionManager != null) {
            calculateExpressions(expressionManager, values);
        }
    }
    /** Calculates only downstream fields against the entire proposed edit, in dependency order. */
    Map<DataColumn<?>, Object> evaluateAffected(List<DataTableEvent.ColumnChange> inputs, Object[] proposed) {
        if (expressionManager == null) {
            return Map.of();
        }
        var sources = inputs.stream().map(DataTableEvent.ColumnChange::column).toList();
        return expressionManager.evaluateAffected(sources, col -> proposed[columnIndex(col)], comparer);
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
        DataColumn<?> col = columns.get(index);
        if (openViews.stream().anyMatch(view -> view.filterDependsOn(col))) {
            throw new IllegalStateException("Column is referenced by a view filter: " + col.name());
        }
        if (expressionManager != null) {
            if (expressionManager.hasDependents(col)) {
                throw new IllegalStateException("Column is referenced by an expression: " + col.name());
            }
            if (col.isComputed()) {
                var next = expressionManager.withoutExpression(col);
                expressionManager = next.hasExpressions() ? next : null;
            }
        }
        columns.remove(index);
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
    /** Applies initial values over the column defaults before publishing NewRowAdding. */
    DataRow newInitializedRow(Consumer<DataRow> initialize) {
        Object[] values = columns.stream().map(DataColumn::defaultValue).toArray();
        return createDetachedRow(values, initialize);
    }
    /** Creates a detached row from values in column order. */
    public DataRow newRow(Object... values) {
        validateValues(values, false);
        return createDetachedRow(values, null);
    }
    /** Adds a detached row created for this table. */
    public DataRow addRow(DataRow row) {
        return addRow(row, null);
    }
    /** Adds a row and optionally prepares its selection before notifying views. */
    DataRow addRow(DataRow row, Runnable prepareSelection) {
        row.validateAttachment(this);
        applyNewRowContext(row);
        onRowAdding(row);
        row.attach(this, nextInsertionOrder);
        nextInsertionOrder++;
        rows.add(row);
        if (prepareSelection != null) {
            prepareSelection.run();
        }
        onRowAdded(row);
        return row;
    }
    /** Creates and adds a row initialized with the column defaults. */
    public DataRow addEmptyRow() {
        return addRow(newRow());
    }
    /** Applies table-specific values when creating or attaching a new row. */
    void applyNewRowContext(DataRow row) {
    }
    /** Appends a baseline row in schema order, replacing any supplied computed values. */
    public DataRow loadRow(Object... values) {
        if (hasExpressions()) {
            validateValues(values, true);
            values = java.util.Arrays.copyOf(values, values.length, Object[].class);
            calculateExpressions(values);
        }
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
        onRowRemoving(row);
        if (!rows.remove(row)) {
            return false;
        }
        markRowRemoved(row);
        onRowRemoved(row);
        return true;
    }
    /** Deletes every active row as a single change notification. */
    public void clearRows() {
        if (rows.isEmpty()) {
            return;
        }
        onRowsClearing();
        rows.forEach(this::markRowRemoved);
        rows.clear();
        onRowsCleared();
    }
    /** Discards all rows and pending deletions while preserving the schema. */
    void discardRows() {
        if (!rows.isEmpty() || !deletedRows.isEmpty()) {
            onRowsClearing();
            resetRows();
            onRowsCleared();
        }
    }
    /** Clears the schema and data, including any pending changes. */
    public void clear() {
        if (columns.isEmpty() && rows.isEmpty() && deletedRows.isEmpty()) {
            resetRowFilters();
        } else {
            onRowsClearing();
            resetContents();
            onRowsCleared();
        }
    }

    //  ● Copying and assignment
    /**
     * Appends an independent row with its current and original values and change state.
     * Matches columns by name, uses destination defaults for absent columns and evaluates
     * destination expressions. Null and detached rows are ignored. Deleted rows enter
     * the deletion list directly, without invoking deletion callbacks.
     */
    public void importRow(DataRow source) {
        if (source == null || source.state() == DataRowState.Detached) {
            return;
        }
        var state = source.state();
        var values = importValues(source, false);
        var original = state == DataRowState.Modified || state == DataRowState.Deleted
                ? importValues(source, true) : null;
        var row = new DataRow(this, values, DataRowState.Detached, 0);
        if (state != DataRowState.Deleted) {
            onRowAdding(row);
        }
        row.attach(this, nextInsertionOrder, state, original);
        nextInsertionOrder++;
        if (state == DataRowState.Deleted) {
            deletedRows.add(row);
        } else {
            rows.add(row);
        }
        onRowImported(row);
    }
    /** Publishes an imported row once, with its final change state. */
    void onRowImported(DataRow row) {
        onRowAdded(row);
    }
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
    /** Copies the schema without rows, resolving expressions only after all destination columns exist. */
    public void assignSchema(DataTable tblSource) {
        Objects.requireNonNull(tblSource, "source");
        if (dataSet != null) {
            dataSet.validateTableName(this, tblSource.name);
        }
        boolean bindExpressions = tblSource.hasExpressions();
        List<DataColumn<?>> sourceColumns = new ArrayList<>();
        for (DataColumn<?> col : tblSource.columns) {
            DataColumn<?> colCopy = col.copy();
            colCopy.register(this);
            sourceColumns.add(colCopy);
        }
        resetContents();
        name = tblSource.name;
        comparer = new DataValueComparer(tblSource.locale(), tblSource.caseSensitive());
        if (tblSource != this) {
            extendedProperties.clear();
            extendedProperties.putAll(tblSource.extendedProperties);
        }
        columns.addAll(sourceColumns);
        rebuildColumnIndexes();
        if (bindExpressions) {
            expressionManager = ExpressionManager.bindSchema(this, DataColumn::formula);
        }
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
            // Both versions already contain their calculated values. Preserve them without replaying edits.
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
        onChangesAccepting();
        for (DataRow row : rows) {
            if (row.state() != DataRowState.Unchanged) {
                row.acceptValues();
            }
        }
        deletedRows.forEach(DataRow::detach);
        deletedRows.clear();
        onChangesAccepted();
    }
    /** Restores the baseline rows and values and discards newly added rows. */
    public void rejectChanges() {
        if (!hasChanges()) {
            return;
        }
        onChangesRejecting();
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
        onChangesRejected();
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
    /** Reports whether table changes are waiting for the outermost batch. */
    boolean hasPendingBatchChanges() {
        return batchChanged;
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
                if (valuesEqual(row.get(index), value)) {
                    return row;
                }
            }
        }
        return null;
    }
    /** Returns an unmodifiable snapshot of matching active row references in table order. */
    public List<DataRow> selectRows(Predicate<DataRow> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return rows().stream().filter(predicate).toList();
    }
    /** Selects active rows in table order, ignoring view filters. Null or blank text selects all. */
    public List<DataRow> selectRows(String expression) {
        return selectMatchingRows(rows, expression);
    }
    /** Uses current table settings for both one-time and persistent row filters. */
    boolean matchesFilter(DataRow row, RowFilterExpression filter) {
        return filter.matches(row, comparer);
    }
    /** Applies a one-time expression to a table or view without changing its selection or order. */
    List<DataRow> selectMatchingRows(List<DataRow> source, String expression) {
        if (expression == null || expression.isBlank()) {
            return List.copyOf(source);
        }
        var filter = new RowFilterExpression(this, expression);
        return source.stream().filter(row -> matchesFilter(row, filter)).toList();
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
        return rows.stream().filter(row -> valuesEqual(row.get(index), value)).toList();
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

    //  ● Lifecycle hooks
    /** Runs after initializing a detached row and publishes the event when notifications are enabled. */
    protected void onNewRowAdding(DataRow row) {
        notifyOperation(DataTableEvent.Kind.NewRowAdding, row, null, null, null);
    }
    /** Runs before attaching a row and publishes the event when notifications are enabled. */
    protected void onRowAdding(DataRow row) {
        notifyOperation(DataTableEvent.Kind.RowAdding, row, null, null, null);
    }
    /** Runs after attaching a row and publishes the event when notifications are enabled. */
    protected void onRowAdded(DataRow row) {
        changed(DataTableEvent.Kind.RowAdded, row, null, null, null);
    }
    /** Runs before removing an active row and publishes the event when notifications are enabled. */
    protected void onRowRemoving(DataRow row) {
        notifyOperation(DataTableEvent.Kind.RowRemoving, row, null, null, null);
    }
    /** Runs after removing an active row and publishes the event when notifications are enabled. */
    protected void onRowRemoved(DataRow row) {
        changed(DataTableEvent.Kind.RowRemoved, row, null, null, null);
    }
    /** Runs before clearing rows and publishes the event when notifications are enabled. */
    protected void onRowsClearing() {
        notifyOperation(DataTableEvent.Kind.RowsClearing, null, null, null, null);
    }
    /** Runs after clearing rows and publishes the event when notifications are enabled. */
    protected void onRowsCleared() {
        changed(DataTableEvent.Kind.RowsCleared, null, null, null, null);
    }
    /** Runs after validation and before one or more column values change. */
    protected void onColumnChanging(DataTableEvent event) {
        notifyOperation(event);
    }
    /** Runs after applying the column values and updating the row state. */
    protected void onColumnChanged(DataTableEvent event) {
        changed(event);
    }
    /** Runs before pending table changes become the new baseline. */
    protected void onChangesAccepting() {
        notifyOperation(DataTableEvent.Kind.ChangesAccepting, null, null, null, null);
    }
    /** Runs after accepting pending table changes and before notifying observers. */
    protected void onChangesAccepted() {
        changed(DataTableEvent.Kind.ChangesAccepted, null, null, null, null);
    }
    /** Runs before restoring the table's baseline. */
    protected void onChangesRejecting() {
        notifyOperation(DataTableEvent.Kind.ChangesRejecting, null, null, null, null);
    }
    /** Runs after restoring the baseline and before notifying observers. */
    protected void onChangesRejected() {
        changed(DataTableEvent.Kind.ChangesRejected, null, null, null, null);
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

    //  ● Data constraints
    /** Reports whether row writes may defer nullability, length and uniqueness checks. */
    boolean defersDataConstraints() {
        return false;
    }
    /** Checks active values and the original values that rejection could restore. */
    void checkNoNulls(DataColumn<?> col) {
        int index = columnIndex(col);
        for (var row : rows) {
            if (row.get(index) == null || (row.state() != DataRowState.Added && row.getOriginal(col) == null)) {
                throw new NoNullAllowedException(col.name());
            }
        }
        for (var row : deletedRows) {
            if (row.getOriginal(col) == null) {
                throw new NoNullAllowedException(col.name());
            }
        }
    }
    /** Checks both the current rows and the baseline used by rejectChanges. */
    void checkLoadedDataConstraints() {
        var baseline = baselineRows();
        checkUniqueRows(List.of(), rows, false);
        checkUniqueRows(List.of(), baseline, true);
        for (DataColumn<?> col : columns) {
            if (!col.allowDbNull()) {
                checkNoNulls(col);
            }
            if (col.maxLength() >= 0) {
                rows.forEach(row -> col.checkValueLength(row.get(col)));
                baseline.forEach(row -> col.checkValueLength(row.getOriginal(col)));
            }
        }
    }
    /** Checks nullability and uniqueness of the complete proposed row. */
    void validateRowValues(DataRow row, Object[] values) {
        for (int index = 0; index < columns.size(); index++) {
            validateRowValue(row, index, values[index]);
        }
    }
    /** Checks the constraints for one attached or proposed cell. */
    void validateRowValue(DataRow row, int index, Object value) {
        if (defersDataConstraints()) {
            return;
        }
        DataColumn<?> col = columns.get(index);
        col.checkNull(value);
        if (col.unique()) {
            for (DataRow existing : rows) {
                if (existing != row && valuesEqual(existing.get(index), value)) {
                    throw duplicateValue(col, value);
                }
            }
        }
    }
}
