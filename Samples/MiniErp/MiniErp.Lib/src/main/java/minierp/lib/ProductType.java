/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the commercial and inventory nature of a product. */
public enum ProductType {
    /** No product type is specified. */
    None(0),
    /** A tangible item that can be sold, purchased, or stocked. */
    Goods(1),
    /** An intangible service provided or purchased. */
    Service(2),
    /** A material consumed in production or assembly. */
    RawMaterial(3);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    ProductType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static ProductType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid ProductType value " + value);
    }
}
