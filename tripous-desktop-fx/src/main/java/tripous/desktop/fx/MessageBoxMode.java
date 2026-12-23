/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Presentation of a message or confirmation question. */
public enum MessageBoxMode {
    Info(0),
    Error(1),
    Question(2);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    MessageBoxMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static MessageBoxMode fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid MessageBoxMode value: " + value);
    }
}
