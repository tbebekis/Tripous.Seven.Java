/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** A row whose values follow the column order of its table. */
public final class DataRow {
    private final DataTable tbl;
    private long insertionOrder;
    private List<DataColumn<?>> detachedColumns;
    private Object[] values;
    private Object[] originalValues;
    private DataRowState state;

    //  ● Private methods
    /** Inserts a null into a value array. */
    private static Object[] insertValue(Object[] source, int index) {
        Object[] result = Arrays.copyOf(source, source.length + 1);
        System.arraycopy(source, index, result, index + 1, source.length - index);
        result[index] = null;
        return result;
    }
    /** Removes a position from a value array. */
    private static Object[] removeValue(Object[] source, int index) {
        Object[] result = Arrays.copyOf(source, source.length - 1);
        System.arraycopy(source, index + 1, result, index, source.length - index - 1);
        return result;
    }
    /** Notifies listeners before changing an attached row. */
    private void valuesChanging(DataColumn<?> col, Object oldValue, Object newValue) {
        if (state != DataRowState.Detached) {
            tbl.onColumnChanging(new DataTableEvent(tbl, DataTableEvent.Kind.ColumnChanging, this, col, oldValue, newValue));
        }
    }
    /** Updates the row state and notifies the table after an edit. */
    private void valuesChanged(DataColumn<?> col, Object oldValue, Object newValue) {
        markModified();
        if (state != DataRowState.Detached) {
            tbl.onColumnChanged(new DataTableEvent(tbl, DataTableEvent.Kind.ColumnChanged, this, col, oldValue, newValue));
        }
    }
    /** Retains the single-cell event fields only when a set operation changes exactly one value. */
    private DataTableEvent editEvent(DataTableEvent.Kind kind, List<DataTableEvent.ColumnChange> changes,
                                     boolean single) {
        if (single && changes.size() == 1) {
            var change = changes.getFirst();
            return new DataTableEvent(tbl, kind, this, change.column(), change.oldValue(), change.newValue(), changes);
        }
        return new DataTableEvent(tbl, kind, this, null, null, null, changes);
    }
    /** Prepares direct and computed changes together. No row value is written before the pre-change hook returns. */
    private void applyEdit(Object[] updated, List<DataTableEvent.ColumnChange> changes, boolean single) {
        if (changes.isEmpty()) {
            return;
        }
        if (state == DataRowState.Detached) {
            values = updated;
            return;
        }
        int inputCount = changes.size();
        for (var entry : tbl.evaluateAffected(changes, updated).entrySet()) {
            var col = entry.getKey();
            int index = tbl.columnIndex(col);
            Object result = col.validateValue(entry.getValue());
            if (!Objects.equals(values[index], result)) {
                updated[index] = result;
                changes.add(new DataTableEvent.ColumnChange(col, values[index], result));
            }
        }
        tbl.validateRowValues(this, updated);
        // Schema changes and staged edits replace the array. Direct edits may change it in place.
        Object[] before = values;
        Object[] snapshot = tbl.hasExpressions() ? null : values.clone();
        DataRowState previousState = state;
        tbl.onColumnChanging(editEvent(DataTableEvent.Kind.ColumnChanging, changes, single));
        requireEditable();
        if (state != previousState || before != values || (snapshot != null && !Arrays.equals(snapshot, values))) {
            throw new ConcurrentModificationException("Row or schema changed during ColumnChanging");
        }
        for (int i = 0; i < changes.size(); i++) {
            var change = changes.get(i);
            if (i < inputCount) {
                requireWritable(change.column());
            }
            change.column().validateValue(change.newValue());
        }
        tbl.validateRowValues(this, updated);
        values = updated;
        markModified();
        tbl.onColumnChanged(editEvent(DataTableEvent.Kind.ColumnChanged, changes, single));
    }
    /** Marks a baseline row as modified. */
    private void markModified() {
        if (state == DataRowState.Unchanged) {
            state = DataRowState.Modified;
        }
    }
    /** Rejects attempts to edit deleted rows. */
    private void requireEditable() {
        if (state == DataRowState.Deleted) {
            throw new IllegalStateException("Cannot edit a deleted row");
        }
    }
    /** Allows initialization before attachment and protects even same-value assignments afterwards. */
    private void requireWritable(DataColumn<?> col) {
        if (state != DataRowState.Detached && col.readOnly()) {
            throw new ReadOnlyException(col.name());
        }
    }
    /** Returns the schema that matches the row's stored values. */
    private List<DataColumn<?>> schema() {
        return detachedColumns == null ? tbl.columns() : detachedColumns;
    }
    /** Resolves a name against the current or detached schema. */
    private int columnIndex(String name) {
        int index = indexOfColumn(name);
        if (index < 0) {
            throw new IllegalArgumentException("Unknown column: " + name);
        }
        return index;
    }
    /** Resolves a typed column against the row's current or detached schema. */
    private int columnIndex(DataColumn<?> col) {
        if (detachedColumns == null) {
            return tbl.columnIndex(col);
        }
        int index = columnIndex(col.name());
        if (detachedColumns.get(index).type() != col.type()) {
            throw new IllegalArgumentException("Column type does not match: " + col.name());
        }
        return index;
    }

    //  ● Construction
    /** Creates a row with a copy of the supplied values. */
    DataRow(DataTable tbl, Object[] values, DataRowState state, long insertionOrder) {
        this.tbl = tbl;
        this.insertionOrder = insertionOrder;
        this.values = values.clone();
        this.state = state;
        if (state == DataRowState.Detached) {
            detachedColumns = tbl.columns();
        }
        if (state == DataRowState.Unchanged) {
            originalValues = values.clone();
        }
    }

    //  ● Row state
    /** Returns the table that created this row, including while it is detached. */
    public DataTable table() {
        return tbl;
    }
    /** Returns the current change state of the row. */
    public DataRowState state() {
        return state;
    }
    /** Removes this row from its table if it is active. */
    public boolean remove() {
        return tbl.deleteRow(this);
    }
    /** Returns the stable table order assigned when the row was created. */
    long insertionOrder() {
        return insertionOrder;
    }
    /** Detaches a newly added row or marks an existing row as deleted. */
    void markRemoved() {
        if (state == DataRowState.Added) {
            detach();
        } else {
            state = DataRowState.Deleted;
        }
    }
    /** Checks whether this row still matches the schema of its owning table. */
    void validateAttachment(DataTable owner) {
        if (tbl != owner || state != DataRowState.Detached || detachedColumns.size() != tbl.columnCount()) {
            throw new IllegalArgumentException("Expected a detached row with the current table schema");
        }
        for (int index = 0; index < detachedColumns.size(); index++) {
            DataColumn<?> previous = detachedColumns.get(index);
            DataColumn<?> current = tbl.columnAt(index);
            if (!previous.name().equalsIgnoreCase(current.name()) || previous.type() != current.type()) {
                throw new IllegalArgumentException("Expected a detached row with the current table schema");
            }
            current.validateValue(values[index]);
        }
    }
    /** Attaches a detached row after validating its proposed values. */
    void attach(DataTable owner, long order) {
        attach(owner, order, DataRowState.Added, null);
    }
    /** Validates both versions before making an imported row part of its destination table. */
    void attach(DataTable owner, long order, DataRowState targetState, Object[] baseline) {
        validateAttachment(owner);
        Object[] proposed = values;
        if (tbl.hasExpressions()) {
            proposed = Arrays.copyOf(values, values.length, Object[].class);
            tbl.calculateExpressions(proposed);
        }
        if (targetState != DataRowState.Deleted) {
            tbl.validateRowValues(this, proposed);
        }
        if (targetState == DataRowState.Unchanged) {
            baseline = proposed.clone();
        } else if (baseline != null) {
            tbl.calculateExpressions(baseline);
        }
        if (baseline != null) {
            tbl.validateBaselineKeys(baseline);
        }
        values = proposed;
        originalValues = baseline;
        detachedColumns = null;
        insertionOrder = order;
        state = targetState;
    }

    //  ● Change tracking
    /** Accepts this row's pending changes in its owning table. */
    public void acceptChanges() {
        tbl.acceptRowChanges(this);
    }
    /** Marks a restored baseline as modified without inventing earlier values. */
    void setModified() {
        if (state != DataRowState.Unchanged) {
            throw new IllegalStateException("Only an unchanged row can be marked as modified.");
        }
        markModified();
        tbl.changed();
    }
    /** Makes the current values the baseline for subsequent edits. */
    void acceptValues() {
        originalValues = values.clone();
        state = DataRowState.Unchanged;
    }
    /** Restores the baseline values and marks the row unchanged. */
    void restoreValues() {
        values = originalValues.clone();
        state = DataRowState.Unchanged;
    }
    /** Detaches this row and preserves the schema needed to read its values. */
    void detach() {
        detachedColumns = tbl.columns();
        originalValues = null;
        state = DataRowState.Detached;
    }
    /** Copies values, baseline, and state for another table with the same schema. */
    DataRow copyFor(DataTable owner) {
        DataRow copy = new DataRow(owner, values, state, insertionOrder);
        copy.originalValues = originalValues == null ? null : originalValues.clone();
        return copy;
    }

    //  ● Object projection
    /** Returns the current values as a property map in column order. */
    public Map<String, Object> toObject() {
        List<DataColumn<?>> schema = schema();
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int index = 0; index < schema.size(); index++) {
            properties.put(schema.get(index).name(), get(index));
        }
        return properties;
    }
    /** Applies matching properties as edits. Omitted properties retain their values. */
    public void fromObject(Map<String, ?> properties) {
        fromObject(properties, Set.of());
    }
    /** Applies matching properties together. Exclude read-only columns when editing an attached row. */
    public void fromObject(Map<String, ?> properties, Set<String> excludedColumns) {
        requireEditable();
        Map<String, Object> namedValues = DataTable.indexProperties(properties);
        Objects.requireNonNull(excludedColumns, "excludedColumns");
        List<DataColumn<?>> schema = schema();
        Object[] updated = values.clone();
        List<DataTableEvent.ColumnChange> changes = new ArrayList<>();
        for (int index = 0; index < schema.size(); index++) {
            DataColumn<?> col = schema.get(index);
            String name = col.name();
            if (namedValues.containsKey(name) && excludedColumns.stream().noneMatch(name::equalsIgnoreCase)) {
                requireWritable(col);
                updated[index] = col.validateValue(namedValues.get(name));
                if (!Objects.equals(values[index], updated[index])) {
                    changes.add(new DataTableEvent.ColumnChange(col, values[index], updated[index]));
                }
            }
        }
        applyEdit(updated, changes, false);
    }
    /** Copies values from columns with matching names. */
    public void copyFromRow(DataRow row) {
        copyFromRow(row, Set.of());
    }
    /** Copies matching columns by name, except for the named exclusions. */
    public void copyFromRow(DataRow row, Set<String> excludedColumns) {
        fromObject(row.toObject(), excludedColumns);
    }

    //  ● Schema updates
    /** Prepares both versions for a schema change without marking the row as edited. */
    Runnable stageSchemaUpdate(int insertion, Consumer<Object[]> calculate) {
        Object[] current = insertion < 0 ? values.clone() : insertValue(values, insertion);
        calculate.accept(current);
        Object[] baseline = originalValues == null ? null
                : insertion < 0 ? originalValues.clone() : insertValue(originalValues, insertion);
        if (baseline != null) {
            calculate.accept(baseline);
        }
        return () -> {
            values = current;
            originalValues = baseline;
        };
    }
    /** Initializes the new column in both versions without marking the row modified. */
    void insertColumn(int index, Object initial) {
        values = insertValue(values, index);
        values[index] = initial;
        if (originalValues != null) {
            originalValues = insertValue(originalValues, index);
            originalValues[index] = initial;
        }
    }
    /** Removes the column position from both versions. */
    void removeColumn(int index) {
        values = removeValue(values, index);
        if (originalValues != null) {
            originalValues = removeValue(originalValues, index);
        }
    }

    //  ● Field values
    /** Returns the value at the specified column position. */
    public Object get(int index) {
        return values[index];
    }
    /** Returns the value of the named column. */
    public Object get(String columnName) {
        return get(columnIndex(columnName));
    }
    /** Returns the value of the column using its declared type. */
    public <T> T get(DataColumn<T> col) {
        return col.type().cast(get(columnIndex(col)));
    }
    /** Returns the fallback when the column value is null. */
    public <T> T get(DataColumn<T> col, T fallback) {
        T value = get(col);
        return value == null ? fallback : value;
    }
    /** Returns the baseline value. Added and detached rows have no baseline. */
    public <T> T getOriginal(DataColumn<T> col) {
        if (originalValues == null) {
            throw new IllegalStateException("Row has no original values");
        }
        return col.type().cast(originalValues[tbl.columnIndex(col)]);
    }
    /** Sets a typed column value. */
    public <T> void set(DataColumn<T> col, T value) {
        set(columnIndex(col), value);
    }
    /** Sets a column value by name. */
    public void set(String columnName, Object value) {
        set(columnIndex(columnName), value);
    }
    /** Sets a column value by position and checks its declared type. */
    public void set(int index, Object value) {
        requireEditable();
        DataColumn<?> col = detachedColumns == null ? tbl.columnAt(index) : detachedColumns.get(index);
        requireWritable(col);
        Object checkedValue = col.validateValue(value);
        Object previous = values[index];
        if (!Objects.equals(previous, checkedValue)) {
            if (state != DataRowState.Detached && tbl.hasExpressions()) {
                Object[] updated = values.clone();
                updated[index] = checkedValue;
                var changes = new ArrayList<DataTableEvent.ColumnChange>();
                changes.add(new DataTableEvent.ColumnChange(col, previous, checkedValue));
                applyEdit(updated, changes, true);
                return;
            }
            if (state != DataRowState.Detached) {
                tbl.validateRowValue(this, index, checkedValue);
            }
            valuesChanging(col, previous, checkedValue);
            requireEditable();
            requireWritable(col);
            if ((state != DataRowState.Detached && tbl.hasExpressions())
                    || columnIndex(col) != index || !Objects.equals(previous, values[index])) {
                throw new ConcurrentModificationException("Cell or schema changed during ColumnChanging");
            }
            if (state != DataRowState.Detached) {
                tbl.validateRowValue(this, index, checkedValue);
            }
            values[index] = checkedValue;
            valuesChanged(col, previous, checkedValue);
        }
    }
    /** Reports whether the named column has a null value. */
    public boolean isNull(String columnName) {
        return isNull(columnIndex(columnName));
    }
    /** Reports whether the given column has a null value. */
    public boolean isNull(DataColumn<?> col) {
        return isNull(columnIndex(col));
    }
    /** Reports whether the column at the given position has a null value. */
    public boolean isNull(int index) {
        return get(index) == null;
    }
    /** Reports whether the named column has a null or blank string value. */
    public boolean isNullOrEmpty(String columnName) {
        return isNullOrEmpty(columnIndex(columnName));
    }
    /** Reports whether the given column has a null or blank string value. */
    public boolean isNullOrEmpty(DataColumn<?> col) {
        return isNullOrEmpty(columnIndex(col));
    }
    /** Reports whether the column at the given position has a null or blank string value. */
    public boolean isNullOrEmpty(int index) {
        Object value = get(index);
        return value == null || value instanceof String text && text.isBlank();
    }

    //  ● Column lookup
    /** Returns the position of the named column ignoring case, or -1. */
    public int indexOfColumn(String name) {
        if (detachedColumns == null) {
            return tbl.indexOfColumn(name);
        }
        for (int index = 0; index < detachedColumns.size(); index++) {
            if (detachedColumns.get(index).name().equalsIgnoreCase(name)) {
                return index;
            }
        }
        return -1;
    }
    /** Returns the column position if valid for this row, or -1. */
    public int indexOfColumn(int index) {
        return index >= 0 && index < values.length ? index : -1;
    }
    /** Returns the position of this exact column instance, or -1. */
    public int indexOfColumn(DataColumn<?> col) {
        int index = col == null ? -1 : indexOfColumn(col.name());
        return index >= 0 && findColumn(index) == col ? index : -1;
    }
    /** Reports whether the named column exists in this row's schema. */
    public boolean containsColumn(String name) {
        return indexOfColumn(name) >= 0;
    }
    /** Reports whether a column exists at the given position. */
    public boolean containsColumn(int index) {
        return indexOfColumn(index) >= 0;
    }
    /** Reports whether this exact column instance belongs to the row's schema. */
    public boolean containsColumn(DataColumn<?> col) {
        return indexOfColumn(col) >= 0;
    }
    /** Returns the named column, or null if absent. */
    public DataColumn<?> findColumn(String name) {
        return findColumn(indexOfColumn(name));
    }
    /** Returns the column at the given position, or null if absent. */
    public DataColumn<?> findColumn(int index) {
        if (!containsColumn(index)) {
            return null;
        }
        return detachedColumns == null ? tbl.columnAt(index) : detachedColumns.get(index);
    }
    /** Returns the supplied column if it belongs to the row's schema, or null. */
    public DataColumn<?> findColumn(DataColumn<?> col) {
        return containsColumn(col) ? col : null;
    }

}
