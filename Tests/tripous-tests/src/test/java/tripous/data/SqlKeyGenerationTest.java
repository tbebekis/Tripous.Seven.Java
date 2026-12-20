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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Checks provider key strategies and SQLite generation on caller-owned transactions. */
class SqlKeyGenerationTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlStore store = new SqlStore(info);
    private final SqlProvider provider = info.getSqlProvider();

    //  ● Private methods
    /** Lists the capability combinations shared with Tripous for C#. */
    private static Stream<Arguments> strategies() {
        return Stream.of(
                Arguments.of(SqlProviders.sqlite(), OidMode.AutoInc, false, true),
                Arguments.of(new SqlProviderMsSql(), OidMode.AutoInc, false, true),
                Arguments.of(new SqlProviderMySql(), OidMode.AutoInc, false, true),
                Arguments.of(new SqlProviderPostgreSql(), OidMode.AutoInc, true, true),
                Arguments.of(new SqlProviderFirebird(), OidMode.AutoInc, true, true),
                Arguments.of(new SqlProviderOracle(), OidMode.Generator, true, false));
    }
    /** Inserts a single name using the portable store API. */
    private long insert(SqlTransactionContext context, String name) throws SQLException {
        return store.insertAndGetId(context, "INSERT INTO Items (Name) VALUES (:Name)",
                new SqlParams().add("Name", name), "Items", "Id");
    }

    //  ● Provider capabilities
    /** Named sequence support does not determine the selected key strategy. */
    @ParameterizedTest
    @MethodSource("strategies")
    void reportsProviderStrategy(SqlProvider dialect, OidMode mode, boolean generators, boolean autoInc) {
        assertEquals(mode, dialect.oidMode());
        assertEquals(generators, dialect.supportsGenerators());
        assertEquals(autoInc, dialect.supportsAutoIncFields());
    }
    /** SQLite has no independent named generators. */
    @Test
    void rejectsUnsupportedGenerators() throws SQLException {
        info.setConnectionString("Database=:memory:");
        assertEquals(OidMode.AutoInc, store.oidMode());
        assertThrows(UnsupportedOperationException.class, () -> provider.generatorExists(info, "G_Items"));
        assertThrows(UnsupportedOperationException.class, () -> provider.createGenerator(info, "G_Items"));
        assertThrows(UnsupportedOperationException.class, () -> provider.setGeneratorTo(info, "G_Items", 42));
        try (var context = store.beginTransactionContext()) {
            assertThrows(UnsupportedOperationException.class, () -> store.nextId(context, "Items"));
            assertThrows(UnsupportedOperationException.class, () -> store.nextIdByGenerator(context, "G_Items"));
            assertThrows(IllegalArgumentException.class, () -> store.nextId(context, " "));
            assertThrows(IllegalArgumentException.class, () -> store.lastId(context, ""));
        }
    }

    //  ● Generated identifiers
    /** Consecutive inserts share one connection and rollback undoes all writes. */
    @Test
    void readsLastIdOnTheInsertingConnection(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("keys.db"));
        store.createTable("CREATE TABLE Items (Id @INT64 @AUTO_INC @PRIMARY_KEY, Name TEXT UNIQUE)");
        try (var context = store.beginTransactionContext()) {
            assertEquals(1L, insert(context, "first"));
            assertEquals(2L, insert(context, "second"));
            assertEquals(2L, store.lastId(context, "Items"));
            try (var other = store.beginTransactionContext()) {
                assertEquals(0L, store.lastId(other, "Items"));
            }
            assertTrue(context.isActive());
            context.rollback();
        }
        assertEquals(0, store.integerResult("SELECT COUNT(*) FROM Items", -1));
    }
    /** An ignored insert must not return the preceding row's ID. */
    @Test
    void rejectsStaleKeyAfterIgnoredInsert() throws SQLException {
        info.setConnectionString("Database=:memory:");
        try (var context = store.beginTransactionContext()) {
            store.createTable(context, "CREATE TABLE Items (Id INTEGER @PRIMARY_KEY, Name TEXT UNIQUE)");
            assertEquals(1L, insert(context, "one"));
            var params = new SqlParams().add("Name", "one");
            assertThrows(IllegalStateException.class, () -> store.insertAndGetId(context,
                    "INSERT OR IGNORE INTO Items (Name) VALUES (:Name)", params, "Items", "Id"));
            assertEquals(1L, store.lastId(context, "Items"));
            assertEquals(2L, insert(context, "two"));
            context.commit();
        }
    }

    //  ● SQLite counter administration
    /** Neither an ordinary ROWID key nor a new AUTOINCREMENT table has a stored counter. */
    @Test
    void requiresAnExistingCounter(@TempDir Path folder) throws SQLException {
        Path path = folder.resolve("counter.db");
        info.setConnectionString("Database=" + path);
        assertThrows(SQLException.class, () -> provider.setTableGeneratorTo(info, "Items", 7));
        assertFalse(Files.exists(path));
        store.createTable("CREATE TABLE Items (Id INTEGER @AUTO_INC @PRIMARY_KEY, Name TEXT)");
        store.execSql("INSERT INTO Items DEFAULT VALUES");
        assertThrows(IllegalStateException.class, () -> provider.setTableGeneratorTo(info, "Items", 7));
        store.createTable("CREATE TABLE Other (Id INTEGER PRIMARY KEY AUTOINCREMENT)");
        assertThrows(IllegalStateException.class, () -> provider.setTableGeneratorTo(info, "Other", 7));
        assertThrows(IllegalStateException.class, () -> provider.setTableGeneratorTo(info, "Items", 7));
        assertThrows(IllegalArgumentException.class, () -> provider.setTableGeneratorTo(info, "Other", -1));
        assertThrows(IllegalArgumentException.class, () -> provider.setTableGeneratorTo(info, " ", 0));
        assertEquals(0, store.integerResult("SELECT COUNT(*) FROM sqlite_sequence", -1));
    }
    /** Counter updates bind the table name and preserve IDs larger than an int. */
    @Test
    void reseedsNativeCounterWithLongValue(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("identity.db"));
        String name = "Order's Lines";
        String table = provider.quoteName(name);
        store.createTable("CREATE TABLE " + table + " (Id INTEGER PRIMARY KEY AUTOINCREMENT)");
        String sql = "INSERT INTO " + table + " DEFAULT VALUES";
        store.execSql(sql);
        provider.setTableGeneratorTo(info.jdbcConnectionSettings(), "order's lines", 2147483648L);
        try (var context = store.beginTransactionContext()) {
            assertEquals(2147483649L, store.insertAndGetId(context, sql, new SqlParams(), name, "Id"));
            assertEquals(2147483649L, store.lastId(context, name));
            context.commit();
        }
        provider.setTableGeneratorTo(info, name, 0);
        store.execSql(sql);
        assertEquals(2147483650L, store.int64Result("SELECT MAX(Id) FROM " + table, -1));
    }
}
