/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Scaling modes for desktop form images. */
public enum ImageStretch {
    None(0),
    Fill(1),
    Uniform(2),
    UniformToFill(3);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ImageStretch(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static ImageStretch fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ImageStretch value: " + value);
    }
}
