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
import java.time.LocalDateTime;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** SQL Server provider tests, with optional execution against a fresh database. */
class SqlProviderMsSqlTest {
    private final SqlProviderMsSql provider = SqlProviders.msSql();

    //  ● SQL and settings
    /** Preserves the catalog in JDBC properties and rejects file attachments before connecting. */
    @Test
    void settings() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MsSql);
        assertSame(provider, info.getSqlProvider());
        info.setConnectionString("Server=localhost;Initial Catalog=\"Data;2026\";AttachDbFilename=test.mdf");
        assertEquals("Data;2026", provider.getDatabaseName(info));
        assertThrows(IllegalArgumentException.class, () -> provider.createDatabase(info));
        assertThrows(IllegalArgumentException.class, () -> provider.createDatabase(
                new JdbcConnectionSettings("jdbc:sqlserver://localhost", new Properties())));
        assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(
                new JdbcConnectionSettings("jdbc:mysql://localhost/test", new Properties())));
    }
    /** Verifies the expressions, types and scope-specific identity contract. */
    @Test
    void expressions() {
        assertTrue(provider.canCreateDatabases());
        assertEquals("Microsoft SQL Server", provider.description());
        assertEquals("a + b", provider.concat("a", "b"));
        assertEquals("[a]]b]", provider.quoteName("a]b"));
        assertEquals("datetime, int, varbinary(max), varchar(max), nvarchar(max)",
                provider.replaceDataTypePlaceholders("@DATE_TIME, @BOOL, @BLOB, @BLOB_TEXT, @NBLOB_TEXT"));
        assertThrows(UnsupportedOperationException.class, () -> provider.lastIdSql("Customer"));
        assertThrows(UnsupportedOperationException.class, () -> provider.nextIdByGeneratorSql("G_Customer"));
    }

    /** Verifies Unicode literals, quoted identifiers and required ALTER COLUMN fragments. */
    @Test
    void alterations() {
        assertEquals(AlterTableType.all(), provider.supportedAlterTableTypes());
        assertEquals("EXEC sys.sp_rename N'[Owner''s]]List].[Code]', N'Τιμή''ς', N'COLUMN'",
                provider.renameColumnSql("Owner's]List", "Code", "Τιμή'ς"));
        assertEquals("ALTER TABLE [T] ADD [C] nvarchar(10)", provider.addColumnSql("T", "[C] @NVARCHAR(10)"));
        assertEquals("ALTER TABLE [T] ALTER COLUMN [C] nvarchar(50) not null",
                provider.setColumnLengthSql("T", "C", "@NVARCHAR(50)", "@NOT_NULL", "'unused'"));
        assertEquals("DROP INDEX [I] ON [T]", provider.dropIndexSql("T", "I"));
        assertThrows(IllegalArgumentException.class, () -> provider.setColumnLengthSql("T", "C", "int", "", ""));
        assertThrows(IllegalArgumentException.class, () -> provider.setNotNullSql("T", "C", " "));
        assertThrows(IllegalArgumentException.class, () -> provider.dropColumnDefaultSql("T", " "));
    }

    //  ● Integration
    /** Requires a fresh database name and CREATE DATABASE privileges on a disposable SQL Server. */
    @Test
    void disposableDatabase() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_MSSQL_NEW_DATABASE_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No disposable SQL Server database configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MsSql);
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
        verifyNamedDefault(store);
        store.createTable("CREATE TABLE Customer (Id @INT64 @AUTO_INC @NOT_NULL @PRIMARY_KEY, Qty int)");
        assertFalse(provider.createDatabase(info));
        assertTrue(store.tableExists("Customer"));
        store.execSql("CREATE VIEW CustomerList AS SELECT * FROM Customer");
        store.execSql("CREATE TABLE AuditLog (Id bigint IDENTITY(900,1) PRIMARY KEY, CustomerId bigint)");
        store.execSql("CREATE TRIGGER LogCustomer ON Customer AFTER INSERT AS "
                + "INSERT INTO AuditLog(CustomerId) SELECT Id FROM inserted");
        verifyReseed(info, store);
        verifyBatch(store);
        verifyTypes(store);
        store.createTable("CREATE TABLE [Owner's]]List] (Id int @AUTO_INC @PRIMARY_KEY)");
        provider.setTableGeneratorTo(info, "Owner's]List", 12);
        store.execSql("INSERT INTO [Owner's]]List] DEFAULT VALUES");
        assertEquals(12, store.selectResult("SELECT Id FROM [Owner's]]List]"));
    }
    /** Drops only the intended named default, even with quoted names and a repeated request. */
    private void verifyNamedDefault(SqlStore store) throws SQLException {
        String table = "Owner's]Defaults";
        String column = "Τιμή'ς";
        String quoted = provider.quoteName(table);
        store.execSql("CREATE TABLE " + quoted + " (id int DEFAULT 7, "
                + provider.quoteName(column) + " int NULL CONSTRAINT [DF_Owner's]]Code] DEFAULT 42)");
        try {
            String drop = provider.dropColumnDefaultSql(table, column);
            store.execSql(drop);
            store.execSql(drop);
            store.execSql("INSERT INTO " + quoted + " DEFAULT VALUES");
            assertEquals(7, store.integerResult("SELECT id FROM " + quoted
                    + " WHERE " + provider.quoteName(column) + " IS NULL", -1));
        } finally {
            store.execSql("DROP TABLE " + quoted);
        }
    }
    /** Commits a single insert with a trailing line comment and checks the returned identity. */
    private void insert(SqlStore store, long expected) throws SQLException {
        try (var context = store.beginTransactionContext()) {
            long id = store.insertAndGetId(context, "INSERT INTO Customer(Qty) VALUES (:n); -- end",
                    new SqlParams().add("n", 7), "Customer", "Id");
            assertEquals(expected, id);
            context.commit();
        }
    }
    /** Verifies native DBCC semantics and the independent identity generated by a trigger. */
    private void verifyReseed(DbConnectionInfo info, SqlStore store) throws SQLException {
        provider.setTableGeneratorTo(info, "Customer", 4000000000L);
        insert(store, 4000000000L);
        assertEquals(900L, store.selectResult("SELECT Id FROM AuditLog"));
        provider.setTableGeneratorTo(info, "Customer", 100);
        insert(store, 101);
        store.execSql("DELETE FROM Customer");
        provider.setTableGeneratorTo(info, "Customer", 200);
        insert(store, 201);
        store.execSql("TRUNCATE TABLE Customer");
        provider.setTableGeneratorTo(info, "Customer", 300);
        insert(store, 300);
    }
    /** Tests update counts, multiple results, missing identities and rollback in the caller's context. */
    private void verifyBatch(SqlStore store) throws SQLException {
        try (var context = store.beginTransactionContext()) {
            assertTrue(store.viewExists(context, "CustomerList"));
            assertFalse(store.tableExists(context, "CustomerList"));
            assertEquals(7, provider.selectIncrementLocked(store, context, "Customer", "Id", 300L, "Qty").get("Qty"));
            assertEquals(8, store.executeBatchScalar(context, "SELECT 42; UPDATE Customer SET Qty = Qty; "
                    + "SELECT Qty FROM Customer", new SqlParams()));
            assertEquals(8, store.executeBatchScalar(context, "SET NOCOUNT ON; UPDATE Customer SET Qty = Qty; "
                    + "SELECT Qty FROM Customer; SET NOCOUNT OFF", new SqlParams()));
            assertNull(store.executeBatchScalar(context, "UPDATE Customer SET Qty = 0", new SqlParams()));
            assertThrows(IllegalStateException.class, () -> store.insertAndGetId(context,
                    "INSERT INTO Customer(Qty) SELECT 1 WHERE 1=0", new SqlParams(), "Customer", "Id"));
            context.rollback();
        }
        assertEquals(7, store.selectResult("SELECT Qty FROM Customer"));
    }
    /** Checks driver metadata for empty results and Java values after the connection closes. */
    private void verifyTypes(SqlStore store) throws SQLException {
        store.createTable("CREATE TABLE Samples (Flag bit, Qty tinyint, Amount money, Stamp datetime2, "
                + "Payload @BLOB, Notes @NBLOB_TEXT, VersionTag rowversion)");
        String sql = "SELECT * FROM Samples";
        try (var empty = store.select(sql)) {
            assertEquals(Boolean.class, empty.findColumn("Flag").type());
            assertEquals(Integer.class, empty.findColumn("Qty").type());
            assertEquals(BigDecimal.class, empty.findColumn("Amount").type());
            assertEquals(LocalDateTime.class, empty.findColumn("Stamp").type());
            assertEquals(byte[].class, empty.findColumn("VersionTag").type());
        }
        byte[] bytes = {0, 1, -1};
        store.execSql("INSERT INTO Samples(Flag, Qty, Amount, Stamp, Payload, Notes) "
                + "VALUES (1, 255, 12.34, '2026-02-01T12:30:00', :bin, :txt)",
                new SqlParams().add("bin", bytes).add("txt", "Καλημέρα"));
        try (var tbl = store.select(provider.applyRowLimit(sql, 1))) {
            var row = tbl.rows().getFirst();
            assertEquals(true, row.get("Flag"));
            assertEquals(255, row.get("Qty"));
            assertEquals(new BigDecimal("12.3400"), row.get("Amount"));
            assertEquals(LocalDateTime.of(2026, 2, 1, 12, 30), row.get("Stamp"));
            assertArrayEquals(bytes, (byte[]) row.get("Payload"));
            assertEquals("Καλημέρα", row.get("Notes"));
            assertEquals(8, ((byte[]) row.get("VersionTag")).length);
        }
    }
}
