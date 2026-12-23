/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Horizontal placement of content within a desktop grid cell. */
public enum HorizontalAlignment {
    Stretch(0),
    Left(1),
    Center(2),
    Right(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    HorizontalAlignment(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static HorizontalAlignment fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid HorizontalAlignment value: " + value);
    }
}
