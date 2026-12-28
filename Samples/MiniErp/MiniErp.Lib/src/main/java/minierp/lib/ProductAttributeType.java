/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the data type of a product attribute value. */
public enum ProductAttributeType {
    /** No attribute data type is specified. */
    None(0),
    /** A free-form text value. */
    Text(1),
    /** A whole-number value. */
    Integer(2),
    /** A decimal numeric value. */
    Decimal(3),
    /** A value selected from predefined options. */
    Option(4);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    ProductAttributeType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static ProductAttributeType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ProductAttributeType value " + value);
    }
}
