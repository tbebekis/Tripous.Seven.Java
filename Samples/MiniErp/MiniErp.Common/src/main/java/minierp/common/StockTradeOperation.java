/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the inventory operation performed by a stock transaction. */
public enum StockTradeOperation {
    /** No stock operation is specified. */
    None(0),
    /** Moves stock between two warehouses without changing its cost. */
    Transfer(1),
    /** Receives stock into a warehouse using the entered cost. */
    Receipt(2),
    /** Issues stock from a warehouse using the current moving-average cost. */
    Issue(3);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    StockTradeOperation(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static StockTradeOperation fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid StockTradeOperation value " + value);
    }
}
