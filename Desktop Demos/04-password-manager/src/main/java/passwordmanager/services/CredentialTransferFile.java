/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.services;

import java.util.List;

/** JSON transfer data for the local vault. */
public class CredentialTransferFile {
    private List<CredentialTransferCategoryRow> categories;
    private List<CredentialTransferRow> credentials;
    private String authentication;

    //  ● Properties
    /** Returns the categories value. */
    public List<CredentialTransferCategoryRow> categories() {
        return categories;
    }
    /** Sets the categories value. */
    public void setCategories(List<CredentialTransferCategoryRow> value) {
        categories = value;
    }
    /** Returns the credentials value. */
    public List<CredentialTransferRow> credentials() {
        return credentials;
    }
    /** Sets the credentials value. */
    public void setCredentials(List<CredentialTransferRow> value) {
        credentials = value;
    }
    /** Returns the authentication value. */
    public String authentication() {
        return authentication;
    }
    /** Sets the authentication value. */
    public void setAuthentication(String value) {
        authentication = value;
    }
}
