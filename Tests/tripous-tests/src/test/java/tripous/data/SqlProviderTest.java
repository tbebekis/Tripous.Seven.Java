/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import tripous.SysConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Locale;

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

    //  ● SQL literals
    /** Verifies both date overloads and whole seconds under a Thai formatting locale. */
    @Test
    @ResourceLock(Resources.LOCALE)
    void sqlDateLiteralsUseInvariantFormatting() {
        var previous = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("th-TH"));
            var value = LocalDateTime.of(2026, 11, 27, 14, 5, 6, 987_000_000);
            for (var type : DbServerType.values()) {
                var provider = SqlProviders.getSqlProvider(type);
                boolean oracle = type == DbServerType.Oracle;
                String date = oracle ? "TO_DATE('2026-11-27', 'YYYY-MM-DD')" : "'2026-11-27'";
                String dateTime = oracle ? "TO_DATE('2026-11-27 14:05:06', 'YYYY-MM-DD HH24:MI:SS')"
                        : "'2026-11-27 14:05:06'";
                assertEquals(date, provider.qsDate(value.toLocalDate()), type.name());
                assertEquals(date, provider.qsDate(value), type.name());
                assertEquals(dateTime, provider.qsDateTime(value), type.name());
            }
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }
    /** Keeps zero seconds and the calendar year at the week-based year boundary. */
    @Test
    void midnightLiteral() {
        var value = LocalDateTime.of(2021, 1, 1, 0, 0);
        assertEquals("'2021-01-01 00:00:00'", SqlProviders.sqlite().qsDateTime(value));
    }

    //  ● Connections
    /** Each new connection enforces references even if the previous one disabled them. */
    @Test
    void enablesForeignKeysOnEveryOpen(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("references.db"));
        var store = new SqlStore(info);
        store.execSql("create table Parent(Id integer primary key)");
        store.execSql("create table Child(ParentId integer references Parent(Id))");
        store.execSql("insert into Parent values(1)");
        store.execSql("insert into Child values(1)");
        store.execSql("pragma foreign_keys=off");
        assertEquals(1, store.integerResult("pragma foreign_keys", -1));
        assertThrows(SQLException.class, () -> store.execSql("insert into Child values(2)"));
        assertThrows(SQLException.class, () -> store.execSql("delete from Parent where Id=1"));
        assertEquals(1, store.integerResult("select count(*) from Child", -1));
        assertTrue(info.jdbcConnectionSettings().properties().isEmpty());
    }
    /** Checks the actual driver state for memory, URI, native and cross-language options. */
    @Test
    void honorsExplicitForeignKeySettings() throws SQLException {
        var info = new DbConnectionInfo();
        for (String option : new String[]{"", ";foreign_keys=true", ";Foreign Keys=True", ";FOREIGN_KEYS=ON",
                "?foreign_keys=off;Foreign Keys=True"}) {
            info.setConnectionString("Database=:memory:" + option);
            assertEquals(1, new SqlStore(info).integerResult("pragma foreign_keys", -1), option);
        }
        for (String option : new String[]{"foreign_keys=false", "Foreign Keys=False", "FOREIGN_KEYS=0", "ForeignKeys=off"}) {
            info.setConnectionString("Database=:memory:;" + option);
            assertEquals(0, new SqlStore(info).integerResult("pragma foreign_keys", -1), option);
        }
        info.setConnectionString("Database=file::memory:?cache=private&foreign_keys=off");
        assertEquals(0, new SqlStore(info).integerResult("pragma foreign_keys", -1));
    }
    /** Invalid or conflicting options must not silently disable enforcement. */
    @Test
    void rejectsAmbiguousForeignKeys() {
        var provider = SqlProviders.sqlite();
        for (String option : new String[]{"foreign_keys=typo", "Foreign Keys=false;foreign_keys=true"}) {
            var settings = provider.connectionStringAdapter().toJdbcConnectionSettings("Database=:memory:;" + option);
            assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(settings));
        }
    }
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
        assertSame(SqlProviders.postgreSql(), info.getSqlProvider());
        assertSame(SqlProviders.oracle(), SqlProviders.getSqlProvider(DbServerType.Oracle));
        assertThrows(IllegalArgumentException.class, () -> SqlProviders.sqlite().openConnection(info));
        assertThrows(IllegalArgumentException.class, () -> SqlProviders.sqlite().openConnection(settings));
    }

    //  ● Connection checks
    /** Silent checks include adapter failures, while explicit checks preserve the cause. */
    @Test
    void checksInvalidSettings() throws SQLException {
        var info = new DbConnectionInfo();
        var provider = info.getSqlProvider();
        info.setConnectionString("Database=a;Filename=b");
        assertFalse(provider.canConnect(info));
        assertFalse(provider.canConnect(info, false));
        assertThrows(IllegalArgumentException.class, () -> provider.canConnect(info, true));
        info.setConnectionString("Database=:memory:");
        assertTrue(provider.canConnect(info, true));
        assertFalse(provider.getServerVersion(info).isBlank());
        assertFalse(provider.databaseExists(info));
        assertThrows(IllegalArgumentException.class, () -> provider.createDatabase(info));
    }
    /** Even a transient file creation would produce a directory event. */
    @Test
    void neverCreatesFilesDuringChecks(@TempDir Path folder) throws Exception {
        var provider = SqlProviders.sqlite();
        var info = new DbConnectionInfo();
        Path file = folder.resolve("δοκιμή #1.db");
        try (var watcher = folder.getFileSystem().newWatchService()) {
            folder.register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
            for (String name : new String[]{file.toString(), file.toUri().toASCIIString(), file + "?open_mode=6"}) {
                info.setConnectionString("Database=" + name);
                assertFalse(provider.canConnect(info));
                assertThrows(SQLException.class, () -> provider.ensureConnection(info));
                assertThrows(SQLException.class, () -> provider.getServerVersion(info));
                assertFalse(Files.exists(file));
            }
            assertNull(watcher.poll());
        }
    }

    //  ● Database management
    /** Resolves all application placeholders at runtime and preserves existing file contents. */
    @Test
    void createsDatabaseOnce(@TempDir Path folder) throws Exception {
        try {
            SysConfig.setAppFolderPath(folder);
            var info = new DbConnectionInfo();
            info.setConnectionString("Database=[Data]/nested/βάση #1.db;busy_timeout=500");
            var provider = info.getSqlProvider();
            var settings = info.jdbcConnectionSettings();
            assertTrue(provider.canCreateDatabases());
            assertFalse(provider.databaseExists(info));
            assertTrue(provider.createDatabase(info));
            assertTrue(provider.databaseExists(settings));
            try (var connection = provider.openConnection(info); var command = connection.createStatement()) {
                command.executeUpdate("create table sample (id integer)");
                command.executeUpdate("insert into sample values (7)");
                assertEquals(connection.getMetaData().getDatabaseProductVersion(), provider.getServerVersion(info));
            }
            assertFalse(provider.createDatabase(settings));
            assertTrue(provider.canConnect(settings));
            info.setConnectionString("Database=[AppPath]/nested/βάση #1.db;open_mode=1");
            provider.ensureConnection(info);
            assertThrows(IllegalArgumentException.class, () -> provider.createDatabase(info));
            try (var connection = provider.openConnection(info); var command = connection.createStatement();
                 var rows = command.executeQuery("select id from sample")) {
                assertTrue(rows.next());
                assertEquals(7, rows.getInt(1));
            }
            info.setConnectionString("Database=[BackUp]/copy.db");
            var cached = info.jdbcConnectionSettings();
            assertTrue(provider.createDatabase(info));
            assertTrue(Files.exists(folder.resolve("BackUp/copy.db")));
            SysConfig.setAppFolderPath(folder.resolve("other"));
            assertFalse(provider.databaseExists(info));
            assertSame(cached, info.jdbcConnectionSettings());
            assertEquals("jdbc:sqlite:[BackUp]/copy.db", cached.url());
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
    /** File management excludes temporary databases, SQLite URIs and non-creating modes. */
    @Test
    void rejectsNonCreatingSettings(@TempDir Path folder) throws SQLException {
        var provider = SqlProviders.sqlite();
        var info = new DbConnectionInfo();
        Path file = folder.resolve("missing.db");
        for (String input : new String[]{"", "Database=" + file.toUri(), "Database=" + file + ";open_mode=2"}) {
            info.setConnectionString(input);
            assertFalse(provider.databaseExists(info));
            assertThrows(IllegalArgumentException.class, () -> provider.createDatabase(info));
            assertFalse(Files.exists(file));
        }
    }
}
