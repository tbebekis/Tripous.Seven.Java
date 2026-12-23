/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.data.internal.expressions.RowFilterExpression;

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
    private final Runnable masterListener = this::refreshFromMaster;
    private List<DataRow> rows = List.of();
    private DataRow current;
    private final List<DataRow> newRowsToSelect = new ArrayList<>();
    private boolean closed;
    private boolean deferNotificationsInBatch;
    private PositionChangedArgs pendingViewChange;
    private boolean sortNotificationPending;
    private boolean filterNotificationPending;
    private boolean preparingViewChange;
    private boolean refreshPending;
    private final List<Predicate<PositionChangedArgs>> positionChangingListeners = new ArrayList<>();
    private Comparator<DataRow> sortOrder;
    private String rowFilterText = "";
    private RowFilterExpression rowFilter;
    private DataView masterSource;
    private MemTable relationOwner;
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
            relationOwner = null;
            masterKeys = List.of();
            detailKeys = List.of();
        }
    }
    /** A MemTable builds its own expression. Independent views compare paired keys directly. */
    private void refreshFromMaster() {
        if (relationOwner != null) {
            relationOwner.updateFromMaster(true);
        } else {
            refresh();
        }
    }
    /** Refreshes an open detail when its master closes. */
    private void masterClosed(DataView master) {
        if (masterSource == master && !closed && !tbl.isClosed()) {
            if (relationOwner != null) {
                relationOwner.applyMasterFilter("1 = 0");
            } else {
                refresh();
            }
        }
    }
    /** Removes rows outside the current master relationship. */
    private void applyMasterFilter(List<DataRow> ordered) {
        List<Object> key = currentMasterKey();
        if (key.isEmpty()) {
            ordered.clear();
            return;
        }
        ordered.removeIf(row -> {
            for (int i = 0; i < detailKeys.size(); i++) {
                if (!tbl.valuesEqual(row.get(detailKeys.get(i)), key.get(i))) {
                    return true;
                }
            }
            return false;
        });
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
    void refresh() {
        if (closed) {
            return;
        }
        if (preparingViewChange) {
            refreshPending = true;
            return;
        }
        var visible = visibleRows(rowFilter);
        var added = lastVisibleNewRow(visible);
        // A final batch refresh must not undo an empty selection established by a hidden addition.
        boolean keepEmptySelection = current == null && (!newRowsToSelect.isEmpty()
                || pendingViewChange != null && rows.equals(visible));
        newRowsToSelect.clear();
        if (added != null) {
            boolean allowed = allowPositionChange(added, visible.indexOf(added));
            if (refreshPending) {
                visible = visibleRows(rowFilter);
            }
            publishRows(visible, allowed ? added : null, false);
        } else {
            publishRows(visible, null, keepEmptySelection);
        }
    }
    /** Returns the most recently added row still visible at refresh time. */
    private DataRow lastVisibleNewRow(List<DataRow> visible) {
        for (DataRow added : newRowsToSelect.reversed()) {
            if (visible.contains(added)) {
                return added;
            }
        }
        return null;
    }
    /** Builds rows for a proposed filter without changing the current view. */
    private List<DataRow> visibleRows(RowFilterExpression filter) {
        List<DataRow> ordered = new ArrayList<>(tbl.rows());
        if (masterSource != null && relationOwner == null) {
            applyMasterFilter(ordered);
        }
        if (filter != null) {
            ordered.removeIf(row -> !tbl.matchesFilter(row, filter));
        }
        if (sortOrder != null) {
            ordered.sort(sortOrder);
        }
        return List.copyOf(ordered);
    }
    /** Installs the rebuilt rows and updates the current position. */
    private void publishRows(List<DataRow> visible) {
        publishRows(visible, null, false);
    }
    /** Installs visible rows, preferring the newly added row when it is still visible. */
    private void publishRows(List<DataRow> visible, DataRow preferred, boolean keepEmptySelection) {
        DataRow previousRow = current;
        int previousPosition = position();
        rows = visible;
        refreshPending = false;
        if (preferred != null && rows.contains(preferred)) {
            current = preferred;
        } else if (current == null ? !keepEmptySelection : !rows.contains(current)) {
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
    /** Checks whether a row can be selected in the currently published view. */
    private int selectableIndex(DataRow row) {
        if (row.table() != tbl || row.state() == DataRowState.Deleted || row.state() == DataRowState.Detached) {
            return -1;
        }
        return rows.indexOf(row);
    }
    /** Applies a selection after checking visibility and any pending editor changes. */
    private boolean selectRow(DataRow row, boolean forcePositionNotification, boolean strict) {
        requireOpen();
        int index = row == null ? -1 : selectableIndex(row);
        if (row != null && index < 0) {
            if (strict) {
                throw new IllegalArgumentException("Row does not belong to this view");
            }
            return false;
        }
        if (!forcePositionNotification && current == row) {
            return true;
        }
        if (preparingViewChange) {
            return false;
        }
        if (!allowPositionChange(row, index)) {
            if (refreshPending) {
                refresh();
            }
            return false;
        }
        DataRow previousRow = current;
        int previousPosition = position();
        if (refreshPending) {
            rows = visibleRows(rowFilter);
            refreshPending = false;
        }
        current = row == null || rows.contains(row) ? row : rows.contains(previousRow)
                ? previousRow : rows.isEmpty() ? null : rows.getFirst();
        boolean selected = current == row;
        notifyViewChanged(previousRow, previousPosition, forcePositionNotification);
        return selected;
    }
    /** Notifies general listeners and reports an actual position or selection change. */
    private void notifyViewChanged(DataRow previousRow, int previousPosition) {
        notifyViewChanged(previousRow, previousPosition, false);
    }
    /** Publishes a position notification even for an unchanged selection when requested. */
    private void notifyViewChanged(DataRow previousRow, int previousPosition, boolean forcePositionNotification) {
        int newPosition = position();
        PositionChangedArgs change = new PositionChangedArgs(previousRow, previousPosition, current, newPosition);
        if (notificationsDeferred()) {
            if (pendingViewChange == null) {
                pendingViewChange = change;
            }
            // Independent views receive the final master change through their normal subscription.
            for (var detail : List.copyOf(detailViews)) {
                if (detail.notificationsDeferred()) {
                    detail.refreshFromMaster();
                }
            }
            return;
        }
        publishViewChange(change, forcePositionNotification);
    }
    /** Publishes the final selection against the position before the first deferred change. */
    private void publishViewChange(PositionChangedArgs change, boolean forcePositionNotification) {
        if (pendingViewChange != null) {
            change = new PositionChangedArgs(pendingViewChange.previousRow(),
                    pendingViewChange.previousPosition(), current, position());
            pendingViewChange = null;
        }
        List.copyOf(listeners).forEach(Runnable::run);
        if (forcePositionNotification || change.previousRow() != change.row()
                || change.previousPosition() != change.position()) {
            for (var listener : List.copyOf(positionListeners)) {
                listener.accept(change);
            }
        }
    }
    /** Reports whether this work view is currently batching public notifications. */
    private boolean notificationsDeferred() {
        return deferNotificationsInBatch && tbl.isBatch();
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

    //  ● Batch notifications
    /** Makes this work view defer public change notifications during table batches. */
    void deferNotificationsInBatch() {
        deferNotificationsInBatch = true;
    }
    /** Releases queued work-view notifications after the outer batch ends. */
    void flushBatchNotifications() {
        if (closed || notificationsDeferred()) {
            return;
        }
        if (pendingViewChange != null) {
            publishViewChange(pendingViewChange, false);
        }
        if (sortNotificationPending) {
            sortNotificationPending = false;
            List.copyOf(sortListeners).forEach(Runnable::run);
        }
        if (filterNotificationPending) {
            filterNotificationPending = false;
            List.copyOf(filterListeners).forEach(Runnable::run);
        }
    }

    //  ● Rows and selection
    /** Requests selection of a just-added row on the next table refresh. */
    void selectNewRowOnRefresh(DataRow row) {
        requireOpen();
        newRowsToSelect.add(row);
    }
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
    /** Returns an unmodifiable snapshot of matching visible row references in display order. */
    public List<DataRow> selectRows(Predicate<DataRow> predicate) {
        requireOpen();
        Objects.requireNonNull(predicate, "predicate");
        return rows.stream().filter(predicate).toList();
    }
    /** Selects visible rows in display order. Null or blank text selects all visible rows. */
    public List<DataRow> selectRows(String expression) {
        return tbl.selectMatchingRows(rows(), expression);
    }
    /** Returns the current row, or null when no row is selected. */
    public DataRow current() {
        requireOpen();
        return current;
    }
    /** Changes the current row and notifies listeners when the selection changes. */
    public void select(DataRow row) {
        select(row, false);
    }
    /** Selects a row and optionally reports an unchanged selection. */
    void select(DataRow row, boolean forcePositionNotification) {
        selectRow(row, forcePositionNotification, true);
    }
    /** Attempts to select a visible row, retaining the current selection on rejection. */
    boolean trySelect(DataRow row) {
        return selectRow(row, false, false);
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

    /** Clears work-view criteria before the owning table replaces its schema and rows. */
    void resetForCopy() {
        requireOpen();
        resetRowFilter();
        sortOrder = null;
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
        if (notificationsDeferred()) {
            sortNotificationPending = true;
        } else {
            List.copyOf(sortListeners).forEach(Runnable::run);
        }
        return true;
    }

    //  ● Filtering
    /** Escapes literal text inside a single-quoted LIKE pattern, without adding quotes or wildcards. */
    public static String escapeLikeValue(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        var result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\'' -> result.append("''");
                case '%', '*', '[', ']' -> result.append('[').append(ch).append(']');
                default -> result.append(ch);
            }
        }
        return result.toString();
    }
    /** Releases schema references before a reset. The table publishes the final rows. */
    void resetRowFilter() {
        rowFilterText = "";
        rowFilter = null;
    }
    /** Reports whether the active expression requires this column. */
    boolean filterDependsOn(DataColumn<?> col) {
        return rowFilter != null && rowFilter.dependsOn(col);
    }
    /** Returns the assigned expression verbatim, or an empty string after clearing it. */
    public String rowFilter() {
        requireOpen();
        return rowFilterText;
    }
    /** Applies a bound expression to the view. Null or blank text removes the restriction. */
    public void setRowFilter(String value) {
        applyRowFilter(Objects.requireNonNullElse(value, ""), true, () -> {});
    }
    /** Commits the owning table's criteria after validation and before notifying observers. */
    void applyRowFilter(String text, boolean canVeto, Runnable onApplied) {
        requireOpen();
        if (preparingViewChange) {
            return;
        }
        if (rowFilterText.equals(text)) {
            onApplied.run();
            return;
        }
        var candidate = text.isBlank() ? null : new RowFilterExpression(tbl, text);
        var visible = visibleRows(candidate);
        if (canVeto && current != null && !visible.contains(current)
                && !allowPositionChange(visible.isEmpty() ? null : visible.getFirst(), visible.isEmpty() ? -1 : 0)) {
            if (refreshPending) {
                refresh();
            }
            return;
        }
        // A position listener can finish an edit while the old filter is still active.
        if (refreshPending) {
            try {
                visible = visibleRows(candidate);
            } catch (RuntimeException ex) {
                refresh();
                throw ex;
            }
        }
        rowFilterText = text;
        rowFilter = candidate;
        onApplied.run();
        publishRows(visible);
        if (notificationsDeferred()) {
            filterNotificationPending = true;
        } else {
            List.copyOf(filterListeners).forEach(Runnable::run);
        }
    }

    //  ● Master-detail view
    /** Limits this view to rows that match the current master key. */
    public void setMasterSource(DataView master, DataColumn<?> colMaster, DataColumn<?> colDetail) {
        setMasterSource(master, List.of(colMaster), List.of(colDetail));
    }
    /** Limits this view to rows that match every field of the current master key. */
    public void setMasterSource(DataView master, List<DataColumn<?>> masterColumns,
                                List<DataColumn<?>> detailColumns) {
        linkMaster(master, masterColumns, detailColumns, null);
    }
    /** Keeps navigation and key propagation while delegating the relation expression to the work table. */
    void linkMaster(DataView master, List<DataColumn<?>> masterColumns,
                    List<DataColumn<?>> detailColumns, MemTable owner) {
        checkMasterSource(master);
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
        detachMaster();
        masterSource = master;
        relationOwner = owner;
        masterKeys = parentKeys;
        detailKeys = childKeys;
        master.addChangeListener(masterListener);
        master.detailViews.add(this);
        refreshFromMaster();
    }
    /** Checks a proposed source without changing the existing view or its subscriptions. */
    void checkMasterSource(DataView master) {
        requireOpen();
        Objects.requireNonNull(master, "master").requireOpen();
        for (DataView ancestor = master; ancestor != null; ancestor = ancestor.masterSource) {
            if (ancestor == this) {
                throw new IllegalArgumentException("Master-detail sources cannot form a cycle");
            }
        }
    }
    /** Removes the master filter and keeps the view's own filter and sort order. */
    public void clearMasterSource() {
        requireOpen();
        if (masterSource != null) {
            var owner = relationOwner;
            detachMaster();
            if (owner != null) {
                owner.applyMasterFilter("");
            } else {
                refresh();
            }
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
    /** Registers a listener called after setRowFilter applies or clears an expression. */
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
        resetRowFilter();
        detachMaster();
        tbl.releaseView(this);
        rows = List.of();
        current = null;
        newRowsToSelect.clear();
        pendingViewChange = null;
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
