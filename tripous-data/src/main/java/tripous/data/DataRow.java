/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Arrays;
import java.util.Objects;

/** A row whose values follow the column order of its table. */
public final class DataRow {
    private final DataTable tbl;
    private Object[] values;
    private DataRowState state;

    //  ● Construction
    /** Creates a row with a copy of the supplied values. */
    DataRow(DataTable tbl, Object[] values, DataRowState state) {
        this.tbl = tbl;
        this.values = values.clone();
        this.state = state;
    }

    //  ● Row state
    /** Returns the current change state of the row. */
    public DataRowState state() {
        return state;
    }

    //  ● Schema updates
    /** Appends a null value for a newly added column. */
    void appendColumn() {
        values = Arrays.copyOf(values, values.length + 1);
    }

    //  ● Field values
    /** Returns the value of the named column. */
    public Object get(String columnName) {
        return values[tbl.columnIndex(columnName)];
    }
    /** Returns the value of the column using its declared type. */
    public <T> T get(DataColumn<T> col) {
        return col.type().cast(values[tbl.columnIndex(col)]);
    }
    /** Sets a field value and notifies the table when the value changes. */
    public <T> void set(DataColumn<T> col, T value) {
        int index = tbl.columnIndex(col);
        T checkedValue = col.type().cast(value);
        if (!Objects.equals(values[index], checkedValue)) {
            values[index] = checkedValue;
            if (state == DataRowState.Unchanged) {
                state = DataRowState.Modified;
            }
            tbl.changed();
        }
    }
}
