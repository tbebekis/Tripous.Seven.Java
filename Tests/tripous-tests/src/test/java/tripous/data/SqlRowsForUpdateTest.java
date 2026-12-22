/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Checks projected locking reads and the lifetime of locks on separate connections. */
class SqlRowsForUpdateTest {
    private static final List<String> fields = List.of("ParentId", "Id");

    //  ● SQL generation
    /** Preserves projection order, dialect quoting and the exact positions of hints and parameters. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void generatesSql(DbServerType type) {
        var provider = SqlProviders.getSqlProvider(type);
        String expected = switch (type) {
            case Sqlite -> "SELECT \"ParentId\", \"Id\" FROM \"Detail\" WHERE \"Id\" IN (%s)";
            case MsSql -> "SELECT [ParentId], [Id] FROM [Detail] WITH (UPDLOCK, ROWLOCK) WHERE [Id] IN (%s)";
            case MySql -> "SELECT `ParentId`, `Id` FROM `Detail` WHERE `Id` IN (%s) FOR UPDATE";
            case PostgreSql -> "SELECT ParentId, Id FROM Detail WHERE Id IN (%s) FOR UPDATE";
            case Oracle -> "SELECT \"PARENTID\", \"ID\" FROM \"DETAIL\" WHERE \"ID\" IN (%s) FOR UPDATE";
            case Firebird -> "SELECT \"PARENTID\", \"ID\" FROM \"DETAIL\" WHERE \"ID\" IN (%s) WITH LOCK";
        };
        assertEquals(expected.formatted(":Key0"), provider.selectRowsForUpdateSql("Detail", "Id", fields, 1));
        assertEquals(expected.formatted(":Key0, :Key1, :Key2"),
                provider.selectRowsForUpdateSql("Detail", "Id", fields, 3));
        assertTrue(provider.selectRowsForUpdateSql("Detail", "Id", fields, 101).contains(":Key99, :Key100)"));
    }
    /** Rejects invalid identifiers, absent fields and invalid key counts before SQL execution. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void validatesArguments(DbServerType type) {
        var provider = SqlProviders.getSqlProvider(type);
        assertThrows(NullPointerException.class, () -> provider.selectRowsForUpdateSql("T", "Id", null, 1));
        assertThrows(IllegalArgumentException.class, () -> provider.selectRowsForUpdateSql("T", "Id", List.of(), 1));
        assertThrows(IllegalArgumentException.class, () -> provider.selectRowsForUpdateSql("T", "Id", fields, 0));
        assertThrows(IllegalArgumentException.class, () -> provider.selectRowsForUpdateSql("T", "Id", fields, -1));
        assertThrows(IllegalArgumentException.class, () -> provider.selectRowsForUpdateSql("T x", "Id", fields, 1));
        assertThrows(IllegalArgumentException.class, () -> provider.selectRowsForUpdateSql("T", "Id;", fields, 1));
        assertThrows(IllegalArgumentException.class,
                () -> provider.selectRowsForUpdateSql("T", "Id", List.of("Id", "A, B"), 1));
    }

    //  ● Transaction integration
    /** Reads one and several keys and tests both ways of releasing the first transaction. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void readsAndReleases(DbServerType type, @TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("locks.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        var store = new SqlStore(info);
        String table = "TPK" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        store.execSql("create table " + table + " (Id integer primary key, ParentId integer, Qty integer)");
        try {
            for (int id = 1; id <= 3; id++) {
                store.execSql("insert into " + table + " values (" + id + ", " + (10 + id) + ", 0)");
            }
            try (var context = store.beginTransactionContext();
                    var tbl = store.select(context, store.selectRowsForUpdateSql(table, "Id", fields, 1),
                            new SqlParams().add("Key0", 3))) {
                assertEquals(1, tbl.rowCount());
                assertEquals(13, ((Number) tbl.rows().getFirst().get(0)).intValue());
            }
            checkWriter(store, table, type, true);
            checkWriter(store, table, type, false);
            assertEquals(2, store.integerResult("select Qty from " + table + " where Id=2", -1));
        } finally {
            store.execSql("drop table " + table);
        }
    }
    /** A competing writer must wait or report a lock conflict until the reader releases its locks. */
    private static void checkWriter(SqlStore store, String table, DbServerType type, boolean commit) throws Exception {
        String update = "update " + table + " set Qty=Qty+1 where Id=2";
        try (var executor = Executors.newSingleThreadExecutor(); var context = store.beginTransactionContext()) {
            var params = new SqlParams().add("Key0", 2).add("Key1", 1).add("Key2", 99);
            try (var tbl = store.select(context, store.selectRowsForUpdateSql(table, "Id", fields, 3), params)) {
                assertEquals(2, tbl.columnCount());
                assertEquals(2, tbl.rowCount());
                assertEquals(Set.of(1, 2), Set.of(((Number) tbl.rows().getFirst().get(1)).intValue(),
                        ((Number) tbl.rows().getLast().get(1)).intValue()));
                for (var row : tbl.rows()) {
                    assertEquals(10 + ((Number) row.get(1)).intValue(), ((Number) row.get(0)).intValue());
                }
            }
            var started = new CountDownLatch(1);
            var writer = executor.submit(() -> {
                try (var other = store.beginTransactionContext()) {
                    started.countDown();
                    try {
                        assertEquals(1, store.execSql(other, update, 10));
                    } catch (SQLException ex) {
                        if (type == DbServerType.Firebird && "40001".equals(ex.getSQLState())) {
                            other.rollback();
                            return false;
                        }
                        throw ex;
                    }
                    if (type == DbServerType.Sqlite) {
                        other.rollback();
                        return false;
                    }
                    other.commit();
                    return true;
                }
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));
            if (type == DbServerType.Sqlite) {
                // A deferred read allows another connection to write before the reader finishes.
                assertFalse(writer.get(10, TimeUnit.SECONDS));
            } else {
                try {
                    assertFalse(writer.get(400, TimeUnit.MILLISECONDS), "Writer committed while rows were locked");
                } catch (TimeoutException expected) {
                    // The writer is still waiting for the first transaction.
                }
            }
            if (commit) {
                context.commit();
            } else {
                context.rollback();
            }
            if (!writer.get(15, TimeUnit.SECONDS)) {
                assertEquals(1, store.execSql(update));
            }
        }
    }
}
