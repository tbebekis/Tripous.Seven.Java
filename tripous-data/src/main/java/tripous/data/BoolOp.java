/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Connects a filter condition to the preceding condition. */
public enum BoolOp {
    None(0),
    And(1),
    Or(2),
    AndNot(4),
    OrNot(8);

    private final int value;

    //  ● Construction
    /** Associates the operator with its C# code. */
    BoolOp(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable code independently of declaration order. */
    public int value() {
        return value;
    }
}
