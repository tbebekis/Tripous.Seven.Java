/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines how a tax rule calculates its monetary tax component. */
public enum TaxCalculationType {
    /** No tax calculation method is specified. */
    None(0),
    /** Calculates tax as a percentage of the taxable amount. */
    Percentage(1),
    /** Calculates tax on the taxable amount including previously calculated tax components. */
    TaxOnTax(2);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TaxCalculationType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TaxCalculationType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TaxCalculationType value " + value);
    }
}
