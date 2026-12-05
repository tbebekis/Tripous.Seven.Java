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
import java.util.Objects;
import java.util.function.Predicate;

/** Presents filtered and sorted rows and tracks the current row by identity. */
public final class DataSource implements AutoCloseable {
    private final DataTable tbl;
    private final Runnable tableListener = this::refresh;
    private final List<Runnable> listeners = new ArrayList<>();
    private List<DataRow> rows = List.of();
    private DataRow current;
    private Comparator<DataRow> sortOrder;
    private Predicate<DataRow> rowFilter;

    //  ● Construction
    /** Builds the initial view and subscribes to table changes. */
    public DataSource(DataTable tbl) {
        this.tbl = Objects.requireNonNull(tbl, "table");
        refresh();
        tbl.addChangeListener(tableListener);
    }

    //  ● Rows and selection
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
            current = row;
            notifyListeners();
        }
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

    //  ● Subscriptions
    /** Registers a listener for changes to the view or selection. */
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Unsubscribes from the table and removes the registered listeners. */
    @Override
    public void close() {
        tbl.removeChangeListener(tableListener);
        listeners.clear();
    }

    //  ● View updates
    /** Filters and sorts the view, preserving the current row while it is visible. */
    private void refresh() {
        List<DataRow> ordered = new ArrayList<>(tbl.rows());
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
        notifyListeners();
    }
    /** Notifies a snapshot of the registered listeners. */
    private void notifyListeners() {
        List.copyOf(listeners).forEach(Runnable::run);
    }
}
