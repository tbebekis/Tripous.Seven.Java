/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Specifies an exact key, a text search or a bounded browse. */
public class LocatorRequest {
    private Object keyValue;
    private String searchTerm;
    private String searchField;
    private boolean isMultiRow;
    private LocatorContext context;

    //  ● Construction
    /** Creates a browse request in single-row mode. */
    public LocatorRequest() {
    }

    //  ● Properties
    /** Returns the exact key, which takes precedence over text. */
    public Object keyValue() {
        return keyValue;
    }
    /** Sets the key or null to enable text search. */
    public void setKeyValue(Object value) {
        keyValue = value;
    }
    /** Returns the literal text to find. */
    public String searchTerm() {
        return searchTerm;
    }
    /** Sets the text or a blank value for browsing. */
    public void setSearchTerm(String value) {
        searchTerm = value;
    }
    /** Returns the optional restriction to a single declared search field. */
    public String searchField() {
        return searchField;
    }
    /** Restricts text search to the specified field. */
    public void setSearchField(String value) {
        searchField = value;
    }
    /** Returns whether the multi-row field selection applies. */
    public boolean isMultiRow() {
        return isMultiRow;
    }
    /** Chooses the search field selection for the caller. */
    public void setMultiRow(boolean value) {
        isMultiRow = value;
    }
    /** Returns the context, creating an empty one when needed. */
    public LocatorContext context() {
        if (context == null) {
            context = new LocatorContext();
        }
        return context;
    }
    /** Replaces the request context. */
    public void setContext(LocatorContext value) {
        context = value;
    }
}
