/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Transaction isolation requested by a connection or the application. */
public enum IsolationLevel {
    /** Use the application setting, or the driver default if both are unspecified. */
    Unspecified(-1),
    ReadUncommitted(256),
    ReadCommitted(4096),
    RepeatableRead(65536),
    Serializable(1048576);

    private final int value;

    //  ● Construction
    /** Associates the constant with its explicit C# value. */
    IsolationLevel(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C#. */
    public int value() {
        return value;
    }
}
