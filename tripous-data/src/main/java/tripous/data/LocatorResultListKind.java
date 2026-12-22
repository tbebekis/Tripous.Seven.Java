/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Backing collection of a locator result. */
public enum LocatorResultListKind {
    None(0),
    MemTable(1),
    ObjectList(2);

    private final int value;

    //  ● Construction
    /** Associates a constant with its numeric value in C# Tripous. */
    LocatorResultListKind(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
