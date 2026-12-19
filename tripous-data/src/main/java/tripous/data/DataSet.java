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
    public void acceptChanges() {
        List.copyOf(tables).forEach(DataTable::acceptChanges);
    }
    /** Reports whether any table has pending row changes. */
    public boolean hasChanges() {
        return tables.stream().anyMatch(DataTable::hasChanges);
    }
    /** Reverts pending row changes in every table. */
    public void rejectChanges() {
        List.copyOf(tables).forEach(DataTable::rejectChanges);
    }

    //  ● Table lookup
    /** Returns the table position for a name, ignoring case, or -1. */
    public int indexOfTable(String name) {
        for (int index = 0; index < tables.size(); index++) {
            if (tables.get(index).name().equalsIgnoreCase(name)) {
                return index;
            }
        }
        return -1;
    }
    /** Returns the position of this table instance, or -1. */
    public int indexOfTable(DataTable tbl) {
        for (int index = 0; index < tables.size(); index++) {
            if (tables.get(index) == tbl) {
                return index;
            }
        }
        return -1;
    }
    /** Returns the position if valid, or -1. */
    public int indexOfTable(int index) {
        return index >= 0 && index < tables.size() ? index : -1;
    }
    /** Reports whether a table with the given name exists. */
    public boolean containsTable(String name) {
        return indexOfTable(name) >= 0;
    }
    /** Reports whether the given table instance belongs to this data set. */
    public boolean containsTable(DataTable tbl) {
        return indexOfTable(tbl) >= 0;
    }
    /** Reports whether a table exists at the given position. */
    public boolean containsTable(int index) {
        return indexOfTable(index) >= 0;
    }
    /** Returns the named table, or null if absent. */
    public DataTable findTable(String name) {
        return findTable(indexOfTable(name));
    }
    /** Returns the supplied table if it belongs to this data set, or null. */
    public DataTable findTable(DataTable tbl) {
        return findTable(indexOfTable(tbl));
    }
    /** Returns the table at the given position, or null if absent. */
    public DataTable findTable(int index) {
        return containsTable(index) ? tables.get(index) : null;
    }

    //  ● Table membership
    /** Creates a named table, or returns the existing table with that name. */
    public DataTable addTable(String name) {
        DataTable tbl = new DataTable();
        tbl.setName(name);
        return addTable(tbl);
    }
    /**
     * Adds a named table, moving it from its previous data set if necessary.
     * Returns an existing table with the same name without moving the supplied table.
     */
    public DataTable addTable(DataTable tbl) {
        Objects.requireNonNull(tbl, "table");
        DataTable existing = findTable(tbl.name());
        if (existing != null) {
            return existing;
        }
        validateTableName(tbl, tbl.name());
        DataSet previous = tbl.dataSet();
        if (previous != null) {
            previous.removeTable(tbl);
        }
        tables.add(tbl);
        tbl.setDataSet(this);
        return tbl;
    }
    /** Removes the named table if present. */
    public boolean removeTable(String name) {
        return removeTable(indexOfTable(name));
    }
    /** Removes the supplied table instance if present. */
    public boolean removeTable(DataTable tbl) {
        return removeTable(indexOfTable(tbl));
    }
    /** Removes the table at the given position if present. */
    public boolean removeTable(int index) {
        if (!containsTable(index)) {
            return false;
        }
        tables.remove(index).setDataSet(null);
        return true;
    }
    /** Detaches all tables from this data set. */
    public void clear() {
        tables.forEach(tbl -> tbl.setDataSet(null));
        tables.clear();
    }
    /** Prevents blank or conflicting names for member tables. */
    void validateTableName(DataTable tbl, String name) {
        if (name.isBlank()) {
            throw new IllegalArgumentException("A table in a data set needs a name");
        }
        DataTable existing = findTable(name);
        if (existing != null && existing != tbl) {
            throw new IllegalArgumentException("Duplicate table name: " + name);
        }
    }
}
