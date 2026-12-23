/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Severity and presentation of a desktop notification. */
public enum DesktopNoteType {
    Information(0),
    Success(1),
    Warning(2),
    Error(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    DesktopNoteType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static DesktopNoteType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid DesktopNoteType value: " + value);
    }
}
