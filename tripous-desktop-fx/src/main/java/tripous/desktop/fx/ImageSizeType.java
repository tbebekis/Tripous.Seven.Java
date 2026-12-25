/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Requested display sizes for desktop assets. */
public enum ImageSizeType {
    Undefined(0),
    Defined(1),
    Icon16(2),
    Icon32(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ImageSizeType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static ImageSizeType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ImageSizeType value: " + value);
    }
}
