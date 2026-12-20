/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.util.Objects;

/** Provides shared SQL providers independently of the installed JDBC drivers. */
public final class SqlProviders {
    private static final SqlProviderSqlite sqlite = new SqlProviderSqlite();

    //  ● Construction
    /** Prevents instantiation of the registry. */
    private SqlProviders() {
    }

    //  ● Lookup
    /** Returns the shared provider or throws if Tripous has no implementation for the server. */
    public static SqlProvider getSqlProvider(DbServerType serverType) {
        return switch (Objects.requireNonNull(serverType, "serverType")) {
            case Sqlite -> sqlite;
            // TODO: Register the remaining providers as their implementations become available.
            default -> throw new UnsupportedOperationException("No SQL provider is available for " + serverType + ".");
        };
    }
    /** Returns the shared SQLite provider. */
    public static SqlProviderSqlite sqlite() {
        return sqlite;
    }
}
