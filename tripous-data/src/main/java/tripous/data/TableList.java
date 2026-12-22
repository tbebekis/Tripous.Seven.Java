/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.TripousList;

import java.util.NoSuchElementException;

/** Holds the named working tables of a data module in insertion order. */
public class TableList extends TripousList<MemTable> {
    //  ● Construction
    /** Creates an empty table collection. */
    public TableList() {
    }

    //  ● Validation
    /** Checks the instance and its name before insertion or replacement. */
    @Override
    protected void checkAdding(MemTable tbl) {
        super.checkAdding(tbl);
        if (tbl.name().isBlank()) {
            throw new IllegalArgumentException("A table name is required.");
        }
        if (find(tbl.name()) != null) {
            throw new IllegalStateException("A table named '" + tbl.name() + "' is already in the collection.");
        }
    }

    //  ● Lookup
    /** Returns the first table with the given name ignoring case, or null if absent. */
    public MemTable find(String name) {
        for (var tbl : this) {
            if (tbl.name().equalsIgnoreCase(name)) {
                return tbl;
            }
        }
        return null;
    }
    /** Returns the named table or throws if it is absent. */
    public MemTable get(String name) {
        var tbl = find(name);
        if (tbl == null) {
            throw new NoSuchElementException("Table not found: " + name);
        }
        return tbl;
    }
}
