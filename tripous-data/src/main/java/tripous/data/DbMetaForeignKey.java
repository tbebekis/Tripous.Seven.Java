/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a foreign key with matching local and referenced column order. */
public class DbMetaForeignKey extends DbMetaConstraint {
    private String foreignTable = "";
    private String foreignFields = "";
    private String updateRule = "";
    private String deleteRule = "";

    //  ● Construction
    /** Creates an empty foreign key description. */
    public DbMetaForeignKey() {
    }

    //  ● Properties
    /** Returns the referenced table name. */
    public String foreignTable() {
        return foreignTable;
    }
    /** Sets the referenced table name. */
    public void setForeignTable(String foreignTable) {
        this.foreignTable = Objects.requireNonNullElse(foreignTable, "");
    }
    /** Returns the semicolon-separated referenced field names. */
    public String foreignFields() {
        return foreignFields;
    }
    /** Sets the semicolon-separated referenced field names. */
    public void setForeignFields(String foreignFields) {
        this.foreignFields = Objects.requireNonNullElse(foreignFields, "");
    }
    /** Returns the update action. */
    public String updateRule() {
        return updateRule;
    }
    /** Sets the update action. */
    public void setUpdateRule(String updateRule) {
        this.updateRule = Objects.requireNonNullElse(updateRule, "");
    }
    /** Returns the delete action. */
    public String deleteRule() {
        return deleteRule;
    }
    /** Sets the delete action. */
    public void setDeleteRule(String deleteRule) {
        this.deleteRule = Objects.requireNonNullElse(deleteRule, "");
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return name() + " (" + columns() + ") REFERENCES " + foreignTable + " (" + foreignFields + ")";
    }
}
