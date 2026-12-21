/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Describes a database constraint and its ordered columns. */
public class DbMetaConstraint extends DbMetaObject {
    private String constraintTypeText = "";
    private ConstraintType constraintType = ConstraintType.Unknown;
    private String columns = "";

    //  ● Construction
    /** Creates an empty constraint description. */
    public DbMetaConstraint() {
    }

    //  ● Properties
    /** Returns the native constraint description. */
    public String constraintTypeText() {
        return constraintTypeText;
    }
    /** Sets the native constraint description. */
    public void setConstraintTypeText(String constraintTypeText) {
        this.constraintTypeText = Objects.requireNonNullElse(constraintTypeText, "");
    }
    /** Returns the portable constraint type. */
    public ConstraintType constraintType() {
        return constraintType;
    }
    /** Sets the portable constraint type. */
    public void setConstraintType(ConstraintType constraintType) {
        this.constraintType = Objects.requireNonNullElse(constraintType, ConstraintType.Unknown);
    }
    /** Returns the semicolon-separated column names. */
    public String columns() {
        return columns;
    }
    /** Sets the semicolon-separated column names. */
    public void setColumns(String columns) {
        this.columns = Objects.requireNonNullElse(columns, "");
    }
    /** Returns the display text derived from the current metadata. */
    @Override
    public String displayText() {
        return name() + (columns.isBlank() ? "" : " (" + columns + ")")
                + (constraintTypeText.isBlank() ? "" : " " + constraintTypeText);
    }
}
