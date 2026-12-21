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
import tripous.Json;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared metadata and the packaged catalog queries against temporary SQLite databases. */
class DbSchemaTest {
    //  ● Test data
    /** Makes a fresh connection description without registering it. */
    private static DbConnectionInfo connection(Path directory) {
        var info = new DbConnectionInfo();
        info.setName("Metadata-" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("metadata.db"));
        return info;
    }
    /** Returns the named object with its original spelling. */
    private static <T extends DbMetaObject> T item(List<T> items, String name) {
        return items.stream().filter(value -> value.name().equalsIgnoreCase(name)).findFirst().orElseThrow();
    }

    //  ● Shared schemas
    /** Requires a name for registry access but allows an independent unnamed schema. */
    @Test
    void unnamedSettings() {
        var info = new DbConnectionInfo();
        assertSame(info, new DbSchema(info).connectionInfo());
        assertThrows(IllegalArgumentException.class, info::schema);
        assertFalse(Json.serialize(info).contains("Schema"));
        assertNull(DbSchemas.findOrAdd(info));
        assertNull(DbSchemas.findOrAdd(null));
        assertNull(DbSchemas.find(" "));
        assertThrows(IllegalArgumentException.class, () -> DbSchemas.getOrAdd(info));
        assertThrows(IllegalArgumentException.class, () -> DbSchemas.remove(" "));
        assertThrows(NoSuchElementException.class, () -> DbSchemas.get(UUID.randomUUID().toString()));
    }
    /** Preserves the first connection and supports eviction and re-registration. */
    @Test
    void sharedByName(@TempDir Path directory) {
        var info = connection(directory);
        var other = new DbConnectionInfo();
        other.setName(info.name().toUpperCase(Locale.ROOT));
        try {
            var store = new SqlStore(info);
            var schema = info.schema();
            assertSame(schema, other.schema());
            assertSame(schema, store.schema());
            assertFalse(schema.isLoaded());
            assertSame(schema, DbSchemas.findOrAdd(other));
            assertSame(schema, DbSchemas.get(other.name()));
            assertSame(info, schema.connectionInfo());
            assertEquals(info.name(), schema.name());
            assertTrue(DbSchemas.remove(other.name()));
            assertNull(DbSchemas.find(info.name()));
            assertFalse(DbSchemas.remove(info.name()));
            assertNotSame(schema, store.schema());
            assertSame(store.schema(), DbSchemas.getOrAdd(other));
        } finally {
            DbSchemas.remove(info.name());
        }
    }
    /** Concurrent callers share the registered instance and its first successful load. */
    @Test
    void concurrentLoad(@TempDir Path directory) throws SQLException {
        var info = connection(directory);
        new SqlStore(info).execSql("CREATE TABLE Item (Id INTEGER PRIMARY KEY)");
        try {
            var tables = IntStream.range(0, 32).parallel().mapToObj(i -> {
                var schema = DbSchemas.getOrAdd(info);
                try {
                    schema.load();
                } catch (SQLException ex) {
                    throw new AssertionError(ex);
                }
                return schema.tables().getFirst();
            }).toList();
            tables.forEach(table -> assertSame(tables.getFirst(), table));
        } finally {
            DbSchemas.remove(info.name());
        }
    }

    //  ● Shared provider checks
    /** Exercises the same metadata contract on SQLite and each explicitly configured disposable server. */
    static void verifyCatalog(DbConnectionInfo info, SqlStore store) throws SQLException {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String parent = "TpParent" + suffix;
        String child = "TpChild" + suffix;
        String view = "TpView" + suffix;
        String index = "Ix" + suffix;
        String sequence = "G_" + parent;
        String originalName = info.name();
        info.setName("Metadata-" + suffix);
        try {
            var schema = info.schema();
            assertSame(schema, store.schema());
            assertFalse(schema.isLoaded());
            schema.load();
            assertTrue(schema.isLoaded());
            String numbers = info.dbServerType() == DbServerType.Oracle
                    ? "Qty NUMBER(9,0), WideNumber NUMBER(38,0)" : "Qty INTEGER";
            store.execSql("CREATE TABLE " + parent + " (A INTEGER NOT NULL, B INTEGER NOT NULL, "
                    + numbers + ", Code VARCHAR(30), PRIMARY KEY (B,A))");
            try {
                store.execSql("CREATE TABLE " + child + " (X INTEGER, Y INTEGER, "
                        + "FOREIGN KEY (Y,X) REFERENCES " + parent + "(B,A))");
                try {
                    store.execSql("CREATE UNIQUE INDEX " + index + " ON " + child + " (X,Y)");
                    store.execSql("CREATE VIEW " + view + " AS SELECT X,Y FROM " + child);
                    try {
                        verifyObjects(store, schema, parent, child, view, index, sequence);
                    } finally {
                        store.execSql("DROP VIEW " + view);
                    }
                } finally {
                    store.execSql("DROP TABLE " + child);
                }
            } finally {
                store.execSql("DROP TABLE " + parent);
            }
            schema.reload();
            assertFalse(schema.tables().stream().anyMatch(table -> table.name().equalsIgnoreCase(parent)));
            assertFalse(schema.views().stream().anyMatch(item -> item.name().equalsIgnoreCase(view)));
        } finally {
            DbSchemas.remove(info.name());
            info.setName(originalName);
        }
    }
    /** Verifies ordered key columns, optional sequences and the explicit refresh boundary. */
    private static void verifyObjects(SqlStore store, DbSchema schema, String parent, String child,
                                      String view, String index, String sequence) throws SQLException {
        var info = schema.connectionInfo();
        var provider = info.getSqlProvider();
        if (provider.supportsGenerators()) {
            provider.createGenerator(info, sequence);
        }
        try {
            schema.load();
            assertFalse(schema.tables().stream().anyMatch(table -> table.name().equalsIgnoreCase(parent)));
            schema.reload();
            var parentTable = item(schema.tables(), parent);
            assertEquals(info.dbServerType() == DbServerType.Oracle ? 5 : 4, parentTable.columns().size());
            var expected = info.dbServerType() == DbServerType.Sqlite ? DataFieldType.Int64 : DataFieldType.Integer;
            assertEquals(expected, store.getMetadataFieldType(item(parentTable.columns(), "Qty")));
            assertEquals(DataFieldType.String, store.getMetadataFieldType(item(parentTable.columns(), "Code")));
            if (info.dbServerType() == DbServerType.Oracle) {
                var keyColumn = item(parentTable.columns(), "A");
                assertThrows(UnsupportedOperationException.class, () -> store.getMetadataFieldType(keyColumn));
                var wide = item(parentTable.columns(), "WideNumber");
                assertEquals(38, wide.precision());
                assertThrows(UnsupportedOperationException.class, () -> store.getMetadataFieldType(wide));
            }
            assertFalse(item(parentTable.columns(), "A").isNullable());
            assertTrue(parentTable.constraints().stream().anyMatch(key -> key.constraintType() == ConstraintType.PrimaryKey
                    && key.columns().equalsIgnoreCase("B;A")));
            var childTable = item(schema.tables(), child);
            assertEquals(1, childTable.foreignKeys().size());
            var fk = childTable.foreignKeys().getFirst();
            assertTrue(fk.foreignTable().equalsIgnoreCase(parent));
            assertTrue(fk.columns().equalsIgnoreCase("Y;X"));
            assertTrue(fk.foreignFields().equalsIgnoreCase("B;A"));
            var ix = item(childTable.indexes(), index);
            assertTrue(ix.isUnique());
            assertTrue(ix.columns().equalsIgnoreCase("X;Y"));
            assertEquals(2, item(schema.views(), view).columns().size());
            if (provider.supportsGenerators()) {
                assertNotNull(item(schema.sequences(), sequence));
            }
        } finally {
            if (provider.supportsGenerators()) {
                store.execSql("DROP SEQUENCE " + sequence);
            }
        }
    }
    /** Checks the shared contract in the regular test suite without an external server. */
    @Test
    void sqliteCatalog(@TempDir Path directory) throws SQLException {
        var info = connection(directory);
        verifyCatalog(info, new SqlStore(info));
    }

    //  ● Physical metadata
    /** Refreshes explicitly and retains the old lists and objects after failure. */
    @Test
    void loadReloadUnload(@TempDir Path directory) throws SQLException {
        var info = connection(directory);
        var store = new SqlStore(info);
        var schema = new DbSchema(info);
        var tables = schema.tables();
        var views = schema.views();
        store.execSql("CREATE TABLE Item (Id INTEGER PRIMARY KEY, Code VARCHAR(30) DEFAULT 'A')");
        schema.load();
        var first = item(tables, "Item");
        assertEquals("main", first.schemaName());
        assertTrue(first.getCreateTable().startsWith("CREATE TABLE Item"));
        assertTrue(item(first.columns(), "Id").isIdentity());
        assertFalse(item(first.columns(), "Id").isNullable());
        assertEquals(30, item(first.columns(), "Code").sizeInChars());
        assertEquals("'A'", item(first.columns(), "Code").defaultValue());
        store.execSql("CREATE VIEW ItemView AS SELECT Id, Code FROM Item");
        schema.load();
        assertSame(first, tables.getFirst());
        assertTrue(views.isEmpty());
        schema.reload();
        assertSame(tables, schema.tables());
        assertSame(views, schema.views());
        assertEquals(2, item(views, "ItemView").columns().size());
        var current = item(tables, "Item");
        info.setConnectionString("Database=" + directory.resolve("missing").resolve("db.sqlite"));
        assertThrows(SQLException.class, schema::reload);
        assertTrue(schema.isLoaded());
        assertSame(current, item(tables, "Item"));
        schema.unload();
        assertFalse(schema.isLoaded());
        assertTrue(tables.isEmpty());
        assertTrue(views.isEmpty());
        assertThrows(SQLException.class, schema::load);
        assertFalse(schema.isLoaded());
    }
    /** Preserves composite order and separates unnamed references, including implicit parent columns. */
    @Test
    void compositeKeys(@TempDir Path directory) throws SQLException {
        var info = connection(directory);
        var store = new SqlStore(info);
        store.execSql("CREATE TABLE Parent (A INTEGER, B INTEGER, PRIMARY KEY (B,A)) WITHOUT ROWID");
        store.execSql("CREATE TABLE Child (X INTEGER, Y INTEGER, UNIQUE(Y,X), "
                + "FOREIGN KEY(Y,X) REFERENCES Parent(B,A) ON DELETE CASCADE, FOREIGN KEY(X,Y) REFERENCES Parent)");
        store.execSql("CREATE INDEX IX_Child ON Child(Y,X)");
        var schema = DbSchemaLoader.load(info);
        assertTrue(schema.isLoaded());
        assertNull(DbSchemas.find(info.name()));
        var parent = item(schema.tables(), "Parent");
        assertFalse(item(parent.columns(), "A").isNullable());
        assertEquals("B;A", parent.constraints().getFirst().columns());
        assertEquals(ConstraintType.PrimaryKey, parent.constraints().getFirst().constraintType());
        var child = item(schema.tables(), "Child");
        assertEquals("Y;X", item(child.indexes(), "IX_Child").columns());
        assertEquals("Y;X", child.constraints().getFirst().columns());
        assertEquals(ConstraintType.Unique, child.constraints().getFirst().constraintType());
        assertEquals(2, child.foreignKeys().size());
        assertEquals(List.of("X;Y", "Y;X"), child.foreignKeys().stream().map(DbMetaForeignKey::columns).sorted().toList());
        for (var fk : child.foreignKeys()) {
            assertEquals("Parent", fk.foreignTable());
            assertEquals("B;A", fk.foreignFields());
            assertEquals(fk.columns().equals("Y;X") ? "CASCADE" : "NO ACTION", fk.deleteRule());
        }
    }
    /** Preserves index expressions and ignores view triggers without synthesizing tables. */
    @Test
    void computedFieldsAndTriggers(@TempDir Path directory) throws SQLException {
        var info = connection(directory);
        var store = new SqlStore(info);
        store.execSql("CREATE TABLE Item (Name TEXT, Len INTEGER GENERATED ALWAYS AS (length(Name)) STORED)");
        store.execSql("CREATE UNIQUE INDEX IX_Name ON Item(lower(Name), Name)");
        store.execSql("CREATE VIEW Names AS SELECT Name FROM Item");
        store.execSql("CREATE TRIGGER InsertName INSTEAD OF INSERT ON Names BEGIN INSERT INTO Item VALUES (NEW.Name); END");
        store.execSql("CREATE TRIGGER LogItem AFTER INSERT ON Item BEGIN SELECT 1; END");
        var schema = DbSchemaLoader.load(info);
        assertEquals(1, schema.tables().size());
        var table = item(schema.tables(), "Item");
        assertTrue(item(table.columns(), "Len").isComputed());
        var index = item(table.indexes(), "IX_Name");
        assertTrue(index.isUnique());
        assertEquals("Name", index.columns());
        assertTrue(index.sourceCode().contains("lower(Name)"));
        assertEquals(1, table.triggers().size());
        assertTrue(item(table.triggers(), "LogItem").sourceCode().contains("AFTER INSERT"));
        assertTrue(schema.procedures().isEmpty());
        assertTrue(schema.sequences().isEmpty());
    }
}
