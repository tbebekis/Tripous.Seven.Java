/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.lib;

/** Defines the geographic level represented by a tax jurisdiction. */
public enum TaxJurisdictionType {
    /** No jurisdiction type is specified. */
    None(0),
    /** A sovereign country. */
    Country(1),
    /** A state, province, or equivalent administrative region. */
    State(2),
    /** A county or equivalent subdivision of a state. */
    County(3),
    /** A city or municipality. */
    City(4),
    /** A special local tax authority or district. */
    Special(5),
    /** A tax territory containing multiple countries, such as the European Union. */
    TaxZone(6);

    private final int value;

    //  ● Construction
    /** Associates the member with its stored value. */
    TaxJurisdictionType(int value) {
        this.value = value;
    }

    //  ● Numeric representation
    /** Returns the stable database value. */
    public int value() {
        return value;
    }
    /** Resolves a stored value and rejects unknown codes. */
    public static TaxJurisdictionType fromValue(int value) {
        for (var item : values()) {
            if (item.value == value) {
                return item;
            }
        }
        throw new IllegalArgumentException("Invalid TaxJurisdictionType value " + value);
    }
}
