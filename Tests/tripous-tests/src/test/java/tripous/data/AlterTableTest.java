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

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.data.AlterTableType.*;

/** Checks direct alterations, standalone indexes and refreshed database metadata. */
class AlterTableTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlProvider provider = info.getSqlProvider();
    private final SqlStore store = new SqlStore(info);
    private final DbSchema schema = new DbSchema(info);

    //  ● Test database
    /** Creates the only table in a dedicated database so each command can own its connection. */
    private void createTable(Path directory, String ddl) throws SQLException {
        info.setConnectionString(provider.createConnectionString(null, directory.resolve("test.db").toString(), null, null));
        store.createTable(ddl);
        schema.load();
    }
    /** Reads the table again from the real catalog after a change. */
    private DbMetaTable reloadTable() throws SQLException {
        schema.reload();
        assertEquals(1, schema.tables().size());
        return schema.tables().getFirst();
    }

    //  ● Capabilities
    /** Verifies C# codes and fresh, independently mutable flag sets. */
    @Test
    void stableFlags() {
        assertEquals(1, ColumnAddOrDrop.value());
        assertEquals(2, ColumnRename.value());
        assertEquals(4, ColumnLength.value());
        assertEquals(8, ColumnSetOrDropNotNull.value());
        assertEquals(16, ColumnSetOrDropDefault.value());
        assertEquals(32, TableUniqueConstraint.value());
        assertEquals(64, TableForeignKeyConstraint.value());
        assertEquals(127, all().stream().mapToInt(AlterTableType::value).reduce(0, (a, b) -> a | b));
        all().clear();
        none().add(ColumnRename);
        assertEquals(7, all().size());
        assertTrue(none().isEmpty());
    }
    /** Direct nullability changes depend on the SQLite engine version. */
    @Test
    void versionBoundary() {
        var basic = EnumSet.of(ColumnAddOrDrop, ColumnRename);
        assertEquals(basic, SqlProviderSqlite.alterationsForVersion("3.52.9"));
        assertEquals(basic, SqlProviderSqlite.alterationsForVersion("3.9.0"));
        var extended = EnumSet.copyOf(basic);
        extended.add(ColumnSetOrDropNotNull);
        assertEquals(extended, SqlProviderSqlite.alterationsForVersion("3.53.0"));
        assertEquals(extended, SqlProviderSqlite.alterationsForVersion("4.0.0"));
        assertEquals(extended, provider.supportedAlterTableTypes());
        provider.supportedAlterTableTypes().clear();
        assertTrue(provider.supportsAlterTableType());
        assertTrue(provider.supportsAlterTableType(ColumnAddOrDrop, ColumnRename, ColumnSetOrDropNotNull));
        assertFalse(provider.supportsAlterTableType(ColumnRename, TableForeignKeyConstraint));
    }
    /** SQLite never silently rebuilds a table or substitutes an index for a constraint. */
    @Test
    void rejectsUnsupportedChanges() {
        assertThrows(UnsupportedOperationException.class, () -> provider.setColumnLengthSql("T", "C", "TEXT", "", ""));
        assertThrows(UnsupportedOperationException.class, () -> provider.setColumnDefaultSql("T", "C", "0"));
        assertThrows(UnsupportedOperationException.class, () -> provider.dropColumnDefaultSql("T", "C"));
        assertThrows(UnsupportedOperationException.class, () -> provider.addUniqueConstraintSql("T", "C", "U"));
        assertThrows(UnsupportedOperationException.class, () -> provider.dropUniqueConstraintSql("T", "U"));
        assertThrows(UnsupportedOperationException.class, () -> provider.addForeignKeySql("T", "C", "P", "Id", "F"));
        assertThrows(UnsupportedOperationException.class, () -> provider.dropForeignKeySql("T", "F"));
    }
    /** Rejects missing fragments and invalid identifiers before execution. */
    @Test
    void validatesArguments() {
        assertThrows(IllegalArgumentException.class, () -> provider.addColumnSql("T", " "));
        assertThrows(IllegalArgumentException.class, () -> provider.renameColumnSql("T", "C", ""));
        assertThrows(IllegalArgumentException.class, () -> provider.setDefaultBeforeNotNullUpdateSql("T", "C", null, true));
        assertThrows(IllegalArgumentException.class, () -> provider.createIndexSql("T", "I", List.of()));
        assertThrows(IllegalArgumentException.class, () -> provider.createIndexSql("T", "I", List.of("Id", " ")));
    }

    //  ● Shared SQL
    /** All dialects quote the field once and expand only tokens outside the default literal. */
    @Test
    void addsFieldUsingDialectSql() {
        var field = new DataTableDef().addString("Order", 25, true, "'@BOOL'");
        for (var type : DbServerType.values()) {
            var dialect = SqlProviders.getSqlProvider(type);
            String expected = dialect.addColumnSql("Items",
                    dialect.quoteName("Order") + " @NVARCHAR(25) DEFAULT '@BOOL' @NOT_NULL");
            assertEquals(expected, dialect.addColumnSql("Items", field), type.name());
        }
        assertEquals("Order @NVARCHAR(25) DEFAULT '@BOOL' @NOT_NULL", field.getDefText());
    }
    /** Table constraints require separate operations and SQLite also rejects primary keys. */
    @Test
    void checksFieldConstraintsBeforeAddingColumns() {
        for (var type : DbServerType.values()) {
            var dialect = SqlProviders.getSqlProvider(type);
            var field = new DataTableDef().addInteger("Code");
            assertThrows(NullPointerException.class, () -> dialect.addColumnSql("T", (DataFieldDef) null));
            field.setUnique();
            assertThrows(UnsupportedOperationException.class, () -> dialect.addColumnSql("T", field));
            field.setUnique(false).setForeignKey("Parent.Id");
            assertThrows(UnsupportedOperationException.class, () -> dialect.addColumnSql("T", field));
            field.setForeignKey(" ").setIsPrimaryKey(true);
            if (type == DbServerType.Sqlite) {
                assertThrows(UnsupportedOperationException.class, () -> dialect.addColumnSql("T", field));
            } else {
                assertTrue(dialect.addColumnSql("T", field).endsWith(" PRIMARY KEY"));
            }
            field.setIsPrimaryKey(false).setDataType(DataFieldType.String);
            assertThrows(IllegalStateException.class, () -> dialect.addColumnSql("T", field));
            field.setName("Bad Name");
            assertThrows(IllegalArgumentException.class, () -> dialect.addColumnSql("T", field));
        }
    }
    /** Exercises common SQL that SQLite cannot execute without rebuilding a table. */
    @Test
    void generatesSharedAlterations() {
        var dialect = new SqlProvider() {
            /** Uses the standard scanner with double-quoted identifiers. */
            @Override
            public DbServerType serverType() {
                return DbServerType.Sqlite;
            }
            /** Enables every shared SQL builder without registering another provider. */
            @Override
            public EnumSet<AlterTableType> supportedAlterTableTypes() {
                return all();
            }
        };
        assertEquals("ALTER TABLE \"Order Lines\" ALTER COLUMN \"Code\" TYPE varchar(40)",
                dialect.setColumnLengthSql("Order Lines", "Code", "@VARCHAR(40)", "", ""));
        assertEquals("ALTER TABLE \"T\" ALTER COLUMN \"C\" SET DEFAULT 'other'",
                dialect.setColumnDefaultSql("T", "C", "'other'"));
        assertEquals("ALTER TABLE \"T\" ALTER COLUMN \"C\" DROP DEFAULT", dialect.dropColumnDefaultSql("T", "C"));
        assertEquals("ALTER TABLE \"T\" ADD CONSTRAINT \"U\" UNIQUE (\"C\")",
                dialect.addUniqueConstraintSql("T", "C", "U"));
        assertEquals("ALTER TABLE \"T\" DROP CONSTRAINT \"U\"", dialect.dropUniqueConstraintSql("T", "U"));
        assertEquals("ALTER TABLE \"T\" ADD CONSTRAINT \"F\" FOREIGN KEY (\"C\") REFERENCES \"P\" (\"Id\")",
                dialect.addForeignKeySql("T", "C", "P", "Id", "F"));
        assertEquals("ALTER TABLE \"T\" DROP CONSTRAINT \"F\"", dialect.dropForeignKeySql("T", "F"));
    }

    //  ● Disposable server databases
    /** Oracle reports ORA-01407 outside SQLSTATE class 23. Check exact vendor codes there. */
    private static void assertConstraintViolation(SqlProvider provider, SqlStore store, String sql, int oracleCode) {
        var error = assertThrows(SQLException.class, () -> store.execSql(sql));
        if (provider.serverType() == DbServerType.Oracle) {
            assertEquals(oracleCode, error.getErrorCode(), error::getMessage);
            return;
        }
        assertNotNull(error.getSQLState(), error::getMessage);
        assertTrue(error.getSQLState().startsWith("23"), error::getMessage);
    }
    /** Reads the altered child table after the preceding statements have committed. */
    private static DbMetaTable reloadChild(DbSchema schema, String tableName) throws SQLException {
        schema.reload();
        return schema.tables().stream().filter(table -> table.name().equalsIgnoreCase(tableName))
                .findFirst().orElseThrow();
    }
    /** Exercises every alteration category on a newly created disposable server database. */
    static void verifyServer(DbConnectionInfo info, SqlStore store) throws SQLException {
        var provider = info.getSqlProvider();
        var schema = new DbSchema(info);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String parent = "alt_parent" + suffix;
        String table = "alt_child" + suffix;
        boolean oracle = info.dbServerType() == DbServerType.Oracle;
        String cleanup = oracle ? " PURGE" : "";
        store.createTable("CREATE TABLE " + parent + " (id INTEGER NOT NULL PRIMARY KEY)");
        try {
            store.createTable("CREATE TABLE " + table + " (id INTEGER NOT NULL PRIMARY KEY, parent_id INTEGER)");
            try {
                store.execSql("INSERT INTO " + parent + " VALUES (1)");
                store.execSql("INSERT INTO " + table + " VALUES (1, 1)");
                try (var context = store.beginTransactionContext()) {
                    store.execSql(context, provider.addColumnSql(table, "discarded @INT64"));
                    context.rollback();
                }
                if (oracle || info.dbServerType() == DbServerType.MySql) {
                    // Oracle and MySQL commit ALTER TABLE even when the caller later rolls back.
                    assertTrue("discarded".equalsIgnoreCase(reloadChild(schema, table).columns().getLast().name()));
                    store.execSql(provider.dropColumnSql(table, "discarded"));
                }
                assertEquals(2, reloadChild(schema, table).columns().size());
                verifyColumns(provider, store, schema, table);
                verifyConstraints(provider, store, schema, table, parent);
                store.execSql(provider.dropColumnSql(table, "code"));
                assertEquals(2, reloadChild(schema, table).columns().size());
                assertEquals(2, store.integerResult("SELECT COUNT(*) FROM " + table, -1));
            } finally {
                store.execSql("DROP TABLE " + table + cleanup);
            }
        } finally {
            store.execSql("DROP TABLE " + parent + cleanup);
        }
    }
    /** Checks type expansion, null filling, length changes and defaults against stored rows. */
    private static void verifyColumns(SqlProvider provider, SqlStore store, DbSchema schema, String table) throws SQLException {
        var label = new DataTableDef().addString("label_text", 12);
        store.execSql(provider.addColumnSql(table, label));
        assertEquals(12, reloadChild(schema, table).columns().getLast().sizeInChars());
        store.execSql(provider.renameColumnSql(table, "label_text", "code"));
        store.execSql(provider.setColumnLengthSql(table, "code", "@NVARCHAR(40)", "@NULL", ""));
        assertEquals(1, store.execSql(provider.setDefaultBeforeNotNullUpdateSql(table, "code", "'first'", true)));
        store.execSql(provider.setNotNullSql(table, "code", "@NVARCHAR(40)"));
        store.execSql(provider.setColumnDefaultSql(table, "code", "'second'"));
        var col = reloadChild(schema, table).columns().getLast();
        assertTrue(col.name().equalsIgnoreCase("code"));
        assertEquals(40, col.sizeInChars());
        assertFalse(col.isNullable());
        assertTrue(col.defaultValue().contains("second"));
        store.execSql("INSERT INTO " + table + " (id, parent_id) VALUES (2, 1)");
        assertEquals("first", store.selectResult("SELECT code FROM " + table + " WHERE id=1"));
        assertEquals("second", store.selectResult("SELECT code FROM " + table + " WHERE id=2"));
        assertConstraintViolation(provider, store, "UPDATE " + table + " SET code=NULL WHERE id=1", 1407);
    }
    /** Checks enforcement and removal independently of the catalog representation of backing indexes. */
    private static void verifyConstraints(SqlProvider provider, SqlStore store, DbSchema schema,
                                          String table, String parent) throws SQLException {
        String unique = "uq_" + table;
        String foreign = "fk_" + table;
        String indexName = "ix_" + table;
        store.execSql(provider.addUniqueConstraintSql(table, "code", unique));
        store.execSql(provider.addForeignKeySql(table, "parent_id", parent, "id", foreign));
        store.execSql(provider.createIndexSql(table, indexName, List.of("parent_id", "code")));
        var child = reloadChild(schema, table);
        assertTrue(child.constraints().stream().anyMatch(key -> key.constraintType() == ConstraintType.Unique
                && key.name().equalsIgnoreCase(unique) && key.columns().equalsIgnoreCase("code")));
        assertEquals(1, child.foreignKeys().size());
        assertTrue(child.foreignKeys().getFirst().foreignTable().equalsIgnoreCase(parent));
        assertTrue(child.indexes().stream().anyMatch(index -> index.name().equalsIgnoreCase(indexName)
                && index.columns().equalsIgnoreCase("parent_id;code") && !index.isUnique()));
        String duplicate = "UPDATE " + table + " SET code='first' WHERE id=2";
        String orphan = "UPDATE " + table + " SET parent_id=9 WHERE id=2";
        assertConstraintViolation(provider, store, duplicate, 1);
        assertConstraintViolation(provider, store, orphan, 2291);
        // MySQL can use the composite index to enforce this foreign key.
        store.execSql(provider.dropForeignKeySql(table, foreign));
        store.execSql(provider.dropIndexSql(table, indexName));
        store.execSql(provider.dropUniqueConstraintSql(table, unique));
        assertEquals(1, store.execSql(duplicate));
        assertEquals(1, store.execSql(orphan));
        store.execSql(provider.dropColumnDefaultSql(table, "code"));
        store.execSql(provider.dropNotNullSql(table, "code", "@NVARCHAR(40)"));
        child = reloadChild(schema, table);
        assertTrue(child.indexes().stream().noneMatch(index -> index.name().equalsIgnoreCase(indexName)));
        assertTrue(child.foreignKeys().isEmpty());
        assertTrue(child.constraints().stream().noneMatch(key -> key.constraintType() == ConstraintType.Unique));
        String defaultValue = child.columns().getLast().defaultValue().strip();
        if (provider.serverType() == DbServerType.Oracle) {
            assertTrue("NULL".equalsIgnoreCase(defaultValue), defaultValue);
        } else {
            assertTrue(defaultValue.isEmpty(), defaultValue);
        }
        assertTrue(child.columns().getLast().isNullable());
        assertEquals(1, store.execSql("UPDATE " + table + " SET code=NULL WHERE id=1"));
    }

    //  ● SQLite execution
    /** An added field with a reserved name populates existing rows and enforces nullability. */
    @Test
    void addsFieldToPopulatedTable(@TempDir Path directory) throws SQLException {
        createTable(directory, "CREATE TABLE Items (Id INTEGER PRIMARY KEY)");
        store.execSql("INSERT INTO Items VALUES (1)");
        var field = new DataTableDef().addString("Order", 25, true, "'@BOOL'");
        store.execSql(provider.addColumnSql("Items", field));
        var column = reloadTable().columns().getLast();
        assertEquals("Order", column.name());
        assertFalse(column.isNullable());
        assertEquals("@BOOL", store.selectResult("SELECT \"Order\" FROM Items"));
        assertThrows(SQLException.class, () -> store.execSql("INSERT INTO Items VALUES (2, NULL)"));
    }
    /** Checks type tokens, quoted names, preserved literal text and existing rows across alterations. */
    @Test
    void addsRenamesAndDropsColumns(@TempDir Path directory) throws SQLException {
        createTable(directory, "CREATE TABLE Items (Id INTEGER @PRIMARY_KEY)");
        store.execSql("INSERT INTO Items VALUES (1)");
        store.execSql(provider.addColumnSql("Items", "Active @BOOL @NOT_NULL DEFAULT 1"));
        assertEquals(1, store.integerResult("SELECT Active FROM Items", -1));
        assertFalse(reloadTable().columns().getLast().isNullable());
        store.execSql(provider.addColumnSql("Items", "Notes @NBLOB_TEXT DEFAULT '@BOOL'"));
        assertEquals("@BOOL", store.selectResult("SELECT Notes FROM Items", null));
        String name = "Item \"Notes\"";
        store.execSql(provider.renameColumnSql("Items", "Notes", name));
        assertEquals(name, reloadTable().columns().getLast().name());
        store.execSql(provider.dropColumnSql("Items", name));
        store.execSql(provider.dropColumnSql("Items", "Active"));
        assertEquals(1, reloadTable().columns().size());
        assertEquals(1, store.integerResult("SELECT Id FROM Items", -1));
    }
    /** Fills only missing values before requiring a value, then restores nullable storage. */
    @Test
    void changesNullability(@TempDir Path directory) throws SQLException {
        createTable(directory, "CREATE TABLE Items (Notes TEXT)");
        store.execSql("INSERT INTO Items VALUES (NULL), ('existing')");
        String require = provider.setNotNullSql("Items", "Notes", "TEXT");
        var violation = assertThrows(SQLException.class, () -> store.execSql(require));
        assertEquals(19, violation.getErrorCode()); // SQLite constraint violation
        assertTrue(reloadTable().columns().getFirst().isNullable());
        assertEquals(1, store.execSql(provider.setDefaultBeforeNotNullUpdateSql("Items", "Notes", "'present'", true)));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM Items WHERE Notes = 'existing'", -1));
        assertEquals(1, store.integerResult("SELECT COUNT(*) FROM Items WHERE Notes = 'present'", -1));
        assertEquals(0, store.execSql(require));
        assertFalse(reloadTable().columns().getFirst().isNullable());
        assertThrows(SQLException.class, () -> store.execSql("INSERT INTO Items VALUES (NULL)"));
        store.execSql(provider.dropNotNullSql("Items", "Notes", "TEXT"));
        assertTrue(reloadTable().columns().getFirst().isNullable());
        assertEquals(1, store.execSql("INSERT INTO Items VALUES (NULL)"));
    }
    /** Keeps the JDBC workaround inside the caller's transaction even for embedded identifier quotes. */
    @Test
    void rollsBackQuotedAlteration(@TempDir Path directory) throws SQLException {
        String table = "Order \"Lines\"";
        String column = "Item \"Name\"";
        createTable(directory, "CREATE TABLE " + provider.quoteName(table) + " (" + provider.quoteName(column) + " TEXT)");
        try (var context = store.beginTransactionContext()) {
            assertEquals(0, store.execSql(context, provider.setNotNullSql(table, column, "TEXT")));
            assertEquals(1, store.integerResult(context,
                    "SELECT \"notnull\" FROM pragma_table_info('Order \"Lines\"')", -1));
            context.rollback();
        }
        assertTrue(reloadTable().columns().getFirst().isNullable());
    }
    /** Verifies composite key order and actual uniqueness before and after dropping a standalone index. */
    @Test
    void managesIndexes(@TempDir Path directory) throws SQLException {
        createTable(directory, "CREATE TABLE \"Order Lines\" (\"Order Id\" INTEGER, \"Line No\" INTEGER)");
        var columns = List.of("Line No", "Order Id");
        String table = "Order Lines";
        String index = "Order Line Unique";
        String insert = "INSERT INTO \"Order Lines\" VALUES (1, 1)";
        store.execSql(provider.createIndexSql(table, index, columns, true));
        var metadata = reloadTable().indexes().getFirst();
        assertEquals(index, metadata.name());
        assertEquals("Line No;Order Id", metadata.columns());
        assertTrue(metadata.isUnique());
        store.execSql(insert);
        assertThrows(SQLException.class, () -> store.execSql(insert));
        store.execSql(provider.dropIndexSql(table, index));
        assertTrue(reloadTable().indexes().isEmpty());
        store.execSql(provider.createIndexSql(table, index, columns));
        assertFalse(reloadTable().indexes().getFirst().isUnique());
        assertEquals(1, store.execSql(insert));
    }
}
