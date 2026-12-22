/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.sql.SQLException;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** MySQL SQL generation and optional integration checks on a new database. */
class SqlProviderMySqlTest {
    private final SqlProviderMySql provider = SqlProviders.mySql();

    //  ● SQL and settings
    /** Preserves driver options and the cached adapter result during normalization. */
    @Test
    void settings() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MySql);
        assertSame(provider, info.getSqlProvider());
        info.setConnectionString("Server=localhost;Database=Έλεγχος + A;Charset=utf8mb4;createDatabaseIfNotExist=true;sslMode=REQUIRED");
        var settings = info.jdbcConnectionSettings();
        assertEquals("Έλεγχος + A", provider.getDatabaseName(info));
        var props = provider.normalizeConnectionString(settings).properties();
        assertEquals("false", props.getProperty("createDatabaseIfNotExist"));
        assertEquals("false", props.getProperty("tinyInt1isBit"));
        assertEquals("REQUIRED", props.getProperty("sslMode"));
        assertEquals("UTF-8", props.getProperty("characterEncoding"));
        assertEquals("utf8mb4", settings.properties().getProperty("characterEncoding"));
        assertEquals("true", settings.properties().getProperty("createDatabaseIfNotExist"));
        assertNull(settings.properties().getProperty("tinyInt1isBit"));
        assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(
                new JdbcConnectionSettings("jdbc:sqlite:test", new Properties())));
    }
    /** Metadata requires server preparation without changing the caller's normal JDBC options. */
    @Test
    void isolatesSelectSchemaSettings() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MySql);
        info.setConnectionString("Server=localhost;Database=Tripous;useServerPrepStmts=false;"
                + "emulateUnsupportedPstmts=true;sslMode=REQUIRED");
        var original = info.jdbcConnectionSettings();
        var schema = provider.selectSchemaSettings(original);
        assertEquals(original.url(), schema.url());
        assertEquals("true", schema.properties().getProperty("useServerPrepStmts"));
        assertEquals("false", schema.properties().getProperty("emulateUnsupportedPstmts"));
        assertEquals("REQUIRED", schema.properties().getProperty("sslMode"));
        assertSame(original, info.jdbcConnectionSettings());
        assertEquals("false", original.properties().getProperty("useServerPrepStmts"));
        assertEquals("true", original.properties().getProperty("emulateUnsupportedPstmts"));
    }
    /** Verifies portable SQL and rejects invalid counters before connecting. */
    @Test
    void expressions() {
        assertTrue(provider.canCreateDatabases());
        assertEquals("CONCAT(a, b)", provider.concat("a", "b"));
        assertEquals("`a``b`", provider.quoteName("a`b"));
        assertEquals("SELECT LAST_INSERT_ID()", provider.lastIdSql("Customer"));
        assertEquals("double, datetime, tinyint, longblob, longtext, longtext CHARACTER SET utf8mb4",
                provider.replaceDataTypePlaceholders("@FLOAT, @DATE_TIME, @BOOL, @BLOB, @BLOB_TEXT, @NBLOB_TEXT"));
        var settings = new JdbcConnectionSettings("jdbc:mysql://localhost/test", new Properties());
        assertThrows(IllegalArgumentException.class, () -> provider.setTableGeneratorTo(settings, "Customer", -1));
        assertThrows(ArithmeticException.class, () -> provider.setTableGeneratorTo(settings, "Customer", Long.MAX_VALUE));
        assertThrows(UnsupportedOperationException.class, () -> provider.nextIdByGeneratorSql("G_Customer"));
    }

    /** Checks full column definitions, escaped identifiers and named constraint removal. */
    @Test
    void alterations() {
        assertEquals(AlterTableType.all(), provider.supportedAlterTableTypes());
        assertEquals("ALTER TABLE `T` MODIFY COLUMN `C` varchar(40) CHARACTER SET utf8mb4 not null DEFAULT '@BOOL'",
                provider.setColumnLengthSql("T", "C", "@NVARCHAR(40)", "@NOT_NULL", "'@BOOL'"));
        assertEquals("ALTER TABLE `T` MODIFY COLUMN `C` integer NULL",
                provider.dropNotNullSql("T", "C", "integer"));
        assertEquals("ALTER TABLE `T` DROP INDEX `U``1`", provider.dropUniqueConstraintSql("T", "U`1"));
        assertEquals("ALTER TABLE `T` DROP FOREIGN KEY `F`", provider.dropForeignKeySql("T", "F"));
        assertThrows(IllegalArgumentException.class, () -> provider.setNotNullSql("T", "C", " "));
    }

    //  ● Integration
    /** Requires a fresh database name and a user with CREATE privileges on a disposable server. */
    @Test
    void disposableDatabase() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_MYSQL_NEW_DATABASE_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No disposable MySQL database configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.MySql);
        info.setConnectionString(source);
        var settings = info.jdbcConnectionSettings();
        assertFalse(provider.databaseExists(info));
        assertTrue(provider.createDatabase(info));
        assertSame(settings, info.jdbcConnectionSettings());
        assertTrue(provider.databaseExists(info));
        var store = new SqlStore(info);
        assertEquals("utf8mb4", store.selectResult("SELECT @@character_set_database"));
        assertNotNull(store.getServerDateTime());
        DbSchemaTest.verifyCatalog(info, store);
        AlterTableTest.verifyServer(info, store);
        SchemaExecutorTest.verifyServer(info, store);
        SystemSchemaTest.verifyServer(info, store);
        verifyColumnAttributes(store);
        store.createTable("CREATE TABLE Customer (Id @INT64 @AUTO_INC @NOT_NULL @PRIMARY_KEY, Qty integer) ENGINE=InnoDB");
        assertFalse(provider.createDatabase(info));
        assertTrue(store.tableExists("Customer"));
        store.execSql("CREATE VIEW CustomerList AS SELECT * FROM Customer");
        verifyKeys(info, store);
        verifyTypes(info, store);
    }
    /** Confirms that explicitly restated attributes survive each MySQL MODIFY COLUMN operation. */
    private void verifyColumnAttributes(SqlStore store) throws SQLException {
        store.createTable("CREATE TABLE alt_attrs (id INTEGER PRIMARY KEY, code @NVARCHAR(10) NOT NULL DEFAULT 'α')");
        try {
            store.execSql(provider.setColumnLengthSql("alt_attrs", "code", "@NVARCHAR(30)", "@NOT_NULL", "'α'"));
            String definition = "@NVARCHAR(30) DEFAULT 'α'";
            store.execSql(provider.dropNotNullSql("alt_attrs", "code", definition));
            store.execSql("INSERT INTO alt_attrs (id) VALUES (1)");
            store.execSql(provider.setNotNullSql("alt_attrs", "code", definition));
            store.execSql("INSERT INTO alt_attrs (id) VALUES (2)");
            assertEquals(2, store.integerResult("SELECT COUNT(*) FROM alt_attrs WHERE code='α'", -1));
            assertEquals(1, store.integerResult("SELECT COUNT(*) FROM information_schema.columns "
                    + "WHERE table_schema=DATABASE() AND table_name='alt_attrs' AND column_name='code' "
                    + "AND character_maximum_length=30 AND character_set_name='utf8mb4' AND is_nullable='NO'", -1));
        } finally {
            store.execSql("DROP TABLE alt_attrs");
        }
    }
    /** Checks identity restart, connection-local IDs and transactional locking. */
    private void verifyKeys(DbConnectionInfo info, SqlStore store) throws SQLException {
        provider.setTableGeneratorTo(info, "Customer", 4000000000L);
        try (var context = store.beginTransactionContext()) {
            assertTrue(store.viewExists(context, "CustomerList"));
            assertFalse(store.tableExists(context, "CustomerList"));
            long id = store.insertAndGetId(context, "INSERT INTO Customer(Qty) VALUES (:n)",
                    new SqlParams().add("n", 7), "Customer", "Id");
            assertEquals(4000000001L, id);
            assertEquals(7, provider.selectIncrementLocked(store, context, "Customer", "Id", id, "Qty").get("Qty"));
            assertEquals(8, store.selectResult(context, "SELECT Qty FROM Customer", null));
            context.rollback();
        }
        assertNull(store.selectResult("SELECT Qty FROM Customer"));
    }
    /** Checks unsigned metadata before inserting values and tests both TINYINT(1) mappings. */
    private void verifyTypes(DbConnectionInfo info, SqlStore store) throws SQLException {
        store.createTable("CREATE TABLE SampleData (Flag TINYINT(1), U32 INT UNSIGNED, U64 BIGINT UNSIGNED, "
                + "Notes @NBLOB_TEXT, Payload @BLOB)");
        assertThrows(IllegalStateException.class, () -> provider.setTableGeneratorTo(info, "SampleData", 0));
        String sql = "SELECT * FROM SampleData";
        try (var empty = store.select(sql)) {
            assertEquals(Integer.class, empty.findColumn("Flag").type());
            assertEquals(Long.class, empty.findColumn("U32").type());
            assertEquals(BigInteger.class, empty.findColumn("U64").type());
        }
        byte[] bytes = {0, 1, -1};
        store.execSql("INSERT INTO SampleData VALUES (2, 4294967295, 18446744073709551615, :txt, :bin)",
                new SqlParams().add("txt", "Καλημέρα 🌞").add("bin", bytes));
        try (var tbl = store.select(provider.applyRowLimit(sql, 1))) {
            var row = tbl.rows().getFirst();
            assertEquals(2, row.get("Flag"));
            assertEquals(4294967295L, row.get("U32"));
            assertEquals(new BigInteger("18446744073709551615"), row.get("U64"));
            assertEquals("Καλημέρα 🌞", row.get("Notes"));
            assertArrayEquals(bytes, (byte[]) row.get("Payload"));
        }
        var bitInfo = new DbConnectionInfo();
        bitInfo.setDbServerType(DbServerType.MySql);
        bitInfo.setConnectionString(info.connectionString() + ";tinyInt1isBit=true");
        try (var tbl = new SqlStore(bitInfo).select(sql)) {
            assertEquals(Boolean.class, tbl.findColumn("Flag").type());
            assertEquals(true, tbl.rows().getFirst().get("Flag"));
        }
    }
}
