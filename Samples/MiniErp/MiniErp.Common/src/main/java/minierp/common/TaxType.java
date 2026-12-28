/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the family of indirect tax represented by a tax rate. */
public enum TaxType {
    /** No indirect tax family is specified. */
    None(0),
    /** Value Added Tax, commonly used in Europe and many other countries. */
    Vat(1),
    /** Sales tax, commonly imposed by United States state and local authorities. */
    SalesTax(2),
    /** Goods and Services Tax, used in countries such as Canada and Australia. */
    Gst(3),
    /** Another indirect tax family not represented by the standard values. */
    Other(4);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TaxType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TaxType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TaxType value " + value);
    }
}
