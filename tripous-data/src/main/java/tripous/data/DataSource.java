/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Presents filtered and sorted rows and tracks the current row by identity. */
public final class DataSource implements AutoCloseable {
    /** Captures the old and new selections in the visible view. */
    public record PositionChangedArgs(DataRow previousRow, int previousPosition, DataRow row, int position) {
    }

    private final DataTable tbl;
    private final Runnable tableListener = this::refresh;
    private final Consumer<DataTableEvent> tableEventListener = this::forwardTableEvent;
    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Consumer<DataTableEvent>> dataListeners = new ArrayList<>();
    private final List<Consumer<PositionChangedArgs>> positionListeners = new ArrayList<>();
    private final Runnable masterListener = this::refresh;
    private List<DataRow> rows = List.of();
    private DataRow current;
    private Comparator<DataRow> sortOrder;
    private Predicate<DataRow> rowFilter;
    private DataSource masterSource;
    private DataColumn<?> colMasterKey;
    private DataColumn<?> colDetailKey;

    //  ● Private methods
    /** Selects a visible row at the given position if it exists. */
    private void selectAt(int index) {
        if (index >= 0 && index < count()) {
            select(rows.get(index));
        }
    }
    /** Removes the subscription to the previous master without refreshing. */
    private void detachMaster() {
        if (masterSource != null) {
            masterSource.removeChangeListener(masterListener);
            masterSource = null;
            colMasterKey = null;
            colDetailKey = null;
        }
    }
    /** Removes rows outside the current master relationship. */
    private void applyMasterFilter(List<DataRow> ordered) {
        Object key = currentMasterKey();
        if (key == null) {
            ordered.clear();
            return;
        }
        ordered.removeIf(row -> !key.equals(row.get(colDetailKey)));
    }
    /** Returns the current master key when the relationship is usable. */
    private Object currentMasterKey() {
        DataRow masterRow = masterSource.current();
        if (masterRow == null || !masterRow.containsColumn(colMasterKey) || !tbl.containsColumn(colDetailKey)) {
            return null;
        }
        return masterRow.get(colMasterKey);
    }
    /** Filters and sorts the view, preserving the current row while it is visible. */
    private void refresh() {
        DataRow previousRow = current;
        int previousPosition = position();
        List<DataRow> ordered = new ArrayList<>(tbl.rows());
        if (masterSource != null) {
            applyMasterFilter(ordered);
        }
        if (rowFilter != null) {
            ordered.removeIf(rowFilter.negate());
        }
        if (sortOrder != null) {
            ordered.sort(sortOrder);
        }
        rows = List.copyOf(ordered);
        if (current == null || !rows.contains(current)) {
            current = rows.isEmpty() ? null : rows.getFirst();
        }
        notifyViewChanged(previousRow, previousPosition);
    }
    /** Notifies general listeners and reports an actual position or selection change. */
    private void notifyViewChanged(DataRow previousRow, int previousPosition) {
        int newPosition = position();
        PositionChangedArgs change = new PositionChangedArgs(previousRow, previousPosition, current, newPosition);
        List.copyOf(listeners).forEach(Runnable::run);
        if (previousRow != change.row() || previousPosition != newPosition) {
            List.copyOf(positionListeners).forEach(listener -> listener.accept(change));
        }
    }
    /** Forwards a completed table operation with its original event details. */
    private void forwardTableEvent(DataTableEvent event) {
        List.copyOf(dataListeners).forEach(listener -> listener.accept(event));
    }

    //  ● Construction
    /** Builds the initial view and subscribes to table changes. */
    public DataSource(DataTable tbl) {
        this.tbl = Objects.requireNonNull(tbl, "table");
        refresh();
        tbl.addChangeListener(tableListener);
        tbl.addTableListener(tableEventListener);
    }

    //  ● Rows and selection
    /** Returns the table behind this view. */
    public DataTable table() {
        return tbl;
    }
    /** Returns the rows in their current display order. */
    public List<DataRow> rows() {
        return rows;
    }
    /** Returns the current row, or null when no row is selected. */
    public DataRow current() {
        return current;
    }
    /** Changes the current row and notifies listeners when the selection changes. */
    public void select(DataRow row) {
        if (row != null && !rows.contains(row)) {
            throw new IllegalArgumentException("Row does not belong to this view");
        }
        if (current != row) {
            DataRow previousRow = current;
            int previousPosition = position();
            current = row;
            notifyViewChanged(previousRow, previousPosition);
        }
    }

    //  ● Navigation
    /** Returns the zero-based position of the current row, or -1 without a selection. */
    public int position() {
        return current == null ? -1 : rows.indexOf(current);
    }
    /** Returns the number of visible rows. */
    public int count() {
        return rows.size();
    }
    /** Selects the first visible row if one exists. */
    public void first() {
        selectAt(0);
    }
    /** Moves back one visible row if there is a previous row. */
    public void previous() {
        selectAt(position() - 1);
    }
    /** Moves forward one visible row, starting at the first row without a selection. */
    public void next() {
        selectAt(position() + 1);
    }
    /** Selects the last visible row if one exists. */
    public void last() {
        selectAt(count() - 1);
    }

    //  ● Sorting
    /** Sets the sort order and rebuilds the view. A null order restores table order. */
    public void sort(Comparator<DataRow> order) {
        sortOrder = order;
        refresh();
    }

    //  ● Filtering
    /** Keeps rows that match the predicate. A null predicate clears the filter. */
    public void filter(Predicate<DataRow> predicate) {
        rowFilter = predicate;
        refresh();
    }

    //  ● Master-detail view
    /** Limits this view to rows that match the current master key. */
    public void setMasterSource(DataSource master, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        Objects.requireNonNull(master, "master");
        if (!master.tbl.containsColumn(colMaster) || !tbl.containsColumn(colDetail)
                || colMaster.type() != colDetail.type()) {
            throw new IllegalArgumentException("Expected master and detail columns with the same type");
        }
        for (DataSource ancestor = master; ancestor != null; ancestor = ancestor.masterSource) {
            if (ancestor == this) {
                throw new IllegalArgumentException("Master-detail sources cannot form a cycle");
            }
        }
        detachMaster();
        masterSource = master;
        colMasterKey = colMaster;
        colDetailKey = colDetail;
        master.addChangeListener(masterListener);
        refresh();
    }
    /** Removes the master filter and keeps the view's own filter and sort order. */
    public void clearMasterSource() {
        if (masterSource != null) {
            detachMaster();
            refresh();
        }
    }

    //  ● Row creation
    /** Adds a row with the supplied values and the current master key, if linked. */
    public DataRow addRow(Map<String, ?> properties) {
        if (masterSource == null) {
            DataRow row = tbl.newRow();
            row.fromObject(properties);
            return tbl.addRow(row);
        }
        Object key = currentMasterKey();
        if (key == null) {
            throw new IllegalStateException("Select a master row with a key before adding a detail row");
        }
        String detailKey = colDetailKey.name();
        DataRow row = tbl.newRow();
        row.fromObject(properties, Set.of(detailKey));
        row.set(detailKey, key);
        return tbl.addRow(row);
    }

    //  ● Subscriptions
    /** Registers a listener for changes to the view or selection. */
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for changes to the view or selection. */
    public void removeChangeListener(Runnable listener) {
        listeners.remove(listener);
    }
    /** Registers a listener for detailed operations on the source table. */
    public void addDataListener(Consumer<DataTableEvent> listener) {
        dataListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a detailed data listener. */
    public void removeDataListener(Consumer<DataTableEvent> listener) {
        dataListeners.remove(listener);
    }
    /** Registers a listener for changes to the current row or its visible position. */
    public void addPositionListener(Consumer<PositionChangedArgs> listener) {
        positionListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a position listener. */
    public void removePositionListener(Consumer<PositionChangedArgs> listener) {
        positionListeners.remove(listener);
    }
    /** Unsubscribes from the table and removes the registered listeners. */
    @Override
    public void close() {
        detachMaster();
        tbl.removeChangeListener(tableListener);
        tbl.removeTableListener(tableEventListener);
        listeners.clear();
        dataListeners.clear();
        positionListeners.clear();
    }

}
