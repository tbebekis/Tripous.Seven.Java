/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Firebird SQL and optional tests against a new disposable database. */
class SqlProviderFirebirdTest {
    private final SqlProviderFirebird provider = SqlProviders.firebird();

    //  ● SQL and settings
    /** Preserves the database component and prevents implicit creation during a probe. */
    @Test
    void databaseNames() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Firebird);
        assertSame(provider, info.getSqlProvider());
        for (String name : new String[]{"employee", "/srv/data/Test A.fdb", "C:\\Data\\Demo.fdb"}) {
            info.setConnectionString("Server=localhost;Database=" + name + ";createDatabaseIfNotExist=true");
            assertEquals(name, provider.getDatabaseName(info));
            var original = info.jdbcConnectionSettings();
            var normalized = provider.normalizeConnectionString(original);
            assertEquals("false", normalized.properties().getProperty("createDatabaseIfNotExist"));
            assertEquals("true", original.properties().getProperty("createDatabaseIfNotExist"));
        }
        assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(
                new JdbcConnectionSettings("jdbc:sqlite:test", new Properties())));
    }
    /** Verifies regular identifier spelling, type tokens and generator SQL. */
    @Test
    void expressions() {
        assertTrue(provider.canCreateDatabases());
        assertEquals("\"CUSTOMER\"", provider.quoteName("Customer"));
        assertEquals("double precision, smallint, blob sub_type text, blob sub_type text",
                provider.replaceDataTypePlaceholders("@FLOAT, @BOOL, @BLOB_TEXT, @NBLOB_TEXT"));
        assertEquals("", provider.nullSql());
        assertEquals("SELECT GEN_ID(G_Customer, 1) FROM RDB$DATABASE", provider.nextIdByGeneratorSql("G_Customer"));
        assertThrows(IllegalArgumentException.class, () -> provider.nextIdByGeneratorSql("x); --"));
        assertThrows(IllegalArgumentException.class, () -> provider.quoteName("a.b"));
        assertThrows(UnsupportedOperationException.class, () -> provider.lastIdSql("Customer"));
    }

    /** Checks catalog casing, ADD syntax, character set placement and column renaming. */
    @Test
    void alterations() {
        assertEquals(AlterTableType.all(), provider.supportedAlterTableTypes());
        assertEquals("ALTER TABLE \"ITEMS\" ADD Notes varchar(25) CHARACTER SET UTF8",
                provider.addColumnSql("Items", "Notes @NVARCHAR(25) @NULL"));
        assertEquals("ALTER TABLE \"ITEMS\" ALTER COLUMN \"NOTES\" TO \"CODE\"",
                provider.renameColumnSql("Items", "Notes", "Code"));
        assertEquals("ALTER TABLE \"ITEMS\" DROP \"CODE\"", provider.dropColumnSql("Items", "Code"));
        assertEquals("DROP INDEX \"IX_ITEMS\"", provider.dropIndexSql("Items", "ix_items"));
        assertThrows(IllegalArgumentException.class, () -> provider.addColumnSql("Items", " "));
    }

    //  ● Integration
    /** Requires a fresh database path on a disposable Firebird 4 or later server. */
    @Test
    void disposableDatabase() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_FIREBIRD_NEW_DATABASE_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No disposable Firebird database configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Firebird);
        info.setConnectionString(source);
        var settings = info.jdbcConnectionSettings();
        assertFalse(provider.databaseExists(info));
        assertTrue(provider.createDatabase(info));
        assertSame(settings, info.jdbcConnectionSettings());
        assertTrue(provider.databaseExists(info));
        var store = new SqlStore(info);
        assertNotNull(store.getServerDateTime());
        DbSchemaTest.verifyCatalog(info, store);
        AlterTableTest.verifyServer(info, store);
        SchemaExecutorTest.verifyServer(info, store);
        SystemSchemaTest.verifyServer(info, store);
        assertEquals(32768, store.selectResult("SELECT MON$PAGE_SIZE FROM MON$DATABASE"));
        assertEquals(1, ((Number) store.selectResult("SELECT MON$FORCED_WRITES FROM MON$DATABASE")).intValue());
        store.createTable("CREATE TABLE Customer (Id @INT64 @AUTO_INC @NOT_NULL @PRIMARY_KEY, Qty integer)");
        assertFalse(provider.createDatabase(info));
        assertTrue(store.tableExists("Customer"));
        store.execSql("CREATE VIEW CustomerList AS SELECT * FROM Customer");
        verifyGenerators(info, store);
        verifyValues(store);
    }
    /** Checks named generators, identity restart, returning keys and transactional row locking. */
    private void verifyGenerators(DbConnectionInfo info, SqlStore store) throws SQLException {
        assertFalse(provider.generatorExists(info, "G_Other"));
        provider.createGenerator(info, "G_Other");
        provider.setGeneratorTo(info, "G_Other", 20);
        provider.createGenerator(info, "G_Other");
        assertTrue(provider.generatorExists(info, "G_Other"));
        try (var context = store.beginTransactionContext()) {
            assertEquals(21, store.nextId(context, "Other"));
        }
        provider.setTableGeneratorTo(info, "Other", 40);
        assertThrows(ArithmeticException.class, () -> provider.setTableGeneratorTo(info, "Customer", Long.MAX_VALUE));
        provider.setTableGeneratorTo(info, "Customer", 4000000000L);
        try (var context = store.beginTransactionContext()) {
            assertTrue(store.viewExists(context, "CustomerList"));
            assertFalse(store.tableExists(context, "CustomerList"));
            assertEquals(41, store.nextId(context, "Other"));
            long id = store.insertAndGetId(context, "INSERT INTO Customer(Qty) VALUES (:n); -- end",
                    new SqlParams().add("n", 7), "Customer", "Id");
            assertEquals(4000000001L, id);
            assertEquals(7, provider.selectIncrementLocked(store, context, "Customer", "Id", id, "Qty").get("Qty"));
            assertEquals(8, store.selectResult(context, "SELECT Qty FROM Customer", null));
            context.rollback();
        }
        assertNull(store.selectResult("SELECT Qty FROM Customer"));
    }
    /** Reads values after the JDBC result set and its connection have closed. */
    private void verifyValues(SqlStore store) throws SQLException {
        store.createTable("CREATE TABLE SampleData (Notes @NBLOB_TEXT, Payload @BLOB, "
                + "Amount @DECIMAL_(12,2), Birthday @DATE, StartTime @DATE_TIME)");
        var bytes = new byte[]{0, 1, -1};
        var day = LocalDate.of(2026, 2, 1);
        var timestamp = day.atTime(12, 30);
        var amount = new BigDecimal("125.40");
        store.execSql("INSERT INTO SampleData VALUES (:a,:b,:c,:d,:e)", new SqlParams()
                .add("a", "Καλημέρα").add("b", bytes).add("c", amount).add("d", day).add("e", timestamp));
        try (var tbl = store.select(provider.applyRowLimit("SELECT * FROM SampleData", 1))) {
            var row = tbl.rows().getFirst();
            assertEquals("Καλημέρα", row.get("Notes"));
            assertArrayEquals(bytes, (byte[]) row.get("Payload"));
            assertEquals(amount, row.get("Amount"));
            assertEquals(day, row.get("Birthday"));
            assertEquals(timestamp, row.get("StartTime"));
        }
    }
}
