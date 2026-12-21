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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises store-owned and caller-owned SQLite transactions. */
class SqlStoreTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final SqlStore store = new SqlStore(info);

    //  ● Factories
    /** Factories create independent stores and retain the current connection description. */
    @Test
    void createsStoresFromRegisteredSettings(@TempDir Path folder) throws SQLException {
        var previous = DbConfig.defaultConnectionName();
        info.setName("SqlStoreTest");
        Db.connections().add(info);
        try {
            DbConfig.setDefaultConnectionName(info.name());
            var first = SqlStores.createDefaultSqlStore();
            var second = SqlStores.createSqlStore(info.name());
            assertNotSame(first, second);
            assertNotSame(first, SqlStores.createSqlStore(info));
            info.setConnectionString("Database=" + folder.resolve("one.db"));
            first.execSql("create table sample(id integer primary key)");
            assertEquals(1, second.execSql("insert into sample values(1)"));
            info.setConnectionString("Database=" + folder.resolve("two.db"));
            first.execSql("create table sample(id integer primary key)");
            info.setDbServerType(DbServerType.Oracle);
            assertThrows(IllegalArgumentException.class, first::beginTransactionContext);
        } finally {
            Db.connections().remove(info.name());
            DbConfig.setDefaultConnectionName(previous);
        }
    }

    //  ● Execution
    /** Exercises map, row, explicit timeout and caller-owned transaction overloads. */
    @Test
    void executesNamedInputs(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("inputs.db"));
        store.execSql("create table sample(id integer primary key, name text)", 4);
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        var row = tbl.addRow(1, "Μαρία");
        String insert = "insert into sample values (:id, :name)";
        assertEquals(1, store.execSql(insert, row));
        assertEquals(1, store.execSql(insert, 4, Map.of("id", 2, "name", "Νίκος")));
        try (var context = store.beginTransactionContext()) {
            assertEquals(1, store.execSql(context, "delete from sample where id=:id", 4, row));
            assertEquals(1, store.execSql(context, insert, row));
            assertEquals(1, store.execSql(context, "delete from sample where id=:id", Map.of("Id", 2)));
            assertTrue(context.isActive());
            context.rollback();
        }
        assertEquals(2, store.execSql("delete from sample"));
    }
    /** A callback failure rolls back every statement and reaches the caller unchanged. */
    @Test
    void groupsStatementsAndCallbacks(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("groups.db"));
        store.execSql(List.of("create table sample(id integer primary key)", "insert into sample values(1)"));
        var error = new SQLException("operation");
        assertSame(error, assertThrows(SQLException.class, () -> store.execSql(context -> {
            store.execSql(context, "insert into sample values(2)");
            throw error;
        })));
        store.execSql(context -> store.execSql(context, "insert into sample values(2)"));
        assertEquals(2, store.execSql("delete from sample"));
    }

    //  ● Scalar results
    /** Handles empty results, SQL NULL, repeated parameters, numeric conversion and overflow. */
    @Test
    void returnsFirstValueOrDefault() throws SQLException {
        info.setConnectionString("Database=:memory:");
        assertNull(store.selectResult("select null"));
        assertNull(store.selectResult("select 1 where 0"));
        assertEquals(7, store.selectResult("select null", 7));
        assertEquals(7, store.selectResult("select 1 where 0", 7));
        assertEquals("first", store.selectResult("select 'first', 2 union all select 'second', 3"));
        var params = new SqlParams().add("n", 4);
        assertEquals(8, store.integerResult("select :n + :N", -1, params));
        assertEquals(7, store.integerResult("select 2147483648", 7));
        assertEquals(7, store.integerResult("select -2147483649", 7));
        assertEquals(2147483648L, store.int64Result("select 2147483648", 7));
        assertEquals(Long.MAX_VALUE, store.int64Result("select ' 9223372036854775807 '", 7));
        assertEquals(7L, store.int64Result("select '9223372036854775808'", 7));
        assertEquals(7L, store.int64Result("select 'bad'", 7));
        assertEquals(7L, store.int64Result("select 12.5", 7));
        assertEquals(7L, store.int64Result("select null", 7));
    }
    /** Reads only the first value, preserving whitespace, empty strings and long Unicode text. */
    @Test
    void materializesStringResults() throws SQLException {
        info.setConnectionString("Database=:memory:");
        assertNull(store.stringResult("select null"));
        assertEquals("fallback", store.stringResult("select null", "fallback"));
        assertEquals("fallback", store.stringResult("select 'unused' where 0", "fallback"));
        assertEquals("", store.stringResult("select ''", "fallback"));
        assertEquals("  α  ", store.stringResult("select '  α  ', 1 union all select 'second', 2"));
        assertEquals("42", store.stringResult("select 42"));
        String text = "Καλημέρα 🌍\n".repeat(8192);
        assertEquals(text, store.stringResult("select :text", null, new SqlParams().add("text", text)));
    }
    /** Reads pending text without committing or closing the caller's transaction. */
    @Test
    void readsUncommittedText(@TempDir Path folder) throws SQLException {
        info.setConnectionString("Database=" + folder.resolve("strings.db"));
        store.execSql("create table sample(id integer primary key, content text)");
        try (var context = store.beginTransactionContext()) {
            store.execSql(context, "insert into sample values(1, 'pending')");
            assertEquals("pending", store.stringResult(context, "select content from sample where id=:id",
                    null, new SqlParams().add("id", 1)));
            assertEquals("fallback", store.stringResult(context, "select null", "fallback"));
            assertTrue(context.isActive());
            context.rollback();
        }
        assertNull(store.stringResult("select content from sample"));
    }
    /** An in-memory database remains available to commands sharing one context. */
    @Test
    void readsPendingValuesInCallerTransaction() throws SQLException {
        info.setConnectionString("Database=:memory:");
        try (var context = store.beginTransactionContext()) {
            store.execSql(context, "create table sample(id integer primary key)");
            store.execSql(context, "insert into sample values(1)");
            assertEquals(1, store.integerResult(context, "select count(*) from sample", -1));
            assertEquals(1L, store.int64Result(context, "select id from sample", -1));
            assertEquals("x", store.selectResult(context, "select null", "x"));
            assertTrue(context.isActive());
            context.rollback();
        }
    }
}
