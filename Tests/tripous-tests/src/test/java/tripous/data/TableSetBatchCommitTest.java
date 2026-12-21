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

/** Exercises batch transaction boundaries and confirmed progress with SQLite. */
class TableSetBatchCommitTest {
    private final MemTable tblList = new MemTable("List");
    private final MemTable tblItem = new MemTable("Customer");
    private final MemTable tblDetail = new MemTable("Address");
    private final List<String> stages = new ArrayList<>();
    private SqlStore store;
    private TableSet set;

    //  ● Fixtures
    /** Builds a versioned master with generated integer keys and a related table. */
    @BeforeEach
    void open(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("batch.db") + ";foreign_keys=true");
        store = new SqlStore(info);
        store.execSql("create table Customer(Id integer primary key, Name text not null, Version text not null)");
        store.execSql("create table Address(Id integer primary key, CustomerId integer not null references Customer(Id))");
        tblItem.addColumn(new DataColumn<>("Id", Integer.class));
        tblItem.addColumn(new DataColumn<>("Name", String.class));
        tblItem.addColumn(new DataColumn<>("Version", String.class));
        tblItem.initializeAutoInc();
        tblItem.sqls().setInsertRowSql("insert into Customer(Name, Version) values(:Name, :Version)");
        tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
        tblDetail.addColumn(new DataColumn<>("CustomerId", Integer.class));
        tblDetail.initializeAutoInc();
        tblDetail.sqls().setInsertRowSql("insert into Address(CustomerId) values(:CustomerId)");
        tblDetail.setDetailField("CustomerId");
        tblItem.details().add(tblDetail);
        set = new TableSet(store, tblList, tblItem, EnumSet.noneOf(TableSetFlags.class), "Version");
        set.addTransactionStageCommitListener(args -> stages.add(args.stage() + "/" + args.execTime()));
    }
    /** Releases work views. */
    @AfterEach
    void close() {
        tblDetail.close();
        tblItem.close();
        tblList.close();
    }
    /** Prepares one item with a name derived from the source iteration. */
    private boolean prepare(BatchCommitArgs args) {
        set.processInsert();
        tblItem.currentRow().set("Name", "Name" + args.counter());
        return true;
    }
    /** Uses a separate connection to count committed customers. */
    private int count() throws SQLException {
        return store.integerResult("select count(*) from Customer", -1);
    }
    /** Makes the selected insert succeed but its transaction fail at commit. */
    private void failCommitAt(int iteration) throws SQLException {
        store.execSql("create table Pending(CustomerId integer references Customer(Id) deferrable initially deferred)");
        store.execSql("create trigger InvalidReference after insert on Customer when new.Name='Name" + iteration
                + "' begin insert into Pending values(-1); end");
    }

    //  ● Arguments and progress
    /** A null preparation callback posts an item supplied by the caller. */
    @Test
    void validatesArgumentsAndPostsExistingItem() throws SQLException {
        assertThrows(NullPointerException.class, () -> set.commitBatch(null));
        assertThrows(NullPointerException.class, () -> new BatchCommitArgs(null, null));
        assertThrows(IllegalArgumentException.class, () -> new BatchCommitArgs(null, (a, id) -> false, 0));
        set.processInsert();
        tblItem.currentRow().set("Name", "Ready");
        var args = new BatchCommitArgs(null, (a, id) -> {
            assertEquals(1, id);
            assertEquals(0, a.counter());
            assertEquals(1, a.postCounter());
            assertEquals(0, count());
            return false;
        });
        assertEquals(300, args.transLimit());
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 1, 0, null), set.commitBatch(args));
        assertFalse(set.hasChanges());
        assertEquals(1, count());
    }
    /** The default limit groups a thousand posts into three full commits and a final hundred. */
    @Test
    void commitsThousandItemsWithDefaultLimit() throws SQLException {
        var counts = new ArrayList<Integer>();
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                counts.add(count());
            }
        });
        var args = new BatchCommitArgs(this::prepare, (a, id) -> a.counter() < 999);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 1000, 999, null), set.commitBatch(args));
        assertEquals(List.of(300, 600, 900, 1000), counts);
        assertEquals(1000, args.postCounter());
    }
    /** Skipped iterations preserve the last ID and never consume group capacity. */
    @Test
    void skipsIterationsAndCommitsPartialGroup() throws SQLException {
        var ids = new ArrayList<Object>();
        var counts = new ArrayList<Integer>();
        var args = new BatchCommitArgs(a -> a.counter() != 1 && prepare(a), (a, id) -> {
            ids.add(id);
            counts.add(count());
            return a.counter() < 3;
        }, 2);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 3, 3, null), set.commitBatch(args));
        assertEquals(List.of(1, 1, 2, 3), ids);
        assertEquals(List.of(0, 0, 2, 2), counts);
        assertEquals(3, count());
        assertEquals(3, args.postCounter());
        assertEquals(3, args.counter());
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After", "Post/Before",
                "Post/After", "Commit/Before", "Commit/After", "Start/Before", "Start/After",
                "Post/Before", "Post/After", "Commit/Before", "Commit/After"), stages);
    }
    /** A final skip is not the last committed iteration and cannot accept a different tree. */
    @Test
    void skipsTrailingItemWithoutAcceptingIt() {
        var args = new BatchCommitArgs(a -> {
            prepare(a);
            return a.counter() == 0;
        }, (a, id) -> a.counter() == 0);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 1, 0, null), set.commitBatch(args));
        assertEquals("Name1", tblItem.currentRow().get("Name"));
        assertTrue(set.hasChanges());
    }
    /** Reusing args resets both counters and last ID while preserving caller state. */
    @Test
    void reusesArgumentsAndSkipsEntireRun() throws SQLException {
        var args = new BatchCommitArgs(a -> {
            if (a.counter() == 0) {
                assertEquals(0, a.postCounter());
            }
            return Boolean.TRUE.equals(a.tag()) && prepare(a);
        }, (a, id) -> {
            if (Boolean.FALSE.equals(a.tag())) {
                assertNull(id);
            }
            return a.counter() < 1;
        });
        args.setTag(true);
        assertEquals(2, set.commitBatch(args).committedCount());
        stages.clear();
        args.setTag(false);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 0, -1, null), set.commitBatch(args));
        assertEquals(false, args.tag());
        assertTrue(stages.isEmpty());
        assertEquals(2, count());
    }
    /** Details follow each new master while the batch suppresses intermediate public changes. */
    @Test
    void postsTreesWithDetails() throws SQLException {
        var events = new ArrayList<DataRow>();
        tblItem.addCurrentRowChangedListener(change -> events.add(change.row()));
        var args = new BatchCommitArgs(a -> {
            assertTrue(events.isEmpty());
            assertTrue(tblDetail.eventsDisabled());
            prepare(a);
            var detail = tblDetail.addNewRow();
            assertEquals(tblItem.currentRow().get("Id"), detail.get("CustomerId"));
            return true;
        }, (a, id) -> {
            assertEquals(id, tblDetail.currentRow().get("CustomerId"));
            return a.counter() < 2;
        }, 2);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 3, 2, null), set.commitBatch(args));
        assertEquals(3, store.integerResult("select count(*) from Address A join Customer C on C.Id=A.CustomerId", -1));
        assertEquals(List.of(tblItem.currentRow()), events);
        assertFalse(tblDetail.eventsDisabled());
        assertFalse(set.hasChanges());
    }

    //  ● Errors and recovery
    /** Failure rolls back only the open group and restores the current temporary key and version. */
    @Test
    void retainsConfirmedProgressAndPendingEdits() throws SQLException {
        var args = new BatchCommitArgs(a -> {
            prepare(a);
            if (a.counter() == 3) {
                tblItem.currentRow().set("Name", null);
            }
            return true;
        }, (a, id) -> a.counter() < 4, 2);
        var result = set.commitBatch(args);
        assertEquals(BatchCommitStatus.Failed, result.status());
        assertInstanceOf(SQLException.class, result.exception());
        assertEquals(2, result.committedCount());
        assertEquals(1, result.lastCommittedIteration());
        assertEquals(3, args.postCounter());
        assertEquals(2, count());
        assertEquals(DataRowState.Added, tblItem.currentRow().state());
        assertNull(tblItem.currentRow().get("Version"));
        assertTrue((Integer) tblItem.currentRow().get("Id") < 0);
        assertFalse(tblItem.eventsDisabled());
        assertEquals("Rollback/After", stages.getLast());
    }
    /** A checked callback failure before the final commit reverses all generated assignments. */
    @Test
    void rollsBackWhenContinuationFailsInsideGroup() throws SQLException {
        var error = new SQLException("Stop");
        var args = new BatchCommitArgs(a -> {
            prepare(a);
            tblDetail.addNewRow();
            return true;
        }, (a, id) -> { throw error; });
        var result = set.commitBatch(args);
        assertEquals(new BatchCommitResult(BatchCommitStatus.Failed, 0, -1, error), result);
        assertEquals(0, count());
        assertEquals(-1, tblItem.currentRow().get("Id"));
        assertEquals(-1, tblDetail.currentRow().get("CustomerId"));
        assertNull(tblItem.currentRow().get("Version"));
    }
    /** A detail-only post restores the original master version and leaves the detail ready for retry. */
    @Test
    void restoresExistingItemAndRespectsOuterSuspension() throws SQLException {
        set.processInsert();
        tblItem.currentRow().set("Name", "Existing");
        assertEquals(TableSetResultStatus.Success, set.commit(false).status());
        var master = tblItem.currentRow();
        var original = master.get("Version");
        var detail = tblDetail.addNewRow();
        var temporaryId = detail.get("Id");
        var args = new BatchCommitArgs(null, (a, id) -> {
            assertNotEquals(original, master.get("Version"));
            throw new SQLException("Reject group");
        });
        tblItem.setEventsDisabled(true);
        try {
            assertEquals(BatchCommitStatus.Failed, set.commitBatch(args).status());
            assertTrue(tblItem.eventsDisabled());
            assertTrue(tblDetail.eventsDisabled());
            assertEquals(original, master.get("Version"));
            assertEquals(DataRowState.Unchanged, master.state());
            assertEquals(temporaryId, detail.get("Id"));
            assertEquals(DataRowState.Added, detail.state());
            assertEquals(original, store.stringResult("select Version from Customer"));
            assertEquals(0, store.integerResult("select count(*) from Address", -1));
        } finally {
            tblItem.setEventsDisabled(false);
        }
        assertEquals(BatchCommitStatus.Success, set.commitBatch(new BatchCommitArgs(null, (a, id) -> false)).status());
        assertEquals(1, store.integerResult("select count(*) from Address", -1));
    }
    /** Full groups commit before the continuation callback. */
    @Test
    void reportsContinuationFailureAfterCommit() throws SQLException {
        var error = new SQLException("After commit");
        var args = new BatchCommitArgs(this::prepare, (a, id) -> { throw error; }, 1);
        assertEquals(new BatchCommitResult(BatchCommitStatus.AfterCommitFailed, 1, 0, error), set.commitBatch(args));
        assertEquals(1, count());
        assertFalse(set.hasChanges());
    }
    /** Confirmed counters survive a failing commit notification. */
    @Test
    void reportsListenerFailureAfterCommit() throws SQLException {
        var error = new IllegalStateException("After commit");
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                throw error;
            }
        });
        var args = new BatchCommitArgs(this::prepare, (a, id) -> a.counter() < 3, 2);
        assertEquals(new BatchCommitResult(BatchCommitStatus.AfterCommitFailed, 2, 1, error), set.commitBatch(args));
        assertEquals(2, count());
        assertEquals("Commit/After", stages.getLast());
    }
    /** An exception from commit is reported conservatively even if SQLite permits rollback. */
    @Test
    void reportsFirstCommitAsUnknown() throws SQLException {
        failCommitAt(0);
        var args = new BatchCommitArgs(this::prepare, (a, id) -> false, 1);
        var result = set.commitBatch(args);
        assertEquals(BatchCommitStatus.TransactionOutcomeUnknown, result.status());
        assertInstanceOf(SQLException.class, result.exception());
        assertEquals(0, result.committedCount());
        assertEquals(-1, result.lastCommittedIteration());
        assertEquals(0, count());
    }
    /** Only confirmed groups contribute to progress after a later commit throws. */
    @Test
    void reportsLaterCommitAsUnknown() throws SQLException {
        failCommitAt(2);
        var args = new BatchCommitArgs(this::prepare, (a, id) -> a.counter() < 2, 2);
        var result = set.commitBatch(args);
        assertEquals(BatchCommitStatus.TransactionOutcomeUnknown, result.status());
        assertEquals(2, result.committedCount());
        assertEquals(1, result.lastCommittedIteration());
        assertEquals(3, args.postCounter());
        assertEquals(2, count());
        assertEquals(DataRowState.Added, tblItem.currentRow().state());
    }
}
