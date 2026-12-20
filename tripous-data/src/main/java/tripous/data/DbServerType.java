/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Identifies the database server used by a Tripous connection. */
public enum DbServerType {
    Sqlite(0),
    MsSql(1),
    MySql(2),
    PostgreSql(3),
    Firebird(4),
    Oracle(5);

    private final int value;

    //  ● Construction
    /** Associates the server type with its C# numeric value. */
    DbServerType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable numeric value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
