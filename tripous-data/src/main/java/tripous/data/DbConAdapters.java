/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.List;
import java.util.Objects;

/** Provides one shared adapter per database server type. */
public final class DbConAdapters {
    private static final List<DbConAdapter> adapters = List.of(
            new MsSqlConAdapter(), new MySqlConAdapter(), new PostgreSqlConAdapter(),
            new FirebirdConAdapter(), new OracleConAdapter(), new SqliteConAdapter());

    //  ● Construction
    /** Prevents construction of the static registry. */
    private DbConAdapters() {
    }

    //  ● Lookup
    /** Returns the shared adapter or throws for an unsupported server type. */
    public static DbConAdapter get(DbServerType serverType) {
        Objects.requireNonNull(serverType, "serverType");
        for (DbConAdapter adapter : adapters) {
            if (adapter.serverType() == serverType) {
                return adapter;
            }
        }
        throw new IllegalArgumentException("Unsupported server type: " + serverType);
    }
    /** Returns the immutable adapter list in C# registry order. */
    public static List<DbConAdapter> getAll() {
        return adapters;
    }
}
