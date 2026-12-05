/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes a completed table operation. Row and column details are optional. */
public record DataTableEvent(DataTable tbl, Kind kind, DataRow row, DataColumn<?> column,
                             Object oldValue, Object newValue) {
    /** Identifies the operation that produced the notification. */
    public enum Kind {
        TableChanged,
        NameChanged,
        ColumnAdded,
        ColumnRemoved,
        RowCreated,
        RowAdded,
        RowModified,
        RowRemoved,
        BatchModified
    }
}
