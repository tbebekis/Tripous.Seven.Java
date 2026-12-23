/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Direction of a desktop list sort. */
public enum ListSortDirection {
    Ascending(0),
    Descending(1);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ListSortDirection(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static ListSortDirection fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ListSortDirection value: " + value);
    }
}
