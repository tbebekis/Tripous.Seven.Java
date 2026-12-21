/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.EnumSet;

/** Direct table alterations. Standalone indexes are independent of these capabilities. */
public enum AlterTableType {
    ColumnAddOrDrop(1),
    ColumnRename(2),
    ColumnLength(4),
    ColumnSetOrDropNotNull(8),
    ColumnSetOrDropDefault(16),
    TableUniqueConstraint(32),
    TableForeignKeyConstraint(64);

    private final int value;

    //  ● Construction
    /** Associates the capability with the corresponding C# flag. */
    AlterTableType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable flag independently of the declaration order. */
    public int value() {
        return value;
    }

    //  ● Capability sets
    /** Returns a new empty set of alterations. */
    public static EnumSet<AlterTableType> none() {
        return EnumSet.noneOf(AlterTableType.class);
    }
    /** Returns a new set containing all declared alterations. */
    public static EnumSet<AlterTableType> all() {
        return EnumSet.allOf(AlterTableType.class);
    }
}
