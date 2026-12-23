/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

/** Specifies how a command opens its target form. */
public enum CommandDisplayMode {
    /** Open the form in a workspace tab. */
    TabPage(0),
    /** Open the form in a modal dialog. */
    Dialog(1);

    private final int value;

    //  ● Construction
    /** Associates the constant with its explicit C# value. */
    CommandDisplayMode(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
}
