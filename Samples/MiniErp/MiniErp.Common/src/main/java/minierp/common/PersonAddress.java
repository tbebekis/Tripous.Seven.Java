/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.common;

/** Describes the address fields used to match a tax jurisdiction. */
public class PersonAddress {
    private String countryId;
    private String region;
    private String postalCode;

    //  ● Construction
    /** Initializes the default values. */
    public PersonAddress() {
    }

    //  ● Properties
    /** The country identifier. */
    public String countryId() {
        return countryId;
    }
    /** Sets the country identifier. */
    public void setCountryId(String value) {
        countryId = value;
    }
    /** The state or province. */
    public String region() {
        return region;
    }
    /** Sets the region. */
    public void setRegion(String value) {
        region = value;
    }
    /** The postal code. */
    public String postalCode() {
        return postalCode;
    }
    /** Sets the postal code. */
    public void setPostalCode(String value) {
        postalCode = value;
    }
}
