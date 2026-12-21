/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.BaseDef;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/** Describes a unique constraint on one or more table fields. */
public class UniqueConstraintDef extends BaseDef {
    private String fieldNames = "";

    //  ● Construction
    /** Creates an unnamed constraint without fields. */
    public UniqueConstraintDef() {
    }

    //  ● Validation
    /** Returns the field names in declaration order, without empty entries. */
    List<String> parsedFieldNames() {
        return Arrays.stream(Objects.toString(fieldNames, "").split(","))
                .map(String::strip).filter(value -> !value.isEmpty()).toList();
    }
    /** Checks the optional name and requires at least one valid field identifier. */
    @Override
    public void checkDescriptor() {
        if (!name().isBlank()) {
            DataTableDef.validateIdentifier(name());
        }
        var names = parsedFieldNames();
        if (names.isEmpty()) {
            throw new IllegalStateException("A unique constraint must specify at least one field.");
        }
        names.forEach(DataTableDef::validateIdentifier);
    }

    //  ● SQL generation
    /** Returns the constraint SQL using the explicit name. */
    public String getDefText() {
        return getDefText(name());
    }
    /** Returns the constraint SQL using the supplied name without changing the descriptor. */
    public String getDefText(String constraintName) {
        checkDescriptor();
        DataTableDef.validateIdentifier(constraintName);
        return "CONSTRAINT " + constraintName + " UNIQUE (" + String.join(", ", parsedFieldNames()) + ")";
    }

    //  ● Properties
    /** Returns an empty name when the table should generate one. */
    @Override
    public String name() {
        return Objects.toString(assignedName, "");
    }
    /** Returns the comma-separated field names. */
    public String fieldNames() {
        return fieldNames;
    }
    /** Sets the comma-separated field names. */
    public void setFieldNames(String value) {
        fieldNames = value;
    }
}
