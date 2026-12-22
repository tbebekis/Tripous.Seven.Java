/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.TripousRuntimeException;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Oracle syntax, JDBC mappings and optional tests using a disposable schema. */
class SqlProviderOracleTest {
    private final SqlProviderOracle provider = SqlProviders.oracle();

    //  ● Private methods
    /** Simulates the type attributes returned by the Oracle Thin driver for a NUMBER. */
    private Class<?> numberType(int precision, int scale) throws SQLException {
        var metadata = (ResultSetMetaData) Proxy.newProxyInstance(ResultSetMetaData.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getColumnTypeName" -> "NUMBER";
                    case "getPrecision" -> precision;
                    case "getScale" -> scale;
                    default -> throw new AssertionError(method);
                });
        return provider.resultColumnType(metadata, 1);
    }

    //  ● SQL and settings
    /** Verifies runtime options and the absence of database creation support. */
    @Test
    void settings() {
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Oracle);
        info.setConnectionString("Data Source=127.0.0.1:1521/FREEPDB1;User Id=tripous_test");
        assertSame(provider, info.getSqlProvider());
        var settings = info.jdbcConnectionSettings();
        assertEquals("jdbc:oracle:thin:@//127.0.0.1:1521/FREEPDB1", settings.url());
        assertEquals("true", provider.normalizeConnectionString(settings).properties().getProperty("oracle.jdbc.J2EE13Compliant"));
        assertNull(settings.properties().getProperty("oracle.jdbc.J2EE13Compliant"));
        assertFalse(provider.canCreateDatabases());
        assertThrows(UnsupportedOperationException.class, () -> provider.createDatabase(info));
        assertThrows(IllegalArgumentException.class, () -> provider.normalizeConnectionString(
                new JdbcConnectionSettings("jdbc:sqlite:test", new Properties())));
    }
    /** Verifies portable declarations and sequence name validation before any connection. */
    @Test
    void expressions() {
        assertEquals("varchar2(20), nvarchar2(30), number(19,0), blob, clob, nclob",
                provider.replaceDataTypePlaceholders("@VARCHAR(20), @NVARCHAR(30), @INT64, @BLOB, @BLOB_TEXT, @NBLOB_TEXT"));
        assertEquals("SELECT \"G_CUSTOMER\".NEXTVAL FROM DUAL", provider.nextIdByGeneratorSql("G_Customer"));
        assertThrows(IllegalArgumentException.class, () -> provider.nextIdByGeneratorSql("bad.name"));
        var settings = new JdbcConnectionSettings("jdbc:oracle:thin:@test", new Properties());
        assertThrows(ArithmeticException.class, () -> provider.setGeneratorTo(settings, "G_Test", Long.MAX_VALUE));
    }
    /** Checks Oracle MODIFY syntax and the separation of type, nullability and default changes. */
    @Test
    void alterations() {
        assertEquals(AlterTableType.all(), provider.supportedAlterTableTypes());
        assertEquals("ALTER TABLE \"ITEMS\" ADD code nvarchar2(12)",
                provider.addColumnSql("Items", "code @NVARCHAR(12)"));
        assertEquals("ALTER TABLE \"ITEMS\" MODIFY (\"CODE\" nvarchar2(40))",
                provider.setColumnLengthSql("Items", "Code", "@NVARCHAR(40)", "@NOT_NULL", "'unused'"));
        assertEquals("ALTER TABLE \"ITEMS\" MODIFY (\"CODE\" NOT NULL)",
                provider.setNotNullSql("Items", "Code", null));
        assertEquals("ALTER TABLE \"ITEMS\" MODIFY (\"CODE\" NULL)",
                provider.dropNotNullSql("Items", "Code", null));
        assertEquals("ALTER TABLE \"ITEMS\" MODIFY (\"CODE\" DEFAULT '@BOOL')",
                provider.setColumnDefaultSql("Items", "Code", "'@BOOL'"));
        assertEquals("ALTER TABLE \"ITEMS\" MODIFY (\"CODE\" DEFAULT NULL)",
                provider.dropColumnDefaultSql("Items", "Code"));
        assertEquals("ALTER TABLE \"ITEMS\" DROP COLUMN \"CODE\"", provider.dropColumnSql("Items", "Code"));
        assertEquals("DROP INDEX \"IX_ITEMS\"", provider.dropIndexSql("Items", "ix_items"));
        assertThrows(IllegalArgumentException.class, () -> provider.setColumnDefaultSql("Items", "Code", " "));
        assertThrows(IllegalArgumentException.class, () -> provider.setColumnLengthSql("Items", "Code", null, "", ""));
    }
    /** Keeps unbounded, scaled and oversized numbers as decimals. */
    @Test
    void numberBoundaries() throws SQLException {
        assertEquals(Integer.class, numberType(1, 0));
        assertEquals(Integer.class, numberType(9, 0));
        assertEquals(Long.class, numberType(10, 0));
        assertEquals(Long.class, numberType(19, 0));
        assertEquals(BigDecimal.class, numberType(20, 0));
        assertEquals(BigDecimal.class, numberType(0, -127));
        assertEquals(BigDecimal.class, numberType(0, 0));
        assertEquals(BigDecimal.class, numberType(9, 2));
        assertEquals(BigDecimal.class, numberType(9, -2));
    }

    //  ● Integration
    /** Creates uniquely named objects only in an explicitly supplied test schema. */
    @Test
    void disposableSchema() throws SQLException {
        String source = System.getenv("TRIPOUS_TEST_ORACLE_SCHEMA_CONNECTION_STRING");
        assumeTrue(source != null && !source.isBlank(), "No disposable Oracle schema configured.");
        var info = new DbConnectionInfo();
        info.setDbServerType(DbServerType.Oracle);
        info.setConnectionString(source);
        var store = new SqlStore(info);
        assertNotNull(store.getServerDateTime());
        DbSchemaTest.verifyCatalog(info, store);
        AlterTableTest.verifyServer(info, store);
        SchemaExecutorTest.verifyServer(info, store);
        SystemSchemaTest.verifyServer(info, store);
        assertEquals(6, store.integerResult("SELECT :n + :N FROM DUAL", -1, new SqlParams().add("n", 3)));
        String table = "Tp" + UUID.randomUUID().toString().substring(0, 8);
        store.createTable("CREATE TABLE " + table + " (Id @INT64 @PRIMARY_KEY, Qty NUMBER(9,0), "
                + "Amount NUMBER(18,2), Stamp DATE, Created TIMESTAMP, Payload @BLOB, Notes @BLOB_TEXT, "
                + "Details @NBLOB_TEXT, Code RAW(10), Legacy LONG)");
        try {
            assertTrue(store.tableExists(table));
            assertEquals(955, assertThrows(SQLException.class, () -> provider.createGenerator(info, table)).getErrorCode());
            verifyGenerators(info, store, table);
            verifyValues(store, table);
        } finally {
            store.execSql("DROP TABLE " + table + " PURGE");
        }
    }
    /** Tests restart, idempotent creation and nontransactional allocation. */
    private void verifyGenerators(DbConnectionInfo info, SqlStore store, String table) throws SQLException {
        String name = "G_" + table;
        provider.setTableGeneratorTo(info, table, 99);
        assertFalse(provider.generatorExists(info, name));
        provider.createGenerator(info, name);
        try {
            assertTrue(provider.generatorExists(info, name));
            provider.setGeneratorTo(info, name, 40);
            provider.createGenerator(info, name);
            try (var context = store.beginTransactionContext()) {
                assertEquals(41, store.nextIdByGenerator(context, name));
                context.rollback();
            }
            try (var context = store.beginTransactionContext()) {
                assertEquals(42, store.nextId(context, table));
            }
            provider.setTableGeneratorTo(info, table, 4000000000L);
            try (var context = store.beginTransactionContext()) {
                long id = store.nextId(context, table);
                assertEquals(4000000001L, id);
                store.execSql(context, "INSERT INTO " + table + " (Id, Qty) VALUES (:id, 7)", new SqlParams().add("id", id));
                assertEquals(7, provider.selectIncrementLocked(store, context, table, "Id", id, "Qty").get("Qty"));
                assertEquals(8, store.integerResult(context, "SELECT Qty FROM " + table, -1));
                context.rollback();
            }
            assertEquals(0, store.integerResult("SELECT COUNT(*) FROM " + table, -1));
        } finally {
            store.execSql("DROP SEQUENCE " + provider.quoteName(name));
        }
    }
    /** Checks declared types, DATE time preservation and materialization after closing JDBC resources. */
    private void verifyValues(SqlStore store, String table) throws SQLException {
        String view = "V_" + table;
        store.execSql("CREATE VIEW " + view + " AS SELECT Id FROM " + table);
        try (var context = store.beginTransactionContext()) {
            assertTrue(store.viewExists(context, view));
            assertFalse(store.tableExists(context, view));
        } finally {
            store.execSql("DROP VIEW " + view);
        }
        String sql = "SELECT * FROM " + table;
        try (var empty = store.select(sql)) {
            assertEquals(Long.class, empty.findColumn("Id").type());
            assertEquals(Integer.class, empty.findColumn("Qty").type());
            assertEquals(LocalDateTime.class, empty.findColumn("Stamp").type());
            assertEquals(BigDecimal.class, empty.findColumn("Amount").type());
        }
        byte[] bytes = {0, 1, -1};
        store.execSql("INSERT INTO " + table + " VALUES (1, 7, 12.34, "
                + "TO_DATE('2026-02-01 12:30:25','YYYY-MM-DD HH24:MI:SS'), TIMESTAMP '2026-02-01 12:30:25.123', "
                + ":bin, :txt, :txt, :bin, :txt)", new SqlParams().add("bin", bytes).add("txt", "Καλημέρα"));
        try (var tbl = store.select(sql)) {
            var row = tbl.rows().getFirst();
            assertEquals(1L, row.get("Id"));
            assertEquals(7, row.get("Qty"));
            assertEquals(new BigDecimal("12.34"), row.get("Amount"));
            assertEquals(LocalDateTime.of(2026, 2, 1, 12, 30, 25), row.get("Stamp"));
            assertEquals(LocalDateTime.of(2026, 2, 1, 12, 30, 25, 123000000), row.get("Created"));
            assertArrayEquals(bytes, (byte[]) row.get("Payload"));
            assertArrayEquals(bytes, (byte[]) row.get("Code"));
            assertEquals("Καλημέρα", row.get("Notes"));
            assertEquals("Καλημέρα", row.get("Details"));
            assertEquals("Καλημέρα", row.get("Legacy"));
        }
        String large = "Αθήνα".repeat(9000);
        assertEquals("Καλημέρα", store.stringResult("SELECT Details FROM " + table + " WHERE Id = 1"));
        store.execSql("INSERT INTO " + table + " (Id, Notes) VALUES (2, :txt)", new SqlParams().add("txt", large));
        assertEquals(large, store.stringResult("SELECT Notes FROM " + table + " WHERE Id = 2"));
        try (var tbl = store.select(provider.applyRowLimit("SELECT * FROM " + table + " ORDER BY Id DESC", 1))) {
            assertEquals(1, tbl.rowCount());
            var row = tbl.rows().getFirst();
            assertEquals(large, row.get("Notes"));
            assertNull(row.get("Qty"));
            assertNull(row.get("Stamp"));
            assertNull(row.get("Payload"));
        }
        try (var tbl = store.select("SELECT CAST(1.5 AS BINARY_FLOAT) AS F, CAST(2.5 AS BINARY_DOUBLE) AS D, "
                + "CAST(9223372036854775808 AS NUMBER(20,0)) AS WideNumber FROM DUAL")) {
            var row = tbl.rows().getFirst();
            assertEquals(1.5d, row.get("F"));
            assertEquals(2.5d, row.get("D"));
            assertEquals(new BigDecimal("9223372036854775808"), row.get("WideNumber"));
        }
        var error = assertThrows(TripousRuntimeException.class, () -> store.select(
                "SELECT CAST(9223372036854775808 AS NUMBER(19,0)) AS TooBig FROM DUAL"));
        assertInstanceOf(ArithmeticException.class, error.getCause());
    }
}
