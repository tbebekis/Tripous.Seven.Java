/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.ConcurrentSkipListMap;

/** Shares a schema by connection name. The first registration supplies the connection settings. */
public final class DbSchemas {
    private static final ConcurrentSkipListMap<String, DbSchema> items =
            new ConcurrentSkipListMap<>(String.CASE_INSENSITIVE_ORDER);

    //  ● Private methods
    /** Requires a nonblank registry key without altering its spelling. */
    private static String checkName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A connection name is required.");
        }
        return name;
    }

    //  ● Construction
    /** Prevents instantiation of the shared registry. */
    private DbSchemas() {
    }

    //  ● Lookup
    /** Returns the registered schema or null for a missing or blank name. */
    public static DbSchema find(String name) {
        return name == null || name.isBlank() ? null : items.get(name);
    }
    /** Returns or registers the schema, or returns null for missing or unnamed settings. */
    public static DbSchema findOrAdd(DbConnectionInfo connectionInfo) {
        String name = connectionInfo == null ? null : connectionInfo.name();
        return name == null || name.isBlank() ? null : items.computeIfAbsent(name, key -> new DbSchema(connectionInfo));
    }
    /** Returns an existing schema or throws if the connection name has not been registered. */
    public static DbSchema get(String name) {
        var schema = items.get(checkName(name));
        if (schema == null) {
            throw new NoSuchElementException("Database schema not found for connection: " + name);
        }
        return schema;
    }
    /** Returns or registers a schema for named settings without accessing the database. */
    public static DbSchema getOrAdd(DbConnectionInfo connectionInfo) {
        Objects.requireNonNull(connectionInfo, "connectionInfo");
        String name = checkName(connectionInfo.name());
        return items.computeIfAbsent(name, key -> new DbSchema(connectionInfo));
    }
    /** Removes the registry entry and reports whether it existed. */
    public static boolean remove(String name) {
        return items.remove(checkName(name)) != null;
    }
}
