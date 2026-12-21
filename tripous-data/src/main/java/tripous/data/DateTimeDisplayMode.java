/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Specifies how a date or date-time field is displayed and edited. */
public enum DateTimeDisplayMode {
    /** Uses the normal presentation for the field type. */
    Default(0),
    /** Displays and edits the date portion. */
    DateOnly(1),
    /** Displays and edits the time portion. */
    TimeOnly(2),
    /** Uses separate date and time controls bound to the same field. */
    SeparateDateAndTime(3);

    private final int value;

    //  ● Construction
    /** Associates the mode with its C# numeric value. */
    DateTimeDisplayMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value independently of declaration order. */
    public int value() {
        return value;
    }
}
