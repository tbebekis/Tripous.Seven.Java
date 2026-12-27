/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.services;

/** JSON transfer data for the local vault. */
public class CredentialTransferCategoryRow {
    private int id;
    private String name;
    private int displayOrder;

    //  ● Properties
    /** Returns the id value. */
    public int id() {
        return id;
    }
    /** Sets the id value. */
    public void setId(int value) {
        id = value;
    }
    /** Returns the name value. */
    public String name() {
        return name;
    }
    /** Sets the name value. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the displayOrder value. */
    public int displayOrder() {
        return displayOrder;
    }
    /** Sets the displayOrder value. */
    public void setDisplayOrder(int value) {
        displayOrder = value;
    }
}
