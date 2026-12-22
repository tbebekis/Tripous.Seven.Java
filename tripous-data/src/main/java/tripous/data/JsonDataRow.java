/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Carries positional values in column order and the numeric row state. */
public class JsonDataRow {
    private int state;
    private Object[] data = new Object[0];

    //  ● Construction
    /** Creates an empty packet for JSON input. */
    public JsonDataRow() {
    }
    /** Reads original values only for a deleted row. */
    public JsonDataRow(DataRow row) {
        state = row.state().value();
        data = new Object[row.table().columnCount()];
        for (int i = 0; i < data.length; i++) {
            data[i] = row.state() == DataRowState.Deleted ? row.getOriginal(row.findColumn(i)) : row.get(i);
        }
    }

    //  ● Properties
    /** Returns the numeric row state. */
    public int state() {
        return state;
    }
    /** Sets the numeric row state. */
    public void setState(int value) {
        state = value;
    }
    /** Returns the values in packet column order. */
    public Object[] data() {
        return data;
    }
    /** Sets the values in packet column order. */
    public void setData(Object[] value) {
        data = value;
    }
}
