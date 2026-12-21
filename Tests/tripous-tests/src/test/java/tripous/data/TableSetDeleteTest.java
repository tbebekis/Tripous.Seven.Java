/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.ExecTime;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises item deletion, listener SQL and recovery on SQLite. */
class TableSetDeleteTest {
    private final MemTable tblList = new MemTable("List");
    private final MemTable tblItem = new MemTable("Item");
    private final MemTable tblLine = new MemTable("Line");
    private final MemTable tblPart = new MemTable("Part");
    private final List<String> stages = new ArrayList<>();
    private SqlStore store;
    private TableSet set;

    //  ● Fixtures
    /** Defines a three-level tree and records the actual database deletion order. */
    @BeforeEach
    void open(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("delete.db") + ";foreign_keys=true");
        store = new SqlStore(info);
        store.execSql("create table Audit(Message text)");
        store.execSql("create table Item(Id integer primary key)");
        store.execSql("create table Line(Id integer primary key, ParentId integer)");
        store.execSql("create table Part(Id integer primary key, ParentId integer)");
        store.execSql("insert into Item values(1),(2)");
        store.execSql("insert into Line values(11,1),(22,2)");
        store.execSql("insert into Part values(111,11),(222,22)");
        for (var tbl : List.of(tblItem, tblLine, tblPart)) {
            String name = tbl.name();
            store.execSql("create trigger Audit" + name + " after delete on " + name
                    + " begin insert into Audit values ('" + name + "'); end");
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.sqls().setDeleteRowSql("delete from " + name + " where Id=:Id");
            if (tbl == tblItem) {
                tbl.sqls().setSelectRowSql("select Id from Item where Id=:Id");
            } else {
                tbl.addColumn(new DataColumn<>("ParentId", Integer.class));
                tbl.setDetailField("ParentId");
                tbl.sqls().setSelectSql("select * from " + name);
            }
        }
        tblItem.details().add(tblLine);
        tblLine.details().add(tblPart);
        set = new TableSet(store, tblList, tblItem);
        set.addTransactionStageDeleteListener(args -> stages.add(args.stage() + "/" + args.execTime()));
    }
    /** Releases views and their subscriptions. */
    @AfterEach
    void close() {
        tblPart.close();
        tblLine.close();
        tblItem.close();
        tblList.close();
    }
    /** Returns committed audit messages in insertion order. */
    private List<String> audit() throws SQLException {
        try (var tbl = store.select("select Message from Audit order by rowid")) {
            return tbl.rows().stream().map(row -> (String) row.get("Message")).toList();
        }
    }
    /** Verifies rollback of SQL and restoration of all current rows. */
    private void checkRestored() throws SQLException {
        assertTrue(audit().isEmpty());
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(2, store.integerResult("select count(*) from " + tbl.name(), -1));
            assertEquals(1, tbl.rowCount());
            assertSame(tbl.rows().getFirst(), tbl.currentRow());
            assertEquals(DataRowState.Unchanged, tbl.currentRow().state());
            assertFalse(tbl.eventsDisabled());
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Deletion
    /** The listener posts in the same context and only the requested item disappears. */
    @Test
    void deletesChildrenFirstAndNotifiesListeners() throws SQLException {
        tblList.addColumn(new DataColumn<>("Id", Integer.class));
        var pending = tblList.addNewRow();
        var contexts = new ArrayList<SqlTransactionContext>();
        set.addTransactionStageDeleteListener(args -> {
            assertEquals(1, args.rowId());
            assertSame(store, args.store());
            if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.Before) {
                assertNull(args.transaction());
                return;
            }
            contexts.add(args.transaction());
            assertSame(contexts.getFirst(), args.transaction());
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                assertTrue(args.transaction().isCompleted());
                assertFalse(tblItem.hasChangesAll());
            } else {
                assertTrue(args.transaction().isActive());
            }
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                args.store().execSql(args.transaction(), "insert into Audit values ('Listener')");
            }
        });
        assertEquals(new TableSetResult(TableSetResultStatus.Success, 1, null), set.delete(1));
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After",
                "Commit/Before", "Commit/After"), stages);
        assertEquals(List.of("Listener", "Part", "Line", "Item"), audit());
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(1, store.integerResult("select count(*) from " + tbl.name(), -1));
            assertEquals(0, tbl.rowCount());
            assertNull(tbl.currentRow());
            assertFalse(tbl.eventsDisabled());
            assertFalse(tbl.hasChanges());
        }
        assertSame(pending, tblList.currentRow());
        assertTrue(tblList.hasChanges());
        assertEquals(TableSetResultStatus.NotFound, set.delete(1).status());
        assertEquals(TableSetResultStatus.InvalidId, set.delete(null).status());
        assertEquals(6, stages.size());
    }
    /** The flag reverses the order of levels while retaining explicit detail deletes. */
    @Test
    void deletesParentsFirstWhenRequested() throws SQLException {
        var flagged = new TableSet(store, tblList, tblItem, EnumSet.of(TableSetFlags.NoCascadeDeletes));
        assertEquals(TableSetResultStatus.Success, flagged.delete(1).status());
        assertEquals(List.of("Item", "Line", "Part"), audit());
    }
    /** Foreign key enforcement may veto a parent-first deletion. */
    @Test
    void restoresTreeOnForeignKeyViolation() throws SQLException {
        store.execSql("create table Guard(Id integer references Item(Id))");
        store.execSql("insert into Guard values(1)");
        var flagged = new TableSet(store, tblList, tblItem, EnumSet.of(TableSetFlags.NoCascadeDeletes));
        var result = flagged.delete(1);
        assertEquals(TableSetResultStatus.DeleteFailed, result.status());
        assertInstanceOf(SQLException.class, result.exception());
        checkRestored();
    }

    //  ● Recovery
    /** A detail load failure propagates without starting a delete transaction. */
    @Test
    void preservesLoadFailure() {
        tblLine.sqls().setSelectSql("select * from MissingTable");
        var result = set.delete(1);
        assertEquals(TableSetResultStatus.LoadFailed, result.status());
        assertEquals(1, result.id());
        assertInstanceOf(SQLException.class, result.exception());
        assertTrue(stages.isEmpty());
        assertEquals(0, tblItem.rowCount());
    }
    /** Missing SQL is checked before posting, and a zero-row write rolls back earlier deletes. */
    @Test
    void rejectsMissingStatementAndMissingTarget() throws SQLException {
        tblItem.sqls().setDeleteRowSql("");
        assertEquals(TableSetResultStatus.DeleteFailed, set.delete(1).status());
        checkRestored();
        tblItem.sqls().setDeleteRowSql("delete from Item where Id=:Id and 0");
        var result = set.delete(1);
        assertEquals(TableSetResultStatus.DeleteFailed, result.status());
        assertInstanceOf(IllegalStateException.class, result.exception());
        checkRestored();
    }
    /** Listener errors during rollback cannot replace the original error or prevent rollback. */
    @Test
    void rollsBackListenerAndTreeWrites() throws SQLException {
        var error = new SQLException("Commit veto");
        set.addTransactionStageDeleteListener(args -> {
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                store.execSql(args.transaction(), "insert into Audit values ('Listener')");
            }
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.Before) {
                assertEquals(4, store.integerResult(args.transaction(), "select count(*) from Audit", -1));
                throw error;
            }
            if (args.stage() == TransactionStage.Rollback) {
                assertEquals(args.execTime() == ExecTime.Before, args.transaction().isActive());
                throw new SQLException("Rollback listener failed");
            }
        });
        var result = set.delete(1);
        assertEquals(TableSetResultStatus.DeleteFailed, result.status());
        assertSame(error, result.exception());
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After",
                "Commit/Before", "Rollback/Before", "Rollback/After"), stages);
        checkRestored();
    }
    /** A veto before opening the transaction restores the loaded tree without rollback events. */
    @Test
    void restoresWhenStartFails() throws SQLException {
        set.addTransactionStageDeleteListener(args -> {
            throw new IllegalStateException("Start veto");
        });
        assertEquals(TableSetResultStatus.DeleteFailed, set.delete(1).status());
        assertEquals(List.of("Start/Before"), stages);
        checkRestored();
    }
    /** A completed deletion survives a failed after-commit notification. */
    @Test
    void reportsAfterCommitFailure() throws SQLException {
        var error = new IllegalStateException("After commit");
        set.addTransactionStageDeleteListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                throw error;
            }
        });
        var result = set.delete(1);
        assertEquals(TableSetResultStatus.AfterCommitFailed, result.status());
        assertSame(error, result.exception());
        assertEquals("Commit/After", stages.getLast());
        assertEquals(List.of("Part", "Line", "Item"), audit());
        assertEquals(0, tblItem.rowCount());
        assertFalse(tblItem.eventsDisabled());
        assertEquals(0, store.integerResult("select count(*) from Item where Id=1", -1));
    }
}
