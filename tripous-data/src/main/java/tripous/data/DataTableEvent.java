/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;

/**
 * Describes a notification during a table operation. Row and column details are optional.
 * ColumnChanging and ColumnChanged report the same proposed and computed changes in columnChanges().
 * Direct edits precede recalculated values in dependency order. Bulk or multi-column events leave
 * column(), oldValue() and newValue() null.
 */
public record DataTableEvent(DataTable tbl, Kind kind, DataRow row, DataColumn<?> column,
                             Object oldValue, Object newValue, List<ColumnChange> columnChanges) {
    /** Captures the old and new values of one changed column. */
    public record ColumnChange(DataColumn<?> column, Object oldValue, Object newValue) {
    }

    //  ● Construction
    /** Makes an immutable snapshot of the changed columns. */
    public DataTableEvent {
        columnChanges = List.copyOf(columnChanges);
    }
    /** Creates an event with optional single-column edit details. */
    public DataTableEvent(DataTable tbl, Kind kind, DataRow row, DataColumn<?> column,
                          Object oldValue, Object newValue) {
        this(tbl, kind, row, column, oldValue, newValue,
                column != null && (kind == Kind.ColumnChanging || kind == Kind.ColumnChanged)
                        ? List.of(new ColumnChange(column, oldValue, newValue)) : List.of());
    }

    //  ● Event kinds
    /** Identifies the operation that produced the notification. */
    public enum Kind {
        TableChanged,
        NameChanging,
        NameChanged,
        ColumnAdded,
        ColumnRemoved,
        NewRowAdding,
        RowAdding,
        RowAdded,
        NewRowAdded,
        ColumnChanging,
        ColumnChanged,
        RowRemoving,
        RowRemoved,
        RowsClearing,
        RowsCleared,
        ChangesAccepting,
        ChangesAccepted,
        ChangesRejecting,
        ChangesRejected,
        BatchModified
    }
}
