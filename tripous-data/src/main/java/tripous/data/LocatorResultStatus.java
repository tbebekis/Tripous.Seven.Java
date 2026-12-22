/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Outcome of a locator request. */
public enum LocatorResultStatus {
    None(0),
    InvalidRequest(1),
    InvalidContext(2),
    NoResult(3),
    SingleResult(4),
    MultipleResults(5),
    TooManyResults(6),
    Error(7);

    private final int value;

    //  ● Construction
    /** Associates a constant with its numeric value in C# Tripous. */
    LocatorResultStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable value shared with C# Tripous. */
    public int value() {
        return value;
    }
}
