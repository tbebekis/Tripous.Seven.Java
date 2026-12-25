/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

/** Syntax highlighting modes shared with the desktop reference implementation. */
public enum HighlightMode {
    None(0),
    CSharp(1),
    Javascript(2),
    HTML(3),
    Boo(4),
    Coco(5),
    CSS(6),
    Cpp(7),
    Java(8),
    PowerShell(9),
    PHP(10),
    Python(11),
    SQL(12),
    VB(13),
    XML(14),
    Markdown(15),
    JSON(16);

    private final int value;

    //  ● Construction
    /** Associates the constant with its C# numeric value. */
    HighlightMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
    /** Resolves a declared value and rejects unknown identifiers. */
    public static HighlightMode fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid HighlightMode value: " + value);
    }
}
