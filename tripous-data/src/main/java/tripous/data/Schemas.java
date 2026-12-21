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
import java.util.List;

/** Application-wide registry of schema definitions by domain and connection name. */
public final class Schemas {
    private static final List<Schema> items = Collections.synchronizedList(new ArrayList<>());

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Schemas() {
    }

    //  ● Lookup
    /** Returns the first case-insensitive match or null for missing or blank names. */
    public static Schema find(String domain, String connectionName) {
        if (domain == null || domain.isBlank() || connectionName == null || connectionName.isBlank()) {
            return null;
        }
        synchronized (items) {
            for (var item : items) {
                if (item != null && domain.equalsIgnoreCase(item.domain())
                        && connectionName.equalsIgnoreCase(item.connectionName())) {
                    return item;
                }
            }
            return null;
        }
    }
    /** Returns or registers a schema, preserving the original spelling of both names. */
    public static Schema findOrAdd(String domain, String connectionName) {
        Schema.checkNames(domain, connectionName);
        synchronized (items) {
            var result = find(domain, connectionName);
            if (result == null) {
                result = new Schema();
                result.setDomain(domain);
                result.setConnectionName(connectionName);
                items.add(result);
            }
            return result;
        }
    }
    /** Returns whether the domain is registered for the named connection. */
    public static boolean exists(String domain, String connectionName) {
        return find(domain, connectionName) != null;
    }

    //  ● Properties
    /** Returns the mutable registry in registration order. */
    public static List<Schema> list() {
        return items;
    }
}
