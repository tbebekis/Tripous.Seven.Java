/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes how a configuration value is interpreted and edited. */
public enum ConfigValueKind {
    String(0),
    Integer(1),
    Boolean(2),
    Date(3),
    Time(4),
    Double(5),
    Decimal(6),
    Lookup(7),
    Enum(8),
    Memo(50),
    Object(100);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ConfigValueKind(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
