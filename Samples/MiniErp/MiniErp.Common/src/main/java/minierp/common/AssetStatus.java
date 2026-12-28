/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Defines the lifecycle status of a fixed asset. */
public enum AssetStatus {
    /** No asset status is specified. */
    None(0),
    /** The asset record is being prepared. */
    Draft(1),
    /** The asset is owned and currently in use. */
    Active(2),
    /** The asset has been removed from active use. */
    Disposed(3),
    /** The asset was disposed of through a sale. */
    Sold(4),
    /** The asset was discarded or destroyed as scrap. */
    Scrapped(5);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    AssetStatus(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static AssetStatus fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid AssetStatus value " + value);
    }
}
