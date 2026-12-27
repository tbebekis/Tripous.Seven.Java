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
    private final MemTable tblNote = new MemTable("Note");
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
        store.execSql("create table Note(Id integer primary key, ParentId integer)");
        store.execSql("create table Part(Id integer primary key, ParentId integer)");
        store.execSql("insert into Item values(1),(2)");
        store.execSql("insert into Line values(11,1),(22,2)");
        store.execSql("insert into Part values(111,11),(222,22)");
        for (var tbl : List.of(tblItem, tblLine, tblPart, tblNote)) {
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
        tblNote.close();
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
            if (args.stage() == TransactionStage.Start) {
                for (var tbl : tblItem.getTreeAsFlatList()) {
                    assertTrue(tbl.rows().isEmpty());
                    assertTrue(tbl.deletedRows().isEmpty());
                }
            }
            if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.Before) {
                assertNull(args.transaction());
                return;
            }
            if (args.stage() == TransactionStage.Start) {
                // A row written here must be visible to the detail load in the same transaction.
                store.execSql(args.transaction(), "insert into Part values(112,11)");
            }
            contexts.add(args.transaction());
            assertSame(contexts.getFirst(), args.transaction());
            if ((args.stage() == TransactionStage.Commit || args.stage() == TransactionStage.Rollback)
                    && args.execTime() == ExecTime.After) {
                assertTrue(args.transaction().isCompleted());
                assertFalse(tblItem.hasChangesAll());
            } else {
                assertTrue(args.transaction().isActive());
            }
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.Before) {
                assertEquals(2, tblPart.deletedRows().size());
                assertEquals(DataRowState.Deleted, tblPart.deletedRows().getFirst().state());
                args.store().execSql(args.transaction(), "insert into Audit values ('Listener')");
            }
        });
        assertEquals(new TableSetResult(TableSetResultStatus.Success, 1, null), set.delete(1));
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After",
                "Commit/Before", "Commit/After"), stages);
        assertEquals(List.of("Listener", "Part", "Part", "Line", "Item"), audit());
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(1, store.integerResult("select count(*) from " + tbl.name(), -1));
            assertEquals(0, tbl.rowCount());
            assertNull(tbl.currentRow());
            assertFalse(tbl.eventsDisabled());
            assertFalse(tbl.hasChanges());
        }
        assertSame(pending, tblList.currentRow());
        assertTrue(tblList.hasChanges());
        stages.clear();
        contexts.clear();
        assertEquals(TableSetResultStatus.NotFound, set.delete(1).status());
        assertEquals(List.of("Start/Before", "Start/After", "Rollback/Before", "Rollback/After"), stages);
        assertEquals(1, store.integerResult("select count(*) from Part", -1));
        stages.clear();
        assertEquals(TableSetResultStatus.InvalidId, set.delete(null).status());
        assertTrue(stages.isEmpty());
    }
    /** The deepest table precedes both siblings even when their branches have different depths. */
    @Test
    void reversesDeclarationOrderWithinEachLevel() throws SQLException {
        tblItem.details().add(tblNote);
        store.execSql("insert into Note values(101,1)");
        assertEquals(TableSetResultStatus.Success, set.delete(1).status());
        assertEquals(List.of("Part", "Note", "Line", "Item"), audit());
    }
    /** The flag reverses the order of levels while retaining explicit detail deletes. */
    @Test
    void deletesParentsFirstWhenRequested() throws SQLException {
        tblItem.details().add(tblNote);
        store.execSql("insert into Note values(101,1)");
        var flagged = new TableSet(store, tblList, tblItem, EnumSet.of(TableSetFlags.NoCascadeDeletes));
        assertEquals(TableSetResultStatus.Success, flagged.delete(1).status());
        assertEquals(List.of("Item", "Line", "Note", "Part"), audit());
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

    //  ● Version validation
    /** Invalid explicit versions fail before clearing the previous item or publishing Start. */
    @Test
    void rejectsInvalidVersionsBeforePreparingLoad() {
        var versioned = new TableSet(store, tblList, tblItem, EnumSet.noneOf(TableSetFlags.class), "Stamp");
        versioned.addTransactionStageDeleteListener(args -> fail("Unexpected delete event"));
        assertEquals(TableSetResultStatus.Success, set.load(2).status());
        var previous = tblItem.currentRow();
        assertThrows(IllegalStateException.class, () -> set.delete(1, "12345678-1234-1234-1234-123456789abc"));
        for (String value : new String[]{null, "", " ", "1-2-3-4-5", "12345678123412341234123456789abc",
                "12345678-1234-1234-1234-123456789abz"}) {
            assertThrows(IllegalArgumentException.class, () -> versioned.delete(1, value));
        }
        assertSame(previous, tblItem.currentRow());
        assertTrue(stages.isEmpty());
    }
    /** The configured SELECT may hide a root that exists in storage. */
    @Test
    void rollsBackWhenSelectExcludesLockedItem() throws SQLException {
        tblItem.sqls().setSelectRowSql("select Id from Item where Id=:Id and Id=2");
        assertEquals(TableSetResultStatus.NotFound, set.delete(1).status());
        assertEquals(List.of("Start/Before", "Start/After", "Rollback/Before", "Rollback/After"), stages);
        assertEquals(0, tblItem.rowCount());
        assertEquals(2, store.integerResult("select count(*) from Item", -1));
    }
    /** A conflict raised after the transaction commits cannot reverse a confirmed deletion. */
    @Test
    void prioritizesConfirmedDelete() throws SQLException {
        set.addTransactionStageDeleteListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                throw new RowVersionConflictException("Item");
            }
        });
        assertEquals(TableSetResultStatus.AfterCommitFailed, set.delete(1).status());
        assertEquals(0, store.integerResult("select count(*) from Item where Id=1", -1));
    }

    //  ● Recovery
    /** A failed detail load rolls back Start writes and clears partially loaded tables. */
    @Test
    void preservesLoadFailure() throws SQLException {
        set.addTransactionStageDeleteListener(args -> {
            if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.After) {
                store.execSql(args.transaction(), "insert into Audit values ('Start')");
            }
        });
        tblLine.sqls().setSelectSql("select * from MissingTable");
        var result = set.delete(1);
        assertEquals(TableSetResultStatus.LoadFailed, result.status());
        assertEquals(1, result.id());
        assertInstanceOf(SQLException.class, result.exception());
        assertEquals(List.of("Start/Before", "Start/After", "Rollback/Before", "Rollback/After"), stages);
        assertTrue(audit().isEmpty());
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(0, tbl.rowCount());
            assertFalse(tbl.isLoadingData());
            assertFalse(tbl.eventsDisabled());
        }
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
    /** A veto before opening the transaction leaves the item empty without rollback events. */
    @Test
    void clearsWhenStartFails() throws SQLException {
        assertEquals(TableSetResultStatus.Success, set.load(2).status());
        set.addTransactionStageDeleteListener(args -> {
            throw new IllegalStateException("Start veto");
        });
        assertEquals(TableSetResultStatus.DeleteFailed, set.delete(1).status());
        assertEquals(List.of("Start/Before"), stages);
        assertEquals(0, tblItem.rowCount());
        assertTrue(audit().isEmpty());
        assertEquals(2, store.integerResult("select count(*) from Item", -1));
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
