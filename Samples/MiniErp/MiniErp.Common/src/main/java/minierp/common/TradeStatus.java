/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the lifecycle status of a trade document. */
public enum TradeStatus {
    /** No document status is specified. */
    None(0),
    /** The document is editable and has not been posted. */
    Draft(1),
    /** The document is finalized, posted, and locked. */
    Posted(2),
    /** The document has been cancelled. */
    Cancelled(3),
    /** The document has been fully executed or fulfilled. */
    Completed(4);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TradeStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TradeStatus fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TradeStatus value " + value);
    }
}
