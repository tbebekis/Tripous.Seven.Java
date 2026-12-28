/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the operational purpose of a warehouse. */
public enum WarehouseType {
    /** No warehouse type is specified. */
    None(0),
    /** The primary company warehouse. */
    Main(1),
    /** A retail or branch store warehouse. */
    Store(2),
    /** A temporary warehouse for goods in transit. */
    Transit(3),
    /** A warehouse used for production materials and output. */
    Production(4),
    /** A warehouse for damaged, rejected, or scrap items. */
    Scrap(5),
    /** A logical warehouse without a physical storage location. */
    Virtual(6);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    WarehouseType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static WarehouseType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid WarehouseType value " + value);
    }
}
