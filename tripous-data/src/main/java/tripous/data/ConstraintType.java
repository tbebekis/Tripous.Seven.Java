/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Identifies the constraint codes returned by the Tripous metadata queries. */
public enum ConstraintType {
    Unknown(0),
    PrimaryKey(1),
    ForeignKey(2),
    Unique(3),
    Check(4),
    NotNull(5);

    private final int value;

    //  ● Construction
    /** Associates the constraint type with its C# and SQL resource value. */
    ConstraintType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable code independently of the declaration order. */
    public int value() {
        return value;
    }
}
