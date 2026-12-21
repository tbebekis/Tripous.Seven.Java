/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Common database object metadata. Null text assignments reset to empty strings. */
public abstract class DbMetaObject {
    private String name = "";
    private String schemaName = "";
    private String sourceCode = "";

    //  ● Construction
    /** Creates an empty object description. */
    protected DbMetaObject() {
    }

    //  ● Properties
    /** Returns the original object name. */
    public String name() {
        return name;
    }
    /** Sets the original object name. */
    public void setName(String name) {
        this.name = Objects.requireNonNullElse(name, "");
    }
    /** Returns the owning schema name. */
    public String schemaName() {
        return schemaName;
    }
    /** Sets the owning schema name. */
    public void setSchemaName(String schemaName) {
        this.schemaName = Objects.requireNonNullElse(schemaName, "");
    }
    /** Returns the original definition when available. */
    public String sourceCode() {
        return sourceCode;
    }
    /** Sets the original definition when available. */
    public void setSourceCode(String sourceCode) {
        this.sourceCode = Objects.requireNonNullElse(sourceCode, "");
    }
    /** Returns the display text derived from the current metadata. */
    public String displayText() {
        return name();
    }
}
