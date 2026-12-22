/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Specifies the aggregate operation requested for a data column. */
public enum AggregateType {
    None(0),
    Sum(1),
    Avg(2),
    Count(3),
    Min(4),
    Max(5);

    private final int value;

    //  ● Construction
    /** Associates an operation with its stable C# value. */
    AggregateType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the numeric identifier shared with C# Tripous. */
    public int value() {
        return value;
    }
    /** Resolves a numeric identifier and rejects unknown operations. */
    public static AggregateType fromValue(int value) {
        for (var operation : values()) {
            if (operation.value == value) {
                return operation;
            }
        }
        throw new IllegalArgumentException("Invalid aggregate type: " + value);
    }
}
