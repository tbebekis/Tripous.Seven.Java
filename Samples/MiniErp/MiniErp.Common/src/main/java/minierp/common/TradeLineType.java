/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the commercial nature of a document line. */
public enum TradeLineType {
    /** No line type is specified. */
    None(0),
    /** A tangible product or material. */
    Item(1),
    /** A service. */
    Service(2);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TradeLineType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TradeLineType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TradeLineType value " + value);
    }
}
