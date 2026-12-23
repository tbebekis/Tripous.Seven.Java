/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Outcome of a modal form. */
public enum ModalResult {
    None(0),
    Ok(1),
    Cancel(2);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    ModalResult(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static ModalResult fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ModalResult value: " + value);
    }
}
