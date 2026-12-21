/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

/** Describes a table or view and the SQL statement that creates it. */
public class SchemaItem {
    private String name = "";
    private String sqlText = "";

    //  ● Construction
    /** Creates an empty schema item. */
    public SchemaItem() {
    }

    //  ● Validation
    /** Requires a name and creation SQL without parsing or rewriting either value. */
    public void checkDescriptor() {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A schema object name is required.");
        }
        if (sqlText == null || sqlText.isBlank()) {
            throw new IllegalArgumentException("Creation SQL is required for schema object '" + name + "'.");
        }
    }

    //  ● Properties
    /** Returns the object name used to check whether the object exists. */
    public String name() {
        return name;
    }
    /** Sets the schema object name. */
    public void setName(String value) {
        name = value;
    }
    /** Returns the original creation statement, including any portable SQL tokens. */
    public String sqlText() {
        return sqlText;
    }
    /** Sets the handwritten or generated creation statement. */
    public void setSqlText(String value) {
        sqlText = value;
    }
}
