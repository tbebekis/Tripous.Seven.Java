/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.Connection;
import java.sql.SQLException;

/** SQLite database access through the standard JDBC API. */
public final class SqlProviderSqlite extends SqlProvider {
    //  ● Construction
    /** Creates a SQLite provider without opening a connection. */
    public SqlProviderSqlite() {
    }

    //  ● Properties
    /** Returns the SQLite server type. */
    @Override
    public DbServerType serverType() {
        return DbServerType.Sqlite;
    }
    /** Returns the SQLite display description used by Tripous. */
    @Override
    public String description() {
        return "SQLite3";
    }

    //  ● Connections
    /** Rejects settings for another driver before dispatching to JDBC. */
    @Override
    public Connection openConnection(JdbcConnectionSettings settings) throws SQLException {
        if (!settings.url().regionMatches(true, 0, "jdbc:sqlite:", 0, "jdbc:sqlite:".length())) {
            throw new IllegalArgumentException("Expected a SQLite JDBC URL.");
        }
        return super.openConnection(settings);
    }
}
