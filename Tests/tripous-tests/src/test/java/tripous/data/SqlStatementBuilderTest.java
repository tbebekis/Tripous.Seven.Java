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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies metadata-driven list writes independently of application descriptors. */
class SqlStatementBuilderTest {
    //  ● Fixtures
    /** Creates ordered metadata for the customer table. */
    private static DbMetaTable metadata(String... names) {
        var table = new DbMetaTable();
        table.setName("Customer");
        for (String name : names) {
            var col = new DbMetaColumn();
            col.setName(name);
            table.columns().add(col);
        }
        return table;
    }

    //  ● Generation
    /** Only common writable columns participate, in database order and spelling. */
    @Test
    void selectsSharedWritableFields() {
        var meta = metadata("Id", "Code", "Name", "NameLength", "Note", "LocalLength", "DatabaseOnly");
        meta.columns().getFirst().setIsIdentity(true);
        meta.columns().get(3).setIsComputed(true);
        try (var tbl = new MemTable("customer")) {
            tbl.addColumn(new DataColumn<>("ID", Integer.class));
            tbl.addColumn(new DataColumn<>("name", String.class));
            tbl.addColumn(new DataColumn<>("code", String.class));
            tbl.addColumn(new DataColumn<>("NameLength", Integer.class));
            tbl.addColumn(new DataColumn<>("DisplayOnly", String.class));
            tbl.addColumn(new DataColumn<>("Note", String.class));
            tbl.addColumn(new DataColumn<>("LocalLength", Integer.class));
            tbl.findColumn("Note").setReadOnly(true);
            tbl.findColumn("LocalLength").setExpression("LEN(Name)");
            var sqls = tbl.sqls();
            sqls.setDeleteRowSql("custom delete");
            sqls.setSelectSql("custom select");
            sqls.setInsertRowSql("  ");
            sqls.setUpdateRowSql(null);
            SqlStatementBuilder.buildSaveSql(tbl, meta);
            assertEquals("insert into Customer (Code, Name) values (:Code, :Name)", sqls.insertRowSql());
            assertEquals("update Customer set Code = :Code, Name = :Name where Id = :Id", sqls.updateRowSql());
            assertEquals("custom delete", sqls.deleteRowSql());
            assertEquals("custom select", sqls.selectSql());
            sqls.setInsertRowSql("custom insert");
            sqls.setUpdateRowSql("custom update");
            sqls.setDeleteRowSql("");
            SqlStatementBuilder.buildSaveSql(tbl, meta);
            assertEquals("custom insert", sqls.insertRowSql());
            assertEquals("custom update", sqls.updateRowSql());
            assertEquals("delete from Customer where Id = :Id", sqls.deleteRowSql());
        }
    }
    /** A string or generator-supplied integer key belongs only in the insert and predicates. */
    @Test
    void includesSuppliedKeys() {
        for (var type : List.of(String.class, Integer.class, Long.class)) {
            try (var tbl = new MemTable("Customer")) {
                tbl.setKeyField("CustomerId");
                tbl.addColumn(new DataColumn<>("CustomerId", type));
                tbl.addColumn(new DataColumn<>("Name", String.class));
                SqlStatementBuilder.buildSaveSql(tbl, metadata("CustomerId", "Name"));
                assertEquals("insert into Customer (CustomerId, Name) values (:CustomerId, :Name)", tbl.sqls().insertRowSql());
                assertEquals("update Customer set Name = :Name where CustomerId = :CustomerId", tbl.sqls().updateRowSql());
                assertEquals("delete from Customer where CustomerId = :CustomerId", tbl.sqls().deleteRowSql());
            }
        }
    }
    /** Identity-only tables still allow deletion. */
    @Test
    void leavesEmptyWritesBlank() {
        try (var tbl = new MemTable("Customer")) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var meta = metadata("Id");
            meta.columns().getFirst().setIsIdentity(true);
            SqlStatementBuilder.buildSaveSql(tbl, meta);
            assertEquals("", tbl.sqls().insertRowSql());
            assertEquals("", tbl.sqls().updateRowSql());
            assertEquals("delete from Customer where Id = :Id", tbl.sqls().deleteRowSql());
        }
    }

    //  ● Validation
    /** The metadata must describe the same table with one common key. */
    @Test
    void requiresMatchingTableAndSingleKey() {
        try (var tbl = new MemTable("Customer")) {
            var meta = metadata("Id", "Code");
            tbl.addColumn(new DataColumn<>("Code", String.class));
            assertThrows(IllegalStateException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            assertThrows(IllegalStateException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, metadata("Code")));
            meta.setName("Contact");
            assertThrows(IllegalArgumentException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
            meta.setName("Customer");
            tbl.setKeyFields(List.of("Id", "Code"));
            assertThrows(IllegalStateException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
        }
    }
    /** Invalid identifiers fail before any generated statement is published. */
    @Test
    void rejectsInvalidNamesBeforeAssignment() {
        try (var tbl = new MemTable("Bad Table")) {
            var meta = metadata("Id");
            meta.setName(tbl.name());
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            assertThrows(IllegalArgumentException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
        }
        for (String invalid : List.of("Bad$Name", "1Code", "Bad Name")) {
            try (var tbl = new MemTable("Customer")) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
                tbl.addColumn(new DataColumn<>(invalid, String.class));
                var meta = metadata("Id", invalid);
                tbl.sqls().setUpdateRowSql("custom update");
                assertThrows(IllegalStateException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
                tbl.setKeyField(invalid);
                tbl.findColumn(invalid).setReadOnly(true);
                assertThrows(IllegalStateException.class, () -> SqlStatementBuilder.buildSaveSql(tbl, meta));
                assertEquals("", tbl.sqls().insertRowSql());
                assertEquals("custom update", tbl.sqls().updateRowSql());
                assertEquals("", tbl.sqls().deleteRowSql());
            }
        }
    }

    //  ● SQLite
    /** Executes all three statements with a database-generated length and a database-only default. */
    @Test
    void savesWithStringKey(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("strings.db"));
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id text primary key, Name text not null, "
                + "NameLength integer generated always as (length(Name)) stored, Note text default 'default')");
        var schema = new DbSchema(info);
        schema.load();
        try (var tbl = new MemTable("Customer")) {
            tbl.addColumn(new DataColumn<>("Id", String.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.addColumn(new DataColumn<>("NameLength", Integer.class));
            tbl.addColumn(new DataColumn<>("DisplayOnly", String.class));
            SqlStatementBuilder.buildSaveSql(tbl, schema.tables().getFirst());
            var row = tbl.addRow("C1", "Anna", 0, "local");
            assertEquals(1, store.execSql(tbl.sqls().insertRowSql(), row));
            assertEquals(4, store.integerResult("select NameLength from Customer", -1));
            assertEquals("default", store.stringResult("select Note from Customer"));
            row.set("Name", "Jo");
            assertEquals(1, store.execSql(tbl.sqls().updateRowSql(), row));
            assertEquals(2, store.integerResult("select NameLength from Customer", -1));
            assertEquals(1, store.execSql(tbl.sqls().deleteRowSql(), row));
            assertEquals(0, store.integerResult("select count(*) from Customer", -1));
        }
    }
    /** SQLite INTEGER PRIMARY KEY takes precedence over the temporary in-memory identifier. */
    @Test
    void savesWithIntegerIdentity(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("identity.db"));
        var store = new SqlStore(info);
        store.execSql("create table Customer (Id integer primary key, Name text)");
        var schema = new DbSchema(info);
        schema.load();
        try (var tbl = new MemTable("Customer")) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            SqlStatementBuilder.buildSaveSql(tbl, schema.tables().getFirst());
            var row = tbl.addRow(-1, "Dana");
            assertEquals(1, store.execSql(tbl.sqls().insertRowSql(), row));
            int id = store.integerResult("select Id from Customer", -1);
            assertTrue(id > 0);
            row.set("Id", id);
            row.set("Name", "Theo");
            assertEquals(1, store.execSql(tbl.sqls().updateRowSql(), row));
            assertEquals("Theo", store.stringResult("select Name from Customer"));
            assertEquals(1, store.execSql(tbl.sqls().deleteRowSql(), row));
            assertEquals(0, store.integerResult("select count(*) from Customer", -1));
        }
    }
}
