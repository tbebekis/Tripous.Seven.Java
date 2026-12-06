/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** An ordered collection of named data tables. */
public final class DataSet {
    private final List<DataTable> tables = new ArrayList<>();

    //  ● Construction
    /** Creates an empty data set. */
    public DataSet() {
    }

    //  ● Change tracking
    /** Accepts pending row changes in every table. */
    public void AcceptChanges() {
        List.copyOf(tables).forEach(DataTable::acceptChanges);
    }
    /** Reports whether any table has pending row changes. */
    public boolean HasChanges() {
        return tables.stream().anyMatch(DataTable::hasChanges);
    }
    /** Reverts pending row changes in every table. */
    public void RevokeChanges() {
        List.copyOf(tables).forEach(DataTable::rejectChanges);
    }

    //  ● Table lookup
    /** Returns the table position for a name, ignoring case, or -1. */
    public int IndexOfTable(String name) {
        for (int index = 0; index < tables.size(); index++) {
            if (tables.get(index).name().equalsIgnoreCase(name)) {
                return index;
            }
        }
        return -1;
    }
    /** Returns the position of this table instance, or -1. */
    public int IndexOfTable(DataTable tbl) {
        for (int index = 0; index < tables.size(); index++) {
            if (tables.get(index) == tbl) {
                return index;
            }
        }
        return -1;
    }
    /** Returns the position if valid, or -1. */
    public int IndexOfTable(int index) {
        return index >= 0 && index < tables.size() ? index : -1;
    }
    /** Reports whether a table with the given name exists. */
    public boolean ContainsTable(String name) {
        return IndexOfTable(name) >= 0;
    }
    /** Reports whether the given table instance belongs to this data set. */
    public boolean ContainsTable(DataTable tbl) {
        return IndexOfTable(tbl) >= 0;
    }
    /** Reports whether a table exists at the given position. */
    public boolean ContainsTable(int index) {
        return IndexOfTable(index) >= 0;
    }
    /** Returns the named table, or null if absent. */
    public DataTable FindTable(String name) {
        return FindTable(IndexOfTable(name));
    }
    /** Returns the supplied table if it belongs to this data set, or null. */
    public DataTable FindTable(DataTable tbl) {
        return FindTable(IndexOfTable(tbl));
    }
    /** Returns the table at the given position, or null if absent. */
    public DataTable FindTable(int index) {
        return ContainsTable(index) ? tables.get(index) : null;
    }

    //  ● Table membership
    /** Creates a named table, or returns the existing table with that name. */
    public DataTable AddTable(String name) {
        DataTable tbl = new DataTable();
        tbl.setName(name);
        return AddTable(tbl);
    }
    /**
     * Adds a named table, moving it from its previous data set if necessary.
     * Returns an existing table with the same name without moving the supplied table.
     */
    public DataTable AddTable(DataTable tbl) {
        Objects.requireNonNull(tbl, "table");
        DataTable existing = FindTable(tbl.name());
        if (existing != null) {
            return existing;
        }
        validateTableName(tbl, tbl.name());
        DataSet previous = tbl.dataSet();
        if (previous != null) {
            previous.RemoveTable(tbl);
        }
        tables.add(tbl);
        tbl.setDataSet(this);
        return tbl;
    }
    /** Removes the named table if present. */
    public boolean RemoveTable(String name) {
        return RemoveTable(IndexOfTable(name));
    }
    /** Removes the supplied table instance if present. */
    public boolean RemoveTable(DataTable tbl) {
        return RemoveTable(IndexOfTable(tbl));
    }
    /** Removes the table at the given position if present. */
    public boolean RemoveTable(int index) {
        if (!ContainsTable(index)) {
            return false;
        }
        tables.remove(index).setDataSet(null);
        return true;
    }
    /** Detaches all tables from this data set. */
    public void Clear() {
        tables.forEach(tbl -> tbl.setDataSet(null));
        tables.clear();
    }
    /** Prevents blank or conflicting names for member tables. */
    void validateTableName(DataTable tbl, String name) {
        if (name.isBlank()) {
            throw new IllegalArgumentException("A table in a data set needs a name");
        }
        DataTable existing = FindTable(name);
        if (existing != null && existing != tbl) {
            throw new IllegalArgumentException("Duplicate table name: " + name);
        }
    }
}
