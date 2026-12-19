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
public final class DataView implements AutoCloseable {
    /** Captures the old and new selections in the visible view. */
    public record PositionChangedArgs(DataRow previousRow, int previousPosition, DataRow row, int position) {
    }

    private final DataTable tbl;
    private final Runnable tableListener = this::refresh;
    private final Consumer<DataTableEvent> tableEventListener = this::forwardTableEvent;
    private final List<Runnable> listeners = new ArrayList<>();
    private final List<Predicate<Comparator<DataRow>>> sortChangingListeners = new ArrayList<>();
    private final List<Runnable> sortListeners = new ArrayList<>();
    private final List<Runnable> filterListeners = new ArrayList<>();
    private final List<Consumer<DataTableEvent>> dataListeners = new ArrayList<>();
    private final List<Consumer<PositionChangedArgs>> positionListeners = new ArrayList<>();
    private final List<DataView> detailViews = new ArrayList<>();
    private final Runnable masterListener = this::refresh;
    private List<DataRow> rows = List.of();
    private DataRow current;
    private boolean closed;
    private boolean preparingViewChange;
    private boolean refreshPending;
    private final List<Predicate<PositionChangedArgs>> positionChangingListeners = new ArrayList<>();
    private Comparator<DataRow> sortOrder;
    private Predicate<DataRow> rowFilter;
    private DataView masterSource;
    private List<DataColumn<?>> masterKeys = List.of();
    private List<DataColumn<?>> detailKeys = List.of();

    //  ● Private methods
    /** Rejects operations on a view that has been closed. */
    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("DataView is closed");
        }
    }
    /** Removes the subscription to the previous master without refreshing. */
    private void detachMaster() {
        if (masterSource != null) {
            masterSource.removeChangeListener(masterListener);
            masterSource.detailViews.remove(this);
            masterSource = null;
            masterKeys = List.of();
            detailKeys = List.of();
        }
    }
    /** Refreshes an open detail when its master closes. */
    private void masterClosed(DataView master) {
        if (masterSource == master && !closed && !tbl.isClosed()) {
            refresh();
        }
    }
    /** Removes rows outside the current master relationship. */
    private void applyMasterFilter(List<DataRow> ordered) {
        List<Object> key = currentMasterKey();
        if (key.isEmpty()) {
            ordered.clear();
            return;
        }
        ordered.removeIf(row -> !key.equals(rowKey(row, detailKeys)));
    }
    /** Reads the key fields in the declared order. */
    private static List<Object> rowKey(DataRow row, List<DataColumn<?>> columns) {
        return columns.stream().map(col -> (Object) row.get(col)).toList();
    }
    /** Returns the current master key when all key fields are usable. */
    private List<Object> currentMasterKey() {
        DataRow masterRow = masterSource.closed ? null : masterSource.current();
        if (masterRow == null || !masterKeys.stream().allMatch(masterRow::containsColumn)
                || !detailKeys.stream().allMatch(tbl::containsColumn)) {
            return List.of();
        }
        List<Object> key = rowKey(masterRow, masterKeys);
        return key.contains(null) ? List.of() : key;
    }
    /** Filters and sorts the view, preserving the current row while it is visible. */
    private void refresh() {
        if (closed) {
            return;
        }
        if (preparingViewChange) {
            refreshPending = true;
            return;
        }
        publishRows(visibleRows(rowFilter));
    }
    /** Builds rows for a proposed filter without changing the current view. */
    private List<DataRow> visibleRows(Predicate<DataRow> predicate) {
        List<DataRow> ordered = new ArrayList<>(tbl.rows());
        if (masterSource != null) {
            applyMasterFilter(ordered);
        }
        if (predicate != null) {
            ordered.removeIf(predicate.negate());
        }
        if (sortOrder != null) {
            ordered.sort(sortOrder);
        }
        return List.copyOf(ordered);
    }
    /** Installs the rebuilt rows and updates the current position. */
    private void publishRows(List<DataRow> visible) {
        DataRow previousRow = current;
        int previousPosition = position();
        rows = visible;
        refreshPending = false;
        if (current == null || !rows.contains(current)) {
            current = rows.isEmpty() ? null : rows.getFirst();
        }
        notifyViewChanged(previousRow, previousPosition);
    }
    /** Lets bindings validate and post edits while the former row is still current. */
    private boolean allowPositionChange(DataRow row, int index) {
        if (current == null || current == row) {
            return true;
        }
        preparingViewChange = true;
        try {
            var args = new PositionChangedArgs(current, position(), row, index);
            for (var listener : List.copyOf(positionChangingListeners)) {
                if (!listener.test(args)) {
                    return false;
                }
            }
            return true;
        } finally {
            preparingViewChange = false;
        }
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
    /** Forwards a table lifecycle event with its original event details. */
    private void forwardTableEvent(DataTableEvent event) {
        List.copyOf(dataListeners).forEach(listener -> listener.accept(event));
    }

    //  ● Construction
    /** Builds the initial view and subscribes to table changes. */
    DataView(DataTable tbl) {
        this.tbl = Objects.requireNonNull(tbl, "table");
        refresh();
        tbl.addChangeListener(tableListener);
        tbl.addTableListener(tableEventListener);
    }

    //  ● Rows and selection
    /** Returns the table behind this view. */
    public DataTable table() {
        requireOpen();
        return tbl;
    }
    /** Returns the rows in their current display order. */
    public List<DataRow> rows() {
        requireOpen();
        return rows;
    }
    /** Returns the current row, or null when no row is selected. */
    public DataRow current() {
        requireOpen();
        return current;
    }
    /** Changes the current row and notifies listeners when the selection changes. */
    public void select(DataRow row) {
        requireOpen();
        if (row != null && !rows.contains(row)) {
            throw new IllegalArgumentException("Row does not belong to this view");
        }
        if (!preparingViewChange && current != row) {
            if (!allowPositionChange(row, row == null ? -1 : rows.indexOf(row))) {
                if (refreshPending) {
                    refresh();
                }
                return;
            }
            DataRow previousRow = current;
            int previousPosition = position();
            if (refreshPending) {
                rows = visibleRows(rowFilter);
                refreshPending = false;
            }
            current = row == null || rows.contains(row) ? row : rows.contains(previousRow)
                    ? previousRow : rows.isEmpty() ? null : rows.getFirst();
            notifyViewChanged(previousRow, previousPosition);
        }
    }

    //  ● Navigation
    /** Returns the zero-based position of the current row, or -1 without a selection. */
    public int position() {
        requireOpen();
        return current == null ? -1 : rows.indexOf(current);
    }
    /** Returns the number of visible rows. */
    public int count() {
        requireOpen();
        return rows.size();
    }
    /** Returns whether the zero-based position identifies a visible row. */
    public boolean canMoveTo(int index) {
        requireOpen();
        return index >= 0 && index < rows.size();
    }
    /** Selects the visible row at the given position if it exists. */
    public void moveTo(int index) {
        if (canMoveTo(index)) {
            select(rows.get(index));
        }
    }
    /** Returns whether moving to the first visible row would change the selection. */
    public boolean canFirst() {
        return canMoveTo(0) && position() != 0;
    }
    /** Returns whether there is a visible row before the current selection. */
    public boolean canPrevious() {
        return canMoveTo(position() - 1);
    }
    /** Returns whether there is a next visible row or an unselected first row. */
    public boolean canNext() {
        return canMoveTo(position() + 1);
    }
    /** Returns whether moving to the last visible row would change the selection. */
    public boolean canLast() {
        int last = count() - 1;
        return canMoveTo(last) && position() != last;
    }
    /** Selects the first visible row if one exists. */
    public void first() {
        moveTo(0);
    }
    /** Moves back one visible row if there is a previous row. */
    public void previous() {
        moveTo(position() - 1);
    }
    /** Moves forward one visible row, starting at the first row without a selection. */
    public void next() {
        moveTo(position() + 1);
    }
    /** Selects the last visible row if one exists. */
    public void last() {
        moveTo(count() - 1);
    }

    //  ● Sorting
    /** Applies or clears the ordering unless a listener vetoes the request. */
    public boolean sort(Comparator<DataRow> order) {
        requireOpen();
        if (preparingViewChange) {
            return false;
        }
        boolean allowed;
        preparingViewChange = true;
        try {
            allowed = List.copyOf(sortChangingListeners).stream().allMatch(listener -> listener.test(order));
        } finally {
            preparingViewChange = false;
        }
        if (!allowed) {
            if (refreshPending) {
                refresh();
            }
            return false;
        }
        sortOrder = order;
        refresh();
        List.copyOf(sortListeners).forEach(Runnable::run);
        return true;
    }

    //  ● Filtering
    /** Keeps rows that match the predicate. A null predicate clears the filter. */
    public void filter(Predicate<DataRow> predicate) {
        requireOpen();
        if (preparingViewChange) {
            return;
        }
        var visible = visibleRows(predicate);
        if (current != null && !visible.contains(current)
                && !allowPositionChange(visible.isEmpty() ? null : visible.getFirst(), visible.isEmpty() ? -1 : 0)) {
            if (refreshPending) {
                refresh();
            }
            return;
        }
        rowFilter = predicate;
        publishRows(refreshPending ? visibleRows(predicate) : visible);
        List.copyOf(filterListeners).forEach(Runnable::run);
    }

    //  ● Master-detail view
    /** Limits this view to rows that match the current master key. */
    public void setMasterSource(DataView master, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        setMasterSource(master, List.of(colMaster), List.of(colDetail));
    }
    /** Limits this view to rows that match every field of the current master key. */
    public void setMasterSource(DataView master, List<DataColumn<?>> masterColumns,
                                List<DataColumn<?>> detailColumns) {
        setMasterSource(master, masterColumns, detailColumns, null);
    }
    /** Updates the table relation after validating it and before refreshing the view. */
    void setMasterSource(DataView master, List<DataColumn<?>> masterColumns,
                         List<DataColumn<?>> detailColumns, Runnable beforeConnect) {
        requireOpen();
        Objects.requireNonNull(master, "master").requireOpen();
        var parentKeys = List.copyOf(masterColumns);
        var childKeys = List.copyOf(detailColumns);
        if (parentKeys.isEmpty() || parentKeys.size() != childKeys.size()
                || Set.copyOf(parentKeys).size() != parentKeys.size()
                || Set.copyOf(childKeys).size() != childKeys.size()) {
            throw new IllegalArgumentException("Expected matching, nonempty master and detail key columns");
        }
        for (int i = 0; i < parentKeys.size(); i++) {
            var parent = parentKeys.get(i);
            var child = childKeys.get(i);
            if (!master.tbl.containsColumn(parent) || !tbl.containsColumn(child) || parent.type() != child.type()) {
                throw new IllegalArgumentException("Expected master and detail columns with the same type");
            }
        }
        for (DataView ancestor = master; ancestor != null; ancestor = ancestor.masterSource) {
            if (ancestor == this) {
                throw new IllegalArgumentException("Master-detail sources cannot form a cycle");
            }
        }
        if (beforeConnect != null) {
            beforeConnect.run();
        }
        detachMaster();
        masterSource = master;
        masterKeys = parentKeys;
        detailKeys = childKeys;
        master.addChangeListener(masterListener);
        master.detailViews.add(this);
        refresh();
    }
    /** Removes the master filter and keeps the view's own filter and sort order. */
    public void clearMasterSource() {
        requireOpen();
        if (masterSource != null) {
            detachMaster();
            refresh();
        }
    }

    //  ● Row creation
    /** Adds a row with the supplied values and the current master key, if linked. */
    public DataRow addRow(Map<String, ?> properties) {
        requireOpen();
        if (masterSource == null) {
            return tbl.addRow(tbl.newInitializedRow(row -> row.fromObject(properties)));
        }
        List<Object> key = currentMasterKey();
        if (key.isEmpty()) {
            throw new IllegalStateException("Select a master row with a key before adding a detail row");
        }
        var excluded = Set.copyOf(detailKeys.stream().map(DataColumn::name).toList());
        DataRow row = tbl.newInitializedRow(created -> {
            created.fromObject(properties, excluded);
            for (int i = 0; i < detailKeys.size(); i++) {
                created.set(detailKeys.get(i).name(), key.get(i));
            }
        });
        return tbl.addRow(row);
    }

    //  ● Subscriptions
    /** Registers a listener that receives the requested comparator and can veto sorting. */
    public void addSortChangingListener(Predicate<Comparator<DataRow>> listener) {
        requireOpen();
        sortChangingListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for sort requests. */
    public void removeSortChangingListener(Predicate<Comparator<DataRow>> listener) {
        sortChangingListeners.remove(listener);
    }
    /** Registers a listener called after sort applies or clears the ordering. */
    public void addSortListener(Runnable listener) {
        requireOpen();
        sortListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a sort listener. */
    public void removeSortListener(Runnable listener) {
        sortListeners.remove(listener);
    }
    /** Registers a listener called after filter applies or clears the predicate. */
    public void addFilterListener(Runnable listener) {
        requireOpen();
        filterListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a filter listener. */
    public void removeFilterListener(Runnable listener) {
        filterListeners.remove(listener);
    }
    /** Registers a listener for changes to the view or selection. */
    public void addChangeListener(Runnable listener) {
        requireOpen();
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for changes to the view or selection. */
    public void removeChangeListener(Runnable listener) {
        listeners.remove(listener);
    }
    /** Registers a listener for detailed operations on the source table. */
    public void addDataListener(Consumer<DataTableEvent> listener) {
        requireOpen();
        dataListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a detailed data listener. */
    public void removeDataListener(Consumer<DataTableEvent> listener) {
        dataListeners.remove(listener);
    }
    /** Registers a listener that returns false to cancel a requested current-row change. */
    public void addPositionChangingListener(Predicate<PositionChangedArgs> listener) {
        requireOpen();
        positionChangingListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a listener for requested current-row changes. */
    public void removePositionChangingListener(Predicate<PositionChangedArgs> listener) {
        positionChangingListeners.remove(listener);
    }
    /** Registers a listener for changes to the current row or its visible position. */
    public void addPositionListener(Consumer<PositionChangedArgs> listener) {
        requireOpen();
        positionListeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes a position listener. */
    public void removePositionListener(Consumer<PositionChangedArgs> listener) {
        positionListeners.remove(listener);
    }
    /** Unsubscribes from the table and removes the registered listeners. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        detachMaster();
        tbl.releaseView(this);
        rows = List.of();
        current = null;
        tbl.removeChangeListener(tableListener);
        tbl.removeTableListener(tableEventListener);
        listeners.clear();
        sortListeners.clear();
        sortChangingListeners.clear();
        filterListeners.clear();
        dataListeners.clear();
        positionListeners.clear();
        positionChangingListeners.clear();
        List<DataView> details = List.copyOf(detailViews);
        detailViews.clear();
        RuntimeException failure = null;
        for (DataView detail : details) {
            try {
                detail.masterClosed(this);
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

}
