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
import java.util.NoSuchElementException;
import java.util.Objects;

/** Ordered connection properties. Type lookups use the first matching entry. */
public final class DbConProps implements Iterable<DbConProp> {
    private final List<DbConProp> items = new ArrayList<>();

    //  ● Construction
    /** Creates an empty collection. */
    public DbConProps() {
    }

    //  ● Collection
    /** Appends a property, preserving repeated entries for the adapter to inspect. */
    public void add(DbConProp prop) {
        items.add(Objects.requireNonNull(prop, "prop"));
    }
    /** Returns the number of properties. */
    public int size() {
        return items.size();
    }
    /** Iterates in insertion order without allowing removal. */
    @Override
    public Iterator<DbConProp> iterator() {
        return Collections.unmodifiableList(items).iterator();
    }

    //  ● Lookup
    /** Returns the first property of the given type, or null if absent. */
    public DbConProp find(DbConPropType propType) {
        for (DbConProp prop : items) {
            if (prop.propType() == propType) {
                return prop;
            }
        }
        return null;
    }
    /** Returns the first matching property or throws if absent. */
    public DbConProp get(DbConPropType propType) {
        DbConProp prop = find(propType);
        if (prop == null) {
            throw new NoSuchElementException("Connection string property not found: " + propType);
        }
        return prop;
    }
    /** Returns true when the first matching value is neither null nor empty. */
    public boolean hasProp(DbConPropType propType) {
        DbConProp prop = find(propType);
        return prop != null && prop.value() != null && !prop.value().isEmpty();
    }
    /** Returns the first matching value or throws if the property is absent. */
    public String getValue(DbConPropType propType) {
        return get(propType).value();
    }
    /** Updates the first matching value or throws if the property is absent. */
    public void setValue(DbConPropType propType, String value) {
        get(propType).setValue(value);
    }
}
