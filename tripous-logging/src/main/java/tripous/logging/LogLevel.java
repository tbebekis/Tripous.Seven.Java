/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

/** Severity levels in ascending order. None disables logging. */
public enum LogLevel {
    None(0),
    Trace(1),
    Debug(2),
    Info(4),
    Warning(8),
    Error(16),
    Fatal(32);

    private final int value;

    //  ● Construction
    /** Associates the level with its stable C# value. */
    LogLevel(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the numeric severity shared with C# Tripous. */
    public int value() {
        return value;
    }
}
