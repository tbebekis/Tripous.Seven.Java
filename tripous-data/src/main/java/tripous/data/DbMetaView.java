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

/** Describes a database view and its result columns. */
public class DbMetaView extends DbMetaObject {
    private final List<DbMetaColumn> columns = new ArrayList<>();

    //  ● Construction
    /** Creates an empty view description. */
    public DbMetaView() {
    }

    //  ● Properties
    /** Returns the mutable list of columns in metadata order. */
    @JsonProperty
    public List<DbMetaColumn> columns() {
        return columns;
    }

    //  ● SQL text
    /** Lists the column names in their original order, one per line. */
    public String getFieldNameList() {
        return columns.stream().map(DbMetaColumn::name).collect(Collectors.joining(", " + System.lineSeparator()));
    }
}
