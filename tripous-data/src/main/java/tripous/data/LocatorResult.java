/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;

/** Owns the returned table. Custom locators may supply an application-owned list instead. */
public class LocatorResult implements AutoCloseable {
    private LocatorResultStatus status = LocatorResultStatus.None;
    private String message;
    private MemTable tblResult;
    private List<?> objectList;

    //  ● Construction
    /** Creates an empty result. */
    public LocatorResult() {
    }
    /** Creates a result with an explanatory message. */
    LocatorResult(LocatorResultStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    //  ● Properties
    /** Returns the outcome reported by the locator. */
    public LocatorResultStatus status() {
        return status;
    }
    /** Sets the outcome independently of the collection. */
    public void setStatus(LocatorResultStatus value) {
        status = value;
    }
    /** Returns the optional explanation. */
    public String message() {
        return message;
    }
    /** Sets the optional explanation. */
    public void setMessage(String value) {
        message = value;
    }
    /** Returns the owned table or null when no table was supplied. */
    public MemTable table() {
        return tblResult;
    }
    /** Transfers ownership of the supplied table to this result. */
    public void setTable(MemTable tbl) {
        if (tblResult != tbl) {
            close();
            tblResult = tbl;
        }
    }
    /** Returns the work view of the result table or null. */
    public DataView view() {
        return tblResult == null ? null : tblResult.dataView();
    }
    /** Returns the optional object list supplied by a custom locator. */
    public List<?> objectList() {
        return objectList;
    }
    /** Attaches an application-owned result list. */
    public void setObjectList(List<?> value) {
        objectList = value;
    }
    /** Identifies the active collection, giving the table precedence. */
    public LocatorResultListKind listKind() {
        if (tblResult != null) {
            return LocatorResultListKind.MemTable;
        }
        return objectList == null ? LocatorResultListKind.None : LocatorResultListKind.ObjectList;
    }
    /** Counts all returned rows independently of any view filter. */
    public int count() {
        if (tblResult != null) {
            return tblResult.rowCount();
        }
        return objectList == null ? 0 : objectList.size();
    }
    /** Checks both the reported status and the current size. */
    public boolean hasSingleResult() {
        return status == LocatorResultStatus.SingleResult && count() == 1;
    }
    /** Checks both the reported status and the current size. */
    public boolean hasMultipleResults() {
        return status == LocatorResultStatus.MultipleResults && count() > 1;
    }
    /** Returns whether the caller should narrow the search. */
    public boolean hasTooManyResults() {
        return status == LocatorResultStatus.TooManyResults;
    }
    /** Returns whether a locator explicitly reported an error. */
    public boolean hasError() {
        return status == LocatorResultStatus.Error;
    }

    //  ● Lifecycle
    /** Releases the owned table and its views. */
    @Override
    public void close() {
        if (tblResult != null) {
            tblResult.close();
            tblResult = null;
        }
    }
}
