/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the business domain and direction of a trade document. */
public enum TradeType {
    /** No trade type is specified. */
    None(0),
    /** A customer-facing sales transaction. */
    Sales(1),
    /** A supplier-facing purchase transaction. */
    Purchases(2),
    /** An internal warehouse or inventory transaction. */
    Warehouse(3),
    /** A financial transaction involving money or balances. */
    Financial(4),
    /** An accounting transaction recorded in the ledger. */
    Accounting(5);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TradeType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TradeType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TradeType value " + value);
    }
}
