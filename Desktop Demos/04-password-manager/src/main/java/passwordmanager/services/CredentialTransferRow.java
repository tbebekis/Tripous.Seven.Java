/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.services;

import java.time.LocalDateTime;

/** JSON transfer data for the local vault. */
public class CredentialTransferRow {
    private String id;
    private int categoryId;
    private String title;
    private String userName;
    private String url;
    private String password;
    private String notes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    //  ● Properties
    /** Returns the id value. */
    public String id() {
        return id;
    }
    /** Sets the id value. */
    public void setId(String value) {
        id = value;
    }
    /** Returns the categoryId value. */
    public int categoryId() {
        return categoryId;
    }
    /** Sets the categoryId value. */
    public void setCategoryId(int value) {
        categoryId = value;
    }
    /** Returns the title value. */
    public String title() {
        return title;
    }
    /** Sets the title value. */
    public void setTitle(String value) {
        title = value;
    }
    /** Returns the userName value. */
    public String userName() {
        return userName;
    }
    /** Sets the userName value. */
    public void setUserName(String value) {
        userName = value;
    }
    /** Returns the url value. */
    public String url() {
        return url;
    }
    /** Sets the url value. */
    public void setUrl(String value) {
        url = value;
    }
    /** Returns the password value. */
    public String password() {
        return password;
    }
    /** Sets the password value. */
    public void setPassword(String value) {
        password = value;
    }
    /** Returns the notes value. */
    public String notes() {
        return notes;
    }
    /** Sets the notes value. */
    public void setNotes(String value) {
        notes = value;
    }
    /** Returns the createdAt value. */
    public LocalDateTime createdAt() {
        return createdAt;
    }
    /** Sets the createdAt value. */
    public void setCreatedAt(LocalDateTime value) {
        createdAt = value;
    }
    /** Returns the updatedAt value. */
    public LocalDateTime updatedAt() {
        return updatedAt;
    }
    /** Sets the updatedAt value. */
    public void setUpdatedAt(LocalDateTime value) {
        updatedAt = value;
    }
}
