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
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Verifies ownership checks in real posting transactions, without relying on a version update for locks. */
class TableSetOwnershipTest {
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String root = "TPR" + suffix;
    private final String detail = "TPD" + suffix;
    private SqlStore store;

    //  ● Provider fixture
    /** Creates isolated tables with a foreign row and a full set of detail batches. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void verifiesOwnership(DbServerType type, @TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setDbServerType(type);
        if (type == DbServerType.Sqlite) {
            info.setConnectionString("Database=" + directory.resolve("tree.db"));
        } else {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setConnectionString(source);
        }
        store = new SqlStore(info);
        store.execSql("create table " + root + " (Id integer primary key, Qty integer)");
        try {
            store.execSql("create table " + detail + " (Id integer primary key, ParentId integer, Qty integer)");
            try {
                seed();
                exerciseTree(type);
            } finally {
                store.execSql("drop table " + detail);
            }
        } finally {
            store.execSql("drop table " + root);
        }
    }
    /** Row 251 belongs to a different root. */
    private void seed() throws SQLException {
        try (var context = store.beginTransactionContext()) {
            store.execSql(context, "insert into " + root + " values (1, 0)");
            store.execSql(context, "insert into " + root + " values (2, 0)");
            for (int id = 1; id <= 251; id++) {
                store.execSql(context, "insert into " + detail + " values (:Id, :ParentId, 0)",
                        new SqlParams().add("Id", id).add("ParentId", id == 251 ? 2 : 1));
            }
            context.commit();
        }
    }
    /** Uses key-only update and delete predicates so ownership must be established before posting. */
    private void exerciseTree(DbServerType type) throws Exception {
        try (var tblList = new MemTable("List"); var tblItem = new MemTable(root); var tblDetail = new MemTable(detail)) {
            tblItem.addColumn(new DataColumn<>("Id", Integer.class));
            tblItem.addColumn(new DataColumn<>("Qty", Integer.class));
            tblItem.sqls().setUpdateRowSql("update " + root + " set Qty=:Qty where Id=:Id");
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("ParentId", Integer.class));
            tblDetail.addColumn(new DataColumn<>("Qty", Integer.class));
            tblDetail.setDetailField("ParentId");
            tblDetail.sqls().setUpdateRowSql("update " + detail + " set Qty=:Qty where Id=:Id");
            tblDetail.sqls().setDeleteRowSql("delete from " + detail + " where Id=:Id");
            tblItem.details().add(tblDetail);
            var set = new TableSet(store, tblList, tblItem);
            rejectForeignRows(set, tblItem, tblDetail);
            rollbackGroup(set, tblItem, tblDetail);
            saveBatches(set, tblItem, tblDetail);
            checkRootLock(set, tblDetail, type);
        }
    }

    //  ● Posting checks
    /** A matching in-memory link cannot authorize a foreign update or deletion. */
    private void rejectForeignRows(TableSet set, MemTable tblItem, MemTable tblDetail) throws SQLException {
        tblItem.loadRow(1, 0);
        var foreign = tblDetail.loadRow(251, 1, 0);
        foreign.set("Qty", 7);
        for (var state : List.of(DataRowState.Modified, DataRowState.Deleted)) {
            if (state == DataRowState.Deleted) {
                foreign.remove();
            }
            var result = set.commit(false);
            assertEquals(TableSetResultStatus.CommitFailed, result.status());
            assertInstanceOf(IllegalStateException.class, result.exception());
            assertTrue(result.exception().getMessage().contains("ownership"));
            assertEquals(state, foreign.state());
            assertEquals(0, store.integerResult("select Qty from " + detail + " where Id=251", -1));
        }
        set.processEmpty();
    }
    /** The second post fails and reverses the earlier root update in the same group. */
    private void rollbackGroup(TableSet set, MemTable tblItem, MemTable tblDetail) throws SQLException {
        var args = new BatchCommitArgs(current -> {
            var item = tblItem.loadRow(1, 0);
            if (current.counter() == 0) {
                item.set("Qty", 7);
            } else {
                tblDetail.loadRow(251, 1, 0).remove();
            }
            return true;
        }, (current, id) -> current.counter() == 0);
        var result = set.commitBatch(args);
        assertEquals(BatchCommitStatus.Failed, result.status());
        assertTrue(result.exception().getMessage().contains("ownership"));
        assertEquals(1, args.postCounter());
        assertEquals(0, result.committedCount());
        assertEquals(0, store.integerResult("select Qty from " + root + " where Id=1", -1));
        assertEquals(2, store.integerResult("select ParentId from " + detail + " where Id=251", -1));
        set.processEmpty();
    }
    /** Reverse key order exercises matching independently of database order and JDBC numeric widths. */
    private void saveBatches(TableSet set, MemTable tblItem, MemTable tblDetail) throws SQLException {
        tblItem.loadRow(1, 0);
        for (int id = 250; id > 0; id--) {
            tblDetail.loadRow(id, 1, 0).set("Qty", 1);
        }
        var statements = new ArrayList<String>();
        boolean previous = Db.settings().logSqlStatements();
        TableSetResult result;
        try {
            Db.settings().setLogSqlStatements(true);
            result = SqlStore.captureSqlStatements(() -> set.commit(false), statements::add);
        } finally {
            Db.settings().setLogSqlStatements(previous);
        }
        assertNull(result.exception(), () -> String.valueOf(result.exception()));
        assertEquals(TableSetResultStatus.Success, result.status());
        assertEquals(List.of(1L, 100L, 100L, 50L), statements.stream().filter(sql -> sql.startsWith("SELECT"))
                .map(sql -> sql.chars().filter(ch -> ch == '?').count()).toList());
        assertEquals(250, store.integerResult("select sum(Qty) from " + detail, -1));
    }
    /** A detail-only post holds the root until commit, including when there is no version column. */
    private void checkRootLock(TableSet set, MemTable tblDetail, DbServerType type) throws Exception {
        tblDetail.rows().getFirst().set("Qty", 2);
        var posted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.After) {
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
        String update = "update " + root + " set Qty=1 where Id=1";
        try (var executor = Executors.newFixedThreadPool(2)) {
            var save = executor.submit(() -> set.commit(false));
            var ready = new CountDownLatch(1);
            var writer = executor.submit(() -> {
                if (!posted.await(10, TimeUnit.SECONDS)) {
                    throw new SQLException("Missing post notification.");
                }
                try (var context = store.beginTransactionContext()) {
                    ready.countDown();
                    try {
                        assertEquals(1, store.execSql(context, update, 10));
                    } catch (SQLException ex) {
                        if (type == DbServerType.Firebird && "40001".equals(ex.getSQLState())) {
                            context.rollback();
                            return false;
                        }
                        throw ex;
                    }
                    context.commit();
                    return true;
                }
            });
            try {
                assertTrue(ready.await(15, TimeUnit.SECONDS));
                try {
                    assertFalse(writer.get(400, TimeUnit.MILLISECONDS), "Root changed before the detail commit");
                } catch (TimeoutException expected) {
                    // The writer is waiting for the posting transaction.
                }
            } finally {
                release.countDown();
            }
            var result = save.get(15, TimeUnit.SECONDS);
            assertNull(result.exception(), () -> String.valueOf(result.exception()));
            if (!writer.get(15, TimeUnit.SECONDS)) {
                assertEquals(1, store.execSql(update));
            }
        }
        assertEquals(1, store.integerResult("select Qty from " + root + " where Id=1", -1));
    }
}
