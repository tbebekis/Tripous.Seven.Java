/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Database-specific entry point for JDBC access. Connections belong to the caller. */
public abstract class SqlProvider {
    //  ● Construction
    /** Creates a stateless provider for a database server type. */
    protected SqlProvider() {
    }

    //  ● Properties
    /** Returns the database server type handled by this provider. */
    public abstract DbServerType serverType();
    /** Returns the Tripous name of the server type. */
    public String name() {
        return serverType().name();
    }
    /** Returns the provider's display description. */
    public String description() {
        return name();
    }
    /** Returns the shared connection string adapter for this provider. */
    public DbConAdapter connectionStringAdapter() {
        return DbConAdapters.get(serverType());
    }

    //  ● Connections
    /** Opens the configured connection using a consistent snapshot of its server type and settings. */
    public Connection openConnection(DbConnectionInfo info) throws SQLException {
        JdbcConnectionSettings settings;
        synchronized (info) {
            if (info.dbServerType() != serverType()) {
                throw new IllegalArgumentException("Connection server type does not match " + name() + ".");
            }
            settings = info.jdbcConnectionSettings();
        }
        return openConnection(settings);
    }
    /** Opens a fresh JDBC connection from native settings. The caller must close it. */
    public Connection openConnection(JdbcConnectionSettings settings) throws SQLException {
        // TODO: Apply provider-specific runtime normalization before opening the connection.
        return DriverManager.getConnection(settings.url(), settings.properties());
    }
}
