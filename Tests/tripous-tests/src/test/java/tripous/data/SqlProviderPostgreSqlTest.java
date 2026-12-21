/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** PostgreSQL behavior with optional execution against a disposable database. */
class SqlProviderPostgreSqlTest {
    private final SqlProviderPostgreSql provider = SqlProviders.postgreSql();

    /** Decodes database names without retaining URL options or modifying cached settings. */
    @Test
    void databaseNames() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.PostgreSql);
        info.setConnectionString("Host=localhost;Database=Έλεγχος + A/B");
        assertEquals("Έλεγχος + A/B", provider.getDatabaseName(info));
        assertEquals("sales", provider.getDatabaseName(new JdbcConnectionSettings("jdbc:postgresql:sales?ssl=true", new Properties())));
        assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(
                new JdbcConnectionSettings("jdbc:sqlite:test", new Properties())));
    }
    /** Checks portable DDL and prevents injection through identifiers. */
    @Test
    void expressions() {
        assertTrue(provider.canCreateDatabases());
        assertEquals("double precision, bytea, varchar(20)",
                provider.replaceDataTypePlaceholders("@FLOAT, @BLOB, @NVARCHAR(20)"));
        assertEquals("SELECT pg_catalog.nextval('G_Customer')", provider.nextIdByGeneratorSql("G_Customer"));
        assertThrows(IllegalArgumentException.class, () -> provider.nextIdByGeneratorSql("bad'name"));
        assertThrows(UnsupportedOperationException.class, () -> provider.lastIdSql("Customer"));
    }
    /** Preserves quoted catalog spelling and expands only the type declaration. */
    @Test
    void alterations() {
        assertEquals(AlterTableType.all(), provider.supportedAlterTableTypes());
        assertEquals("ALTER TABLE \"Order Lines\" ADD COLUMN note varchar(25) DEFAULT '@BOOL'",
                provider.addColumnSql("Order Lines", "note @NVARCHAR(25) DEFAULT '@BOOL'"));
        assertEquals("ALTER TABLE \"T\" RENAME COLUMN \"A\" TO \"B\"", provider.renameColumnSql("T", "A", "B"));
        assertEquals("ALTER TABLE \"T\" DROP \"B\"", provider.dropColumnSql("T", "B"));
        assertEquals("DROP INDEX \"Order Index\"", provider.dropIndexSql("T", "Order Index"));
    }
    /** Creates a new database only on explicit opt-in. The caller owns the disposable server. */
    @Test
    void disposableDatabase() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_POSTGRESQL_NEW_DATABASE_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No disposable PostgreSQL database configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.PostgreSql);
        info.setConnectionString(source);
        var settings = info.jdbcConnectionSettings();
        assertTrue(provider.createDatabase(info), "The test requires a new database.");
        assertSame(settings, info.jdbcConnectionSettings());
        assertFalse(provider.createDatabase(info));
        assertTrue(provider.databaseExists(info));
        var store = new SqlStore(info);
        assertNotNull(store.getServerDateTime());
        DbSchemaTest.verifyCatalog(info, store);
        AlterTableTest.verifyServer(info, store);
        SchemaExecutorTest.verifyServer(info, store);
        SystemSchemaTest.verifyServer(info, store);
        store.createTable("CREATE TABLE Customer (Id @INT64 @AUTO_INC @NOT_NULL @PRIMARY_KEY, Counter integer)");
        assertTrue(store.tableExists("Customer"));
        assertThrows(IllegalStateException.class, () -> provider.createGenerator(info, "Customer"));
        assertThrows(IllegalArgumentException.class, () -> provider.createGenerator(info, "a".repeat(80)));
        provider.createGenerator(info, "G_Customer");
        provider.createGenerator(info, "G_Customer");
        assertTrue(provider.generatorExists(info, "G_Customer"));
        provider.setGeneratorTo(info, "G_Customer", 20);
        provider.setTableGeneratorTo(info, "Customer", 4000000000L);
        try (var context = store.beginTransactionContext()) {
            assertEquals(21, store.nextIdByGenerator(context, "G_Customer"));
            long id = store.insertAndGetId(context, "INSERT INTO Customer(Counter) VALUES (:n); -- end",
                    new SqlParams().add("n", 7), "Customer", "Id");
            assertEquals(4000000001L, id);
            store.execSql(context, "CREATE VIEW CustomerList AS SELECT * FROM Customer");
            assertTrue(store.viewExists(context, "CustomerList"));
            assertFalse(store.tableExists(context, "CustomerList"));
            assertEquals(7, provider.selectIncrementLocked(store, context, "Customer", "Id", id, "Counter").get("Counter"));
            assertEquals(8, store.selectResult(context, "SELECT Counter FROM Customer", null));
            context.rollback();
        }
        assertEquals(0L, store.selectResult("SELECT count(*) FROM Customer"));
        provider.createGenerator(info, "G_Other");
        provider.setTableGeneratorTo(info, "Other", 40);
        try (var context = store.beginTransactionContext()) {
            assertEquals(41, store.nextId(context, "Other"));
        }
        assertThrows(IllegalStateException.class, () -> provider.setTableGeneratorTo(info, "Missing", 1));
    }
}
