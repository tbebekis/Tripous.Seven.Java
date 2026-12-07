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
    private final List<Runnable> sortListeners = new ArrayList<>();
    private final List<Runnable> filterListeners = new ArrayList<>();
    private final List<Consumer<DataTableEvent>> dataListeners = new ArrayList<>();
    private final List<Consumer<PositionChangedArgs>> positionListeners = new ArrayList<>();
    private final List<DataView> detailViews = new ArrayList<>();
    private final Runnable masterListener = this::refresh;
    private List<DataRow> rows = List.of();
    private DataRow current;
    private boolean closed;
    private Comparator<DataRow> sortOrder;
    private Predicate<DataRow> rowFilter;
    private DataView masterSource;
    private DataColumn<?> colMasterKey;
    private DataColumn<?> colDetailKey;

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
            colMasterKey = null;
            colDetailKey = null;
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
        Object key = currentMasterKey();
        if (key == null) {
            ordered.clear();
            return;
        }
        ordered.removeIf(row -> !key.equals(row.get(colDetailKey)));
    }
    /** Returns the current master key when the relationship is usable. */
    private Object currentMasterKey() {
        DataRow masterRow = masterSource.closed ? null : masterSource.current();
        if (masterRow == null || !masterRow.containsColumn(colMasterKey) || !tbl.containsColumn(colDetailKey)) {
            return null;
        }
        return masterRow.get(colMasterKey);
    }
    /** Filters and sorts the view, preserving the current row while it is visible. */
    private void refresh() {
        if (closed) {
            return;
        }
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
    /** Sets the sort order and rebuilds the view. A null order restores table order. */
    public void sort(Comparator<DataRow> order) {
        requireOpen();
        sortOrder = order;
        refresh();
        List.copyOf(sortListeners).forEach(Runnable::run);
    }

    //  ● Filtering
    /** Keeps rows that match the predicate. A null predicate clears the filter. */
    public void filter(Predicate<DataRow> predicate) {
        requireOpen();
        rowFilter = predicate;
        refresh();
        List.copyOf(filterListeners).forEach(Runnable::run);
    }

    //  ● Master-detail view
    /** Limits this view to rows that match the current master key. */
    public void setMasterSource(DataView master, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        requireOpen();
        Objects.requireNonNull(master, "master").requireOpen();
        if (!master.tbl.containsColumn(colMaster) || !tbl.containsColumn(colDetail)
                || colMaster.type() != colDetail.type()) {
            throw new IllegalArgumentException("Expected master and detail columns with the same type");
        }
        for (DataView ancestor = master; ancestor != null; ancestor = ancestor.masterSource) {
            if (ancestor == this) {
                throw new IllegalArgumentException("Master-detail sources cannot form a cycle");
            }
        }
        detachMaster();
        masterSource = master;
        colMasterKey = colMaster;
        colDetailKey = colDetail;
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
        Object key = currentMasterKey();
        if (key == null) {
            throw new IllegalStateException("Select a master row with a key before adding a detail row");
        }
        String detailKey = colDetailKey.name();
        DataRow row = tbl.newInitializedRow(created -> {
            created.fromObject(properties, Set.of(detailKey));
            created.set(detailKey, key);
        });
        return tbl.addRow(row);
    }

    //  ● Subscriptions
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
        filterListeners.clear();
        dataListeners.clear();
        positionListeners.clear();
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
