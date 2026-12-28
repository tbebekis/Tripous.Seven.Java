/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the business purpose of a postal address. */
public enum AddressType {
    /** No address purpose is specified. */
    None(0),
    /** The primary general-purpose address. */
    Main(1),
    /** The address used for billing and invoicing. */
    Billing(2),
    /** The address used for shipping and delivery. */
    Shipping(3),
    /** An address with another business purpose. */
    Other(4);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    AddressType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static AddressType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid AddressType value " + value);
    }
}
