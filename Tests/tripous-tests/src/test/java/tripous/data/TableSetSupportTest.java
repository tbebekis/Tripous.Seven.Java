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
import tripous.ExecTime;
import tripous.TripousRuntimeException;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the table set contracts independently of the posting coordinator. */
class TableSetSupportTest {
    //  ● Fixtures
    /** Creates two tables on disk so a new connection can verify the transaction outcome. */
    private static SqlStore createStore(Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("events.db"));
        var store = new SqlStore(info);
        store.execSql("create table Item (Id integer primary key)");
        store.execSql("create table Audit (ItemId integer primary key)");
        return store;
    }

    //  ● Enum compatibility
    /** None represents an empty mask and the gap in the C# table flags remains reserved. */
    @Test
    void preservesFlagBits() {
        assertTrue(ExecTime.fromMask(0).isEmpty());
        assertEquals(0, ExecTime.toMask(EnumSet.of(ExecTime.None)));
        assertEquals(1, ExecTime.Before.value());
        assertEquals(2, ExecTime.During.value());
        assertEquals(4, ExecTime.After.value());
        var times = EnumSet.of(ExecTime.Before, ExecTime.After);
        assertEquals(5, ExecTime.toMask(times));
        assertEquals(times, ExecTime.fromMask(5));
        assertThrows(IllegalArgumentException.class, () -> ExecTime.fromMask(8));

        assertTrue(TableSetFlags.fromMask(0).isEmpty());
        assertEquals(0, TableSetFlags.toMask(EnumSet.of(TableSetFlags.None)));
        assertEquals(1, TableSetFlags.GenerateSql.value());
        assertEquals(4, TableSetFlags.NoCascadeDeletes.value());
        var flags = EnumSet.of(TableSetFlags.GenerateSql, TableSetFlags.NoCascadeDeletes);
        assertEquals(5, TableSetFlags.toMask(flags));
        assertEquals(flags, TableSetFlags.fromMask(5));
        assertThrows(IllegalArgumentException.class, () -> TableSetFlags.fromMask(7));
    }
    /** Stage and outcome codes match the corresponding C# declarations. */
    @Test
    void preservesStageAndStatusCodes() {
        var stages = List.of(TransactionStage.Start, TransactionStage.Post, TransactionStage.Commit,
                TransactionStage.Rollback);
        for (int i = 0; i < stages.size(); i++) {
            assertEquals(i, stages.get(i).value());
        }
        var statuses = List.of(TableSetResultStatus.Success, TableSetResultStatus.ListSelectSqlEmpty,
                TableSetResultStatus.ListSelectFailed, TableSetResultStatus.ListSaveFailed,
                TableSetResultStatus.InvalidId, TableSetResultStatus.NotFound, TableSetResultStatus.LoadFailed,
                TableSetResultStatus.CommitFailed, TableSetResultStatus.DeleteFailed,
                TableSetResultStatus.AfterCommitFailed, TableSetResultStatus.RowVersionConflict);
        for (int i = 0; i < statuses.size(); i++) {
            assertEquals(i, statuses.get(i).value());
        }
        var batches = List.of(BatchCommitStatus.Success, BatchCommitStatus.Failed,
                BatchCommitStatus.TransactionOutcomeUnknown, BatchCommitStatus.AfterCommitFailed);
        for (int i = 0; i < batches.size(); i++) {
            assertEquals(i, batches.get(i).value());
        }
    }

    //  ● Results
    /** A post-commit failure can carry the saved key even though subsequent work failed. */
    @Test
    void retainsItemIdAndListCount() {
        var list = new TableSetResult(TableSetResultStatus.Success, null, null, 12);
        assertEquals(12, list.rowCount());
        assertNull(list.exception());
        assertNull(list.id());
        var error = new SQLException("Reload failed");
        var result = new TableSetResult(TableSetResultStatus.AfterCommitFailed, 17L, error);
        assertEquals(TableSetResultStatus.AfterCommitFailed, result.status());
        assertEquals(17L, result.id());
        assertSame(error, result.exception());
        assertEquals(0, result.rowCount());
        assertThrows(NullPointerException.class, () -> new TableSetResult(null, null, null));
    }
    /** Version conflicts retain structured diagnostics and the original exception. */
    @Test
    void reportsRowVersionConflict() {
        var error = new RowVersionConflictException("Item");
        var result = new TableSetResult(TableSetResultStatus.RowVersionConflict, "A1", error);
        assertSame(error, result.exception());
        assertInstanceOf(TripousRuntimeException.class, result.exception());
        assertEquals("Item", error.data().get("tableName"));
        assertTrue(error.getMessage().contains("Item"));
        assertEquals("A1", result.id());
    }
    /** Confirmed progress remains available when the next transaction's outcome is unknown. */
    @Test
    void distinguishesBatchProgressFromIteration() {
        var empty = new BatchCommitResult(BatchCommitStatus.Success, 0, -1, null);
        assertEquals(-1, empty.lastCommittedIteration());
        var error = new SQLException("Commit interrupted");
        var result = new BatchCommitResult(BatchCommitStatus.TransactionOutcomeUnknown, 3, 5, error);
        assertEquals(BatchCommitStatus.TransactionOutcomeUnknown, result.status());
        assertEquals(3, result.committedCount());
        assertEquals(5, result.lastCommittedIteration());
        assertSame(error, result.exception());
        assertThrows(NullPointerException.class, () -> new BatchCommitResult(null, 0, -1, null));
    }

    //  ● Transaction listeners
    /** Delete notifications can precede the creation of a context and still identify the row. */
    @Test
    void permitsStartBeforeWithoutTransaction() throws SQLException {
        var store = new SqlStore(new DbConnectionInfo());
        ITransactionListener listener = args -> {
            assertSame(store, args.store());
            assertNull(args.transaction());
            assertEquals(TransactionStage.Start, args.stage());
            assertEquals(ExecTime.Before, args.execTime());
            assertEquals("A1", args.rowId());
        };
        listener.handle(new TransactionEventArgs(store, null, TransactionStage.Start, ExecTime.Before, "A1"));
    }
    /** A post listener sees the caller's uncommitted row and both writes commit together. */
    @Test
    void commitsListenerWorkWithCaller(@TempDir Path directory) throws SQLException {
        var store = createStore(directory);
        ITransactionListener listener = args -> {
            assertNull(args.rowId());
            assertTrue(args.transaction().isActive());
            assertEquals(1, args.store().execSql(args.transaction(), "insert into Audit select Id from Item"));
        };
        store.execSql(context -> {
            store.execSql(context, "insert into Item values (7)");
            listener.handle(new TransactionEventArgs(store, context, TransactionStage.Post, ExecTime.After, null));
            assertTrue(context.isActive());
        });
        assertEquals(7, store.integerResult("select Id from Item", -1));
        assertEquals(7, store.integerResult("select ItemId from Audit", -1));
    }
    /** The checked SQL error escapes the listener and rolls back both prior writes. */
    @Test
    void rollsBackCallerAndListenerOnSqlFailure(@TempDir Path directory) throws SQLException {
        var store = createStore(directory);
        ITransactionListener listener = args -> {
            assertEquals(1, args.store().execSql(args.transaction(), "insert into Audit values (7)"));
            args.store().execSql(args.transaction(), "insert into Audit values (7)");
        };
        assertThrows(SQLException.class, () -> store.execSql(context -> {
            store.execSql(context, "insert into Item values (7)");
            listener.handle(new TransactionEventArgs(store, context, TransactionStage.Post, ExecTime.After, null));
        }));
        assertEquals(0, store.integerResult("select count(*) from Item", -1));
        assertEquals(0, store.integerResult("select count(*) from Audit", -1));
    }
}
