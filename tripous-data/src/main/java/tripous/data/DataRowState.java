/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonEnumAsNumber;

/** Row states with the numeric values of .NET System.Data.DataRowState. */
@JsonEnumAsNumber
public enum DataRowState {
    Detached(1),
    Unchanged(2),
    Added(4),
    Deleted(8),
    Modified(16);

    private final int value;

    //  ● Construction
    /** Associates the state with its .NET numeric value. */
    DataRowState(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable numeric value shared with .NET and TripousJS. */
    public int value() {
        return value;
    }
}
