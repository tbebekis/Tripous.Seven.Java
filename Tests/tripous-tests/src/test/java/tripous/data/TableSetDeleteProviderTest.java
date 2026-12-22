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
import tripous.ExecTime;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises versioned deletion and a concurrent writer on each database engine. */
class TableSetDeleteProviderTest {
    private static final String version = "12345678-1234-1234-1234-123456789abc";
    private static final List<String> rolledBack = List.of("Start/Before", "Start/After",
            "Rollback/Before", "Rollback/After");
    private final String table = "TPV" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final List<String> stages = new ArrayList<>();
    private SqlStore store;

    //  ● Provider fixture
    /** Uses a private file or a uniquely named fixture on a dedicated test server. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void deletesByVersion(DbServerType type, @TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("delete.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        store = new SqlStore(info);
        String text = type == DbServerType.Oracle ? "varchar2(36 char)" : "varchar(36)";
        store.execSql("create table " + table + " (Id integer primary key, Stamp " + text + ", Qty integer)");
        try (var tblList = new MemTable("List"); var tblItem = new MemTable(table)) {
            for (int id = 1; id <= 2; id++) {
                store.execSql("insert into " + table + " values (:Id, :Stamp, 0)",
                        new SqlParams().add("Id", id).add("Stamp", version));
            }
            tblItem.addColumn(new DataColumn<>("Id", Integer.class));
            tblItem.sqls().setSelectRowSql("select Id from " + table + " where Id=:Id");
            tblItem.sqls().setDeleteRowSql("delete from " + table + " where Id=:Id");
            var set = new TableSet(store, tblList, tblItem, EnumSet.noneOf(TableSetFlags.class), "Stamp");
            set.addTransactionStageDeleteListener(args -> stages.add(args.stage() + "/" + args.execTime()));
            checkConflicts(set, tblItem);
            assertEquals(TableSetResultStatus.Success, set.delete(2).status());
            checkConcurrentWrite(set, type);
            stages.clear();
            assertEquals(new TableSetResult(TableSetResultStatus.NotFound, 1, null), set.delete(1, version));
            assertEquals(rolledBack, stages);
            assertEquals(0, store.integerResult("select count(*) from " + table, -1));
            checkParentFirstRecovery(tblList);
        } finally {
            store.execSql("drop table " + table);
        }
    }

    //  ● Version and lock behavior
    /** Verifies parent-first SQL, rollback of both levels and the confirmed deletion after a listener failure. */
    private void checkParentFirstRecovery(MemTable tblList) throws SQLException {
        String child = table + "D";
        store.execSql("create table " + child + " (Id integer primary key, ParentId integer)");
        try (var tblRoot = new MemTable(table); var tblChild = new MemTable(child)) {
            store.execSql("insert into " + table + " values (3, :Stamp, 0)", new SqlParams().add("Stamp", version));
            store.execSql("insert into " + child + " values (31, 3)");
            tblRoot.addColumn(new DataColumn<>("Id", Integer.class));
            tblRoot.sqls().setSelectRowSql("select Id from " + table + " where Id=:Id");
            tblRoot.sqls().setDeleteRowSql("delete from " + table + " where Id=:Id");
            tblChild.addColumn(new DataColumn<>("Id", Integer.class));
            tblChild.addColumn(new DataColumn<>("ParentId", Integer.class));
            tblChild.setDetailField("ParentId");
            tblChild.sqls().setSelectSql("select * from " + child);
            tblChild.sqls().setDeleteRowSql("delete from " + child + " where Id=:Id");
            tblRoot.details().add(tblChild);
            var set = new TableSet(store, tblList, tblRoot, EnumSet.of(TableSetFlags.NoCascadeDeletes), "Stamp");
            for (var timing : List.of(ExecTime.Before, ExecTime.After)) {
                var error = new SQLException("Commit listener failure");
                ITransactionListener listener = args -> {
                    if (args.stage() == TransactionStage.Commit && args.execTime() == timing) {
                        throw error;
                    }
                };
                set.addTransactionStageDeleteListener(listener);
                var statements = new ArrayList<String>();
                boolean previous = Db.settings().logSqlStatements();
                TableSetResult result;
                try {
                    Db.settings().setLogSqlStatements(true);
                    result = SqlStore.captureSqlStatements(() -> set.delete(3, version), statements::add);
                } finally {
                    Db.settings().setLogSqlStatements(previous);
                    set.removeTransactionStageDeleteListener(listener);
                }
                var deletes = statements.stream().filter(sql -> sql.startsWith("delete from ")).toList();
                assertEquals(2, deletes.size());
                assertTrue(deletes.getFirst().startsWith("delete from " + table + " "));
                assertTrue(deletes.getLast().startsWith("delete from " + child + " "));
                assertSame(error, result.exception());
                boolean committed = timing == ExecTime.After;
                assertEquals(committed ? TableSetResultStatus.AfterCommitFailed : TableSetResultStatus.DeleteFailed,
                        result.status());
                for (var tbl : tblRoot.getTreeAsFlatList()) {
                    int remaining = committed ? 0 : 1;
                    assertEquals(remaining, store.integerResult("select count(*) from " + tbl.name(), -1));
                    assertEquals(remaining, tbl.rowCount());
                    assertFalse(tbl.hasChanges());
                    assertFalse(tbl.eventsDisabled());
                    if (!committed) {
                        assertEquals(DataRowState.Unchanged, tbl.currentRow().state());
                    }
                }
            }
        } finally {
            store.execSql("drop table " + child);
        }
    }
    /** The locked value is compared exactly even when the item SELECT omits the version field. */
    private void checkConflicts(TableSet set, MemTable tblItem) throws SQLException {
        ITransactionListener listener = args -> {
            if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.After) {
                store.execSql(args.transaction(), "update " + table + " set Qty=1 where Id=2");
            }
        };
        set.addTransactionStageDeleteListener(listener);
        for (String stale : List.of(UUID.randomUUID().toString(), version.toUpperCase(Locale.ROOT))) {
            stages.clear();
            assertEquals(TableSetResultStatus.Success, set.load(2).status());
            var result = set.delete(1, stale);
            assertEquals(TableSetResultStatus.RowVersionConflict, result.status());
            assertInstanceOf(RowVersionConflictException.class, result.exception());
            assertEquals(1, result.id());
            assertEquals(rolledBack, stages);
            assertEquals(0, tblItem.rowCount());
            assertFalse(tblItem.eventsDisabled());
            assertEquals(0, store.integerResult("select Qty from " + table + " where Id=2", -1));
            assertEquals(version, store.stringResult("select Stamp from " + table + " where Id=1"));
        }
        set.removeTransactionStageDeleteListener(listener);
    }
    /** Tries to update the locked root before the first DELETE statement executes. */
    private void checkConcurrentWrite(TableSet set, DbServerType type) throws Exception {
        var posted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        set.addTransactionStageDeleteListener(args -> {
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                posted.countDown();
                try {
                    if (!release.await(20, TimeUnit.SECONDS)) {
                        throw new SQLException("Timed out waiting for the competing writer.");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new SQLException(ex);
                }
            }
        });
        stages.clear();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var deletion = executor.submit(() -> set.delete(1, version));
            var ready = new CountDownLatch(1);
            var writer = executor.submit(() -> {
                if (!posted.await(10, TimeUnit.SECONDS)) {
                    throw new SQLException("Missing Post/Before notification.");
                }
                try (var context = store.beginTransactionContext()) {
                    ready.countDown();
                    int count;
                    try {
                        count = store.execSql(context, "update " + table + " set Qty=1 where Id=1", 10);
                    } catch (SQLException ex) {
                        if (type != DbServerType.Firebird || !"40001".equals(ex.getSQLState())) {
                            throw ex;
                        }
                        count = 0;
                    }
                    context.rollback();
                    return count;
                }
            });
            try {
                assertTrue(ready.await(15, TimeUnit.SECONDS));
                if (type == DbServerType.Sqlite) {
                    // The plain SELECT allows an uncommitted write in a separate connection.
                    assertEquals(1, writer.get(10, TimeUnit.SECONDS));
                } else {
                    try {
                        assertEquals(0, writer.get(400, TimeUnit.MILLISECONDS));
                        assertEquals(DbServerType.Firebird, type);
                    } catch (TimeoutException expected) {
                        // The competing write waits for the deleting transaction.
                    }
                }
            } finally {
                release.countDown();
            }
            var result = deletion.get(15, TimeUnit.SECONDS);
            assertNull(result.exception(), () -> String.valueOf(result.exception()));
            assertEquals(TableSetResultStatus.Success, result.status());
            assertEquals(type == DbServerType.Sqlite ? 1 : 0, writer.get(15, TimeUnit.SECONDS));
        }
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After",
                "Commit/Before", "Commit/After"), stages);
    }
}
