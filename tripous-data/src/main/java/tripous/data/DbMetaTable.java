/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.JsonProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Describes a database table and its related objects. */
public class DbMetaTable extends DbMetaObject {
    private final List<DbMetaColumn> columns = new ArrayList<>();
    private final List<DbMetaForeignKey> foreignKeys = new ArrayList<>();
    private final List<DbMetaConstraint> constraints = new ArrayList<>();
    private final List<DbMetaIndex> indexes = new ArrayList<>();
    private final List<DbMetaTrigger> triggers = new ArrayList<>();

    //  ● Construction
    /** Creates an empty table description. */
    public DbMetaTable() {
    }

    //  ● Properties
    /** Returns the mutable list of columns in metadata order. */
    @JsonProperty
    public List<DbMetaColumn> columns() {
        return columns;
    }
    /** Returns the mutable list of foreign keys in metadata order. */
    @JsonProperty
    public List<DbMetaForeignKey> foreignKeys() {
        return foreignKeys;
    }
    /** Returns the mutable list of constraints in metadata order. */
    @JsonProperty
    public List<DbMetaConstraint> constraints() {
        return constraints;
    }
    /** Returns the mutable list of indexes in metadata order. */
    @JsonProperty
    public List<DbMetaIndex> indexes() {
        return indexes;
    }
    /** Returns the mutable list of triggers in metadata order. */
    @JsonProperty
    public List<DbMetaTrigger> triggers() {
        return triggers;
    }

    //  ● SQL text
    /** Lists the column names in their original order, one per line. */
    public String getFieldNameList() {
        return columns.stream().map(DbMetaColumn::name).collect(Collectors.joining(", " + System.lineSeparator()));
    }
    /** Returns the original DDL or a visibly incomplete illustration for display only. */
    public String getCreateTable() {
        if (!sourceCode().isBlank()) {
            return sourceCode();
        }
        String definitions = columns.stream().map(DbMetaColumn::displayText).collect(Collectors.joining(",\n    "));
        return "-- Incomplete representation; constraints, defaults and other details may be missing.\n"
                + "CREATE TABLE " + name() + " (\n    " + definitions + "\n)";
    }
}
