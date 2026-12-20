/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.data.DbConAdapters;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlProviders;

import java.sql.DriverManager;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises JDBC discovery and the SQLite provider without external servers. */
class SqlProviderTest {
    //  ● Discovery
    /** Verifies that every adapter produces a URL recognized by an installed driver. */
    @Test
    void discoversAllDrivers() throws SQLException {
        for (var type : DbServerType.values()) {
            String input = type == DbServerType.Sqlite ? "Database=:memory:" : "Server=localhost;Database=test";
            String url = DbConAdapters.get(type).toJdbcConnectionSettings(input).url();
            assertTrue(DriverManager.getDriver(url).acceptsURL(url), type.name());
        }
    }
    /** Resolves the shared provider and adapter without opening a connection. */
    @Test
    void resolvesSharedProvider() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Sqlite);
        var provider = info.getSqlProvider();
        assertSame(SqlProviders.sqlite(), provider);
        assertSame(info.getConnectionStringAdapter(), provider.connectionStringAdapter());
        assertEquals("Sqlite", provider.name());
        assertEquals("SQLite3", provider.description());
    }

    //  ● Connections
    /** Round-trips Unicode text and confirms that cached settings open independent connections. */
    @Test
    void opensIndependentMemoryDatabases() throws SQLException {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=:memory:");
        var provider = info.getSqlProvider();
        var settings = info.jdbcConnectionSettings();
        var connection = provider.openConnection(info);
        try (connection; var command = connection.createStatement()) {
            command.executeUpdate("create table names (name text)");
            try (var insert = connection.prepareStatement("insert into names values (?)")) {
                insert.setString(1, "Θόδωρος");
                assertEquals(1, insert.executeUpdate());
            }
            try (var rows = command.executeQuery("select name from names")) {
                assertTrue(rows.next());
                assertEquals("Θόδωρος", rows.getString(1));
            }
            try (var other = provider.openConnection(settings);
                 var query = other.createStatement();
                 var rows = query.executeQuery("select count(*) from sqlite_master where name = 'names'")) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1));
            }
        }
        assertTrue(connection.isClosed());
        assertSame(settings, info.jdbcConnectionSettings());
    }
    /** Prevents accidental dispatch to a different driver through either overload. */
    @Test
    void rejectsMismatchedServer() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.PostgreSql);
        info.setConnectionString("Server=localhost;Database=test");
        var settings = info.jdbcConnectionSettings();
        assertThrows(UnsupportedOperationException.class, info::getSqlProvider);
        assertThrows(IllegalArgumentException.class, () -> SqlProviders.sqlite().openConnection(info));
        assertThrows(IllegalArgumentException.class, () -> SqlProviders.sqlite().openConnection(settings));
    }
}
