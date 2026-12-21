/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes an index in the database catalog. */
public class DbMetaIndex extends DbMetaObject {
    private boolean isUnique;
    private String indexType = "";
    private String columns = "";

    //  ● Construction
    /** Creates an empty index description. */
    public DbMetaIndex() {
    }

    //  ● Properties
    /** Returns whether the index enforces uniqueness. */
    public boolean isUnique() {
        return isUnique;
    }
    /** Sets whether the index enforces uniqueness. */
    public void setIsUnique(boolean isUnique) {
        this.isUnique = isUnique;
    }
    /** Returns the native index type. */
    public String indexType() {
        return indexType;
    }
    /** Sets the native index type. */
    public void setIndexType(String indexType) {
        this.indexType = Objects.requireNonNullElse(indexType, "");
    }
    /** Returns the semicolon-separated index columns in key order. */
    public String columns() {
        return columns;
    }
    /** Sets the semicolon-separated index columns in key order. */
    public void setColumns(String columns) {
        this.columns = Objects.requireNonNullElse(columns, "");
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return name() + " (" + columns + ")" + (isUnique ? " UNIQUE" : "");
    }
}
