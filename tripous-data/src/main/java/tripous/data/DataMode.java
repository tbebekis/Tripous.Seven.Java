/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes the current item editing session independently of individual row states. */
public enum DataMode {
    /** No item is active. */
    None(0),
    /** A new item is being prepared. */
    Insert(2),
    /** An existing item is being edited. */
    Edit(4);

    private final int value;

    //  ● Construction
    /** Associates the mode with its stable packet value. */
    DataMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the value shared with C# data modules. */
    public int value() {
        return value;
    }
    /** Resolves a single mode and rejects unknown or combined values. */
    public static DataMode fromValue(int value) {
        for (var mode : values()) {
            if (mode.value == value) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Invalid data mode: " + value);
    }
}
