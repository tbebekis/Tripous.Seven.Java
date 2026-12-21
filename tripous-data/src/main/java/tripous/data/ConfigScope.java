/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Identifies the owner of a stored configuration value. These IDs are not bit flags. */
public enum ConfigScope {
    System(0),
    Company(1),
    User(2);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ConfigScope(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
