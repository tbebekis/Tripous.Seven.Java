/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Ordered SQL inputs with case-insensitive, unique names. */
public final class SqlParams implements Iterable<SqlParam> {
    private final List<SqlParam> entries = new ArrayList<>();
    private final List<SqlParam> items = Collections.unmodifiableList(entries);

    //  ● Construction
    /** Creates an empty parameter collection. */
    public SqlParams() {
    }

    //  ● Parameters
    /** Adds a named value and returns this collection for chaining. */
    public SqlParams add(String name, Object value) {
        var param = new SqlParam(name, value);
        for (var item : entries) {
            if (item.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("Duplicate SQL parameter: " + name);
            }
        }
        entries.add(param);
        return this;
    }
    /** Returns the number of supplied parameters. */
    public int count() {
        return entries.size();
    }
    /** Returns a parameter by zero-based insertion index. */
    public SqlParam get(int index) {
        return entries.get(index);
    }
    /** Returns a live read-only view in insertion order. */
    public List<SqlParam> items() {
        return items;
    }
    /** Iterates in insertion order without permitting removal. */
    @Override
    public Iterator<SqlParam> iterator() {
        return items.iterator();
    }
}
