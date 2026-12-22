/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Specifies the comparison performed by a filter. */
public enum ConditionOp {
    None(0),
    Equal(1),
    NotEqual(2),
    Greater(3),
    GreaterOrEqual(4),
    Less(5),
    LessOrEqual(6),
    Like(7),
    Contains(8),
    StartsWith(9),
    EndsWith(10),
    Between(11),
    In(12),
    Null(13);

    private final int value;

    //  ● Construction
    /** Associates the operator with its C# code. */
    ConditionOp(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable code independently of declaration order. */
    public int value() {
        return value;
    }
}
