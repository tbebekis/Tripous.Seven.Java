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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tripous.ExecTime;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises batch callbacks, confirmed group progress and source-table imports. */
class DataModuleBatchTest {
    private final String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    private final String series = "TPS" + suffix;
    private final String items = "TPI" + suffix;
    private final String lines = "TPL" + suffix;
    private final String previousTable = DbConfig.sysNumberSeriesTableName();
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private SqlStore store;

    //  ● Fixtures
    /** Defines a private local database and a main table with string keys. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Batch" + suffix);
        info.setConnectionString("Database=" + directory.resolve("batch.db") + ";foreign_keys=true");
        definition.setName("Orders");
        definition.setConnectionName(info.name());
        definition.table().setName(items);
        definition.table().addStringId();
        definition.table().addString("Caption", 40);
    }
    /** Releases the temporary connection and its cached metadata. */
    @AfterEach
    void restore() {
        DbConfig.setSysNumberSeriesTableName(previousTable);
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Reads the committed table size using a separate connection. */
    private int count(String table) throws SQLException {
        return store.integerResult("select count(*) from " + table, -1);
    }
    /** Creates the SQLite main table with one database-managed field. */
    private void createLocalTable() throws SQLException {
        Db.connections().add(info);
        store = new SqlStore(info);
        store.execSql("create table " + items + " (Id text primary key, Caption text not null,"
                + " Managed text default 'server', ModifiedAt datetime)");
    }

    //  ● Callback contract
    /** Skipped iterations see the same arguments but do not trigger preparation or validation. */
    @Test
    void checksOnlyRequestedPosts() throws SQLException {
        createLocalTable();
        definition.table().addDateTime("ModifiedAt");
        var calls = new ArrayList<String>();
        var callbacks = new ArrayList<BatchCommitArgs>();
        try (var module = new DataModule() {
            //  ● Batch hooks
            /** Supplies a final edit before validation. */
            @Override
            protected void endEdit() {
                assertTrue(isCommitting());
                calls.add("end");
                currentRow().set("Caption", "Final");
                currentRow().set("ModifiedAt", null);
            }
            /** Confirms the audit pass follows the final edit. */
            @Override
            protected void setAuditValues() throws SQLException {
                if (!isInserting()) {
                    calls.add("audit");
                }
                super.setAuditValues();
            }
            /** Checks the values that the table set will post. */
            @Override
            public void checkCanCommit(boolean reselect) {
                assertFalse(reselect);
                assertTrue(isCommitting());
                assertEquals("Final", currentRow().get("Caption"));
                assertNotNull(currentRow().get("ModifiedAt"));
                calls.add("check");
            }
            /** Records each confirmed transaction. */
            @Override
            protected void tableSetTransactionStageCommit(TransactionEventArgs args) {
                assertTrue(isCommitting());
                if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                    calls.add("commit");
                }
            }
            /** Prepares the final stored value after validation. */
            @Override
            protected void committing(boolean reselect) {
                assertFalse(reselect);
                assertTrue(isCommitting());
                calls.add("committing");
                currentRow().set("Caption", "Prepared");
            }
            /** A batch bypasses the single-item after hook. */
            @Override
            protected void committed(boolean reselect, Object rowId) {
                fail("Unexpected single-item committed hook");
            }
        }) {
            module.initialize(definition);
            var args = new BatchCommitArgs(a -> {
                callbacks.add(a);
                assertTrue(module.isCommitting());
                assertEquals("caller", a.tag());
                calls.add("before" + a.counter() + "/" + a.postCounter());
                if (a.counter() == 1) {
                    return false;
                }
                module.insert();
                return true;
            }, (a, id) -> {
                callbacks.add(a);
                assertTrue(module.isCommitting());
                assertNotNull(id);
                calls.add("after" + a.counter() + "/" + a.postCounter());
                return a.counter() < 2;
            }, 2);
            args.setTag("caller");
            var result = module.commitBatch(args);
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 2, 2, null), result);
            callbacks.forEach(callback -> assertSame(args, callback));
            assertEquals(List.of("before0/0", "end", "audit", "check", "committing", "after0/1", "before1/1", "after1/1",
                    "before2/1", "end", "audit", "check", "committing", "commit", "after2/2"), calls);
            assertEquals(2, count(items + " where Caption = 'Prepared'"));
            assertEquals(2, args.counter());
            assertEquals(2, args.postCounter());
            assertFalse(module.isCommitting());
            assertEquals(DataMode.Edit, module.state());
            assertNull(module.lastCommittedId());
            assertNull(module.lastTableSetResult());
        }
    }
    /** A run with no posts returns empty progress and keeps the previous single-item outcome. */
    @Test
    void skipsEntireRunAndPreservesPreviousResult() throws SQLException {
        createLocalTable();
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "First");
            var id = module.commit(false);
            var previous = module.lastTableSetResult();
            var args = new BatchCommitArgs(a -> false, (a, last) -> {
                assertNull(last);
                return a.counter() < 2;
            });
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 0, -1, null), module.commitBatch(args));
            assertEquals(2, args.counter());
            assertEquals(0, args.postCounter());
            assertSame(previous, module.lastTableSetResult());
            assertEquals(id, module.lastCommittedId());
            assertEquals(1, count(items));
            assertEquals(DataMode.Edit, module.state());
            assertFalse(module.isCommitting());
        }
    }
    /** Required field validation rolls back preceding inserts in the current group. */
    @Test
    void rejectsBlankBatchValue() throws SQLException {
        createLocalTable();
        definition.table().getField("Caption").addFlags(FieldFlags.Required);
        try (var module = definition.create()) {
            var source = new DataTable();
            source.addColumn(new DataColumn<>("Caption", String.class));
            source.loadRow("First");
            source.loadRow("   ");
            var result = module.batchInsert(source);
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertInstanceOf(TripousBusinessException.class, result.exception());
            assertEquals(0, count(items));
        }
    }
    /** Validation failures are returned and roll back earlier posts in the same group. */
    @Test
    void returnsCheckedValidationFailure() throws SQLException {
        createLocalTable();
        var error = new SQLException("Denied");
        try (var module = new DataModule() {
            //  ● Batch checks
            /** Rejects the second prepared item. */
            @Override
            public void checkCanCommit(boolean reselect) throws SQLException {
                if ("Blocked".equals(currentRow().get("Caption"))) {
                    throw error;
                }
            }
        }) {
            module.initialize(definition);
            var args = new BatchCommitArgs(a -> {
                module.insert();
                module.currentRow().set("Caption", a.counter() == 0 ? "First" : "Blocked");
                return true;
            }, (a, id) -> a.counter() == 0);
            var result = module.commitBatch(args);
            assertEquals(new BatchCommitResult(BatchCommitStatus.Failed, 0, -1, error), result);
            assertEquals(1, args.counter());
            assertEquals(1, args.postCounter());
            assertFalse(module.isCommitting());
            assertEquals(0, count(items));
            assertEquals("Blocked", module.currentRow().get("Caption"));
        }
    }
    /** A preparation failure rolls back only the open group and keeps confirmed progress. */
    @Test
    void rollsBackGroupOnCommittingFailure() throws SQLException {
        createLocalTable();
        var error = new SQLException("Invalid item");
        try (var module = new DataModule() {
            //  ● Batch hooks
            /** Rejects the second item of the second group. */
            @Override
            protected void committing(boolean reselect) throws SQLException {
                if ("Item3".equals(currentRow().get("Caption"))) {
                    throw error;
                }
            }
        }) {
            module.initialize(definition);
            var args = new BatchCommitArgs(a -> {
                module.insert();
                module.currentRow().set("Caption", "Item" + a.counter());
                return true;
            }, (a, id) -> a.counter() < 3, 2);
            var result = module.commitBatch(args);
            assertEquals(new BatchCommitResult(BatchCommitStatus.Failed, 2, 1, error), result);
            assertEquals(3, args.counter());
            assertEquals(3, args.postCounter());
            assertFalse(module.isCommitting());
            assertEquals(2, count(items));
            assertEquals(2, count(items + " where Caption in ('Item0', 'Item1')"));
        }
    }
    /** Imports prepare the destination rows without changing the source. */
    @Test
    void preparesImportedItems() throws SQLException {
        createLocalTable();
        try (var module = new DataModule() {
            //  ● Batch hooks
            /** Computes a stored value for each imported row. */
            @Override
            protected void committing(boolean reselect) {
                assertFalse(reselect);
                currentRow().set("Caption", "Saved " + currentRow().get("Caption"));
            }
        }; var tblSource = new DataTable()) {
            module.initialize(definition);
            tblSource.addColumn(new DataColumn<>("Caption", String.class));
            tblSource.addRow("A");
            tblSource.addRow("B");
            tblSource.acceptChanges();
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 2, 1, null), module.batchInsert(tblSource));
            assertEquals(2, count(items + " where Caption in ('Saved A', 'Saved B')"));
            assertEquals(List.of("A", "B"), tblSource.rows().stream().map(row -> row.get("Caption")).toList());
            assertTrue(tblSource.rows().stream().allMatch(row -> row.state() == DataRowState.Unchanged));
        }
    }
    /** The continuation callback can fail after a full group has already committed. */
    @Test
    void reportsAfterCommitFailure() throws SQLException {
        createLocalTable();
        try (var module = definition.create()) {
            module.insert();
            module.currentRow().set("Caption", "Saved");
            var error = new SQLException("Continuation");
            var result = module.commitBatch(new BatchCommitArgs(null, (a, id) -> {
                throw error;
            }, 1));
            assertEquals(new BatchCommitResult(BatchCommitStatus.AfterCommitFailed, 1, 0, error), result);
            assertEquals(1, count(items));
            assertFalse(module.isCommitting());
            assertEquals(DataMode.Edit, module.state());
        }
    }
    /** A deferred constraint fails during the second commit, preserving the first confirmed group. */
    @Test
    void preservesProgressWhenCommitOutcomeIsUnknown() throws SQLException {
        createLocalTable();
        store.execSql("create table Pending(ParentId text references " + items + "(Id) deferrable initially deferred)");
        store.execSql("create trigger InvalidParent after insert on " + items + " when new.Caption='Fail'"
                + " begin insert into Pending values ('missing'); end");
        try (var module = definition.create()) {
            var args = new BatchCommitArgs(a -> {
                module.insert();
                module.currentRow().set("Caption", a.counter() == 2 ? "Fail" : "OK");
                return true;
            }, (a, id) -> a.counter() < 2, 2);
            var result = module.commitBatch(args);
            assertEquals(BatchCommitStatus.TransactionOutcomeUnknown, result.status());
            assertInstanceOf(SQLException.class, result.exception());
            assertEquals(2, result.committedCount());
            assertEquals(1, result.lastCommittedIteration());
            assertEquals(3, args.postCounter());
            assertEquals(2, count(items));
            assertEquals(DataRowState.Added, module.currentRow().state());
        }
    }

    //  ● Source imports
    /** Rejects invalid input before execution, but permits an empty source regardless of column types. */
    @Test
    void validatesSourceBeforePosting() throws SQLException {
        createLocalTable();
        try (var module = new DataModule(); var tblSource = new DataTable()) {
            assertThrows(IllegalStateException.class, () -> module.batchInsert(tblSource));
            module.initialize(definition);
            assertThrows(NullPointerException.class, () -> module.batchInsert(null));
            assertThrows(NullPointerException.class, () -> module.commitBatch(null));
            assertThrows(IllegalArgumentException.class, () -> module.batchInsert(module.itemTable()));
            tblSource.addColumn(new DataColumn<>("Caption", Integer.class));
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 0, -1, null), module.batchInsert(tblSource));
            tblSource.addRow(42);
            assertThrows(IllegalArgumentException.class, () -> module.batchInsert(tblSource));
            assertEquals(DataMode.None, module.state());
            assertEquals(0, count(items));
        }
    }
    /** Rejects a populated detail and an empty descendant without disturbing pending edits. */
    @Test
    void rejectsItemTreeSources() throws SQLException {
        createLocalTable();
        var line = definition.table().addDetail(lines, "Id", "OrderId");
        line.addStringId();
        line.addString("OrderId", 40);
        line.addString("Caption", 40);
        var part = line.addDetail("Parts", "Id", "LineId");
        part.addStringId();
        part.addString("LineId", 40);
        try (var module = definition.create()) {
            module.insert();
            var item = module.currentRow();
            var tblLines = module.getTable(lines);
            var tblParts = module.getTable("Parts");
            var row = tblLines.addNewRow();
            row.set("Caption", "Pending");
            assertThrows(IllegalArgumentException.class, () -> module.batchInsert(tblParts));
            assertThrows(IllegalArgumentException.class, () -> module.batchInsert(tblLines));
            assertSame(item, module.currentRow());
            assertSame(row, tblLines.currentRow());
            assertEquals("Pending", row.get("Caption"));
            assertEquals(DataRowState.Added, row.state());
            assertEquals(DataMode.Insert, module.state());
            assertEquals(0, count(items));
            try (var tblIndependent = tblLines.clone()) {
                assertEquals(BatchCommitStatus.Success, module.batchInsert(tblIndependent).status());
            }
        }
    }
    /** An existing edit survives the first insert check. */
    @Test
    void preservesUnsavedItem() throws SQLException {
        createLocalTable();
        try (var module = definition.create(); var tblSource = new DataTable()) {
            module.insert();
            var row = module.currentRow();
            row.set("Caption", "Pending");
            tblSource.addColumn(new DataColumn<>("Caption", String.class));
            tblSource.addRow("Import");
            var result = module.batchInsert(tblSource);
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertInstanceOf(IllegalStateException.class, result.exception());
            assertEquals(0, result.committedCount());
            assertSame(row, module.currentRow());
            assertEquals("Pending", row.get("Caption"));
            assertEquals(0, count(items));
        }
    }
    /** Non-native and excluded columns are skipped even when their source types differ. */
    @Test
    void skipsExcludedFields() throws SQLException {
        createLocalTable();
        definition.table().addString("Managed").setFlags(FieldFlags.NoInsertUpdate);
        definition.table().addString("TransientValue").setFlags(FieldFlags.Extra);
        try (var module = definition.create(); var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Caption", String.class));
            tblSource.addColumn(new DataColumn<>("Managed", Integer.class));
            tblSource.addColumn(new DataColumn<>("TransientValue", Integer.class));
            tblSource.addRow("Import", 1, 2);
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 1, 0, null), module.batchInsert(tblSource));
            assertEquals("server", store.stringResult("select Managed from " + items));
            assertNull(module.currentRow().get("TransientValue"));
        }
    }
    /** The failed 301st row leaves the first 300 committed and the input untouched. */
    @Test
    void usesDefaultTransactionLimit() throws SQLException {
        createLocalTable();
        try (var module = definition.create(); var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Caption", String.class));
            for (int i = 0; i < 300; i++) {
                tblSource.addRow("Order" + i);
            }
            tblSource.addEmptyRow();
            var result = module.batchInsert(tblSource);
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertEquals(300, result.committedCount());
            assertEquals(299, result.lastCommittedIteration());
            assertEquals(300, count(items));
            assertEquals(301, tblSource.rowCount());
            assertTrue(tblSource.rows().stream().allMatch(row -> row.state() == DataRowState.Added));
        }
    }

    //  ● Provider integration
    /** Saves complete trees and imports a separate source through the same module contract. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void postsGroups(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        store = new SqlStore(info);
        DbConfig.setSysNumberSeriesTableName(series);
        definition.setCodeProvider("P" + suffix);
        definition.setRowVersionFieldName("Stamp");
        definition.table().addString("Code", 40).addFlags(FieldFlags.Required);
        definition.table().addString("Stamp", 36).addFlags(FieldFlags.Required);
        var detail = definition.table().addDetail(lines, "Id", "ParentId");
        detail.addStringId();
        detail.addString("ParentId", 40);
        detail.addString("Caption", 40);
        var provider = DataRegistry.addCodeProvider(definition.codeProvider());
        try {
            store.createTable("create table " + series + " (Code @NVARCHAR(40) primary key, Pattern @NVARCHAR(64),"
                    + " ResetPeriodId integer, NextNumber integer, LastResetValue @NVARCHAR(16), IsActive integer)");
            try {
                store.execSql("insert into " + series + " values (:Code, 'B-{XXXX}', 0, 1, null, 1)",
                        new SqlParams().add("Code", provider.name()));
                checkVersionedOrders();
            } finally {
                store.execSql("drop table " + series);
            }
        } finally {
            DataRegistry.codeProviders().remove(provider);
        }
    }
    /** Enforces the parent link and fails the last line after its parent has been posted. */
    private void checkVersionedOrders() throws SQLException {
        store.createTable("create table " + items + " (Id @NVARCHAR(40) primary key, Caption @NVARCHAR(40) not null,"
                + " Code @NVARCHAR(40) not null unique, Stamp @NVARCHAR(36) not null)");
        try {
            store.createTable("create table " + lines + " (Id @NVARCHAR(40) primary key, ParentId @NVARCHAR(40) not null,"
                    + " Caption @NVARCHAR(40) not null, foreign key (ParentId) references " + items + "(Id))");
            try {
                checkFailedGroup();
                checkSourceImport();
            } finally {
                store.execSql("drop table " + lines);
            }
        } finally {
            store.execSql("drop table " + items);
        }
    }
    /** Only the first pair survives a failed second group, including detail rows and number reservations. */
    private void checkFailedGroup() throws SQLException {
        try (var module = definition.create()) {
            var args = new BatchCommitArgs(a -> {
                module.insert();
                module.currentRow().set("Caption", "Order" + a.counter());
                var line = module.getTable(lines).addNewRow();
                if (a.counter() != 3) {
                    line.set("Caption", "Line" + a.counter());
                }
                return true;
            }, (a, id) -> a.counter() < 3, 2);
            var result = module.commitBatch(args);
            assertEquals(BatchCommitStatus.Failed, result.status());
            assertInstanceOf(SQLException.class, result.exception());
            assertEquals(2, result.committedCount());
            assertEquals(1, result.lastCommittedIteration());
            assertEquals(3, args.counter());
            assertEquals(3, args.postCounter());
            assertFalse(module.isCommitting());
            assertEquals(DataMode.Insert, module.state());
            assertEquals("Order3", module.currentRow().get("Caption"));
            assertNull(module.currentRow().get("Code"));
            assertNull(module.currentRow().get("Stamp"));
            assertEquals(2, count(items));
            assertEquals(2, count(lines));
            assertEquals(3, store.integerResult("select NextNumber from " + series, -1));
            assertEquals(2, store.integerResult("select count(*) from " + items + " M join " + lines
                    + " D on M.Id=D.ParentId where M.Code in ('B-0001','B-0002')", -1));
        }
    }
    /** Manual codes do not consume numbers, and source versions and row states remain intact. */
    private void checkSourceImport() throws SQLException {
        try (var module = definition.create(); var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Id", String.class));
            tblSource.addColumn(new DataColumn<>("caption", String.class));
            tblSource.addColumn(new DataColumn<>("Code", String.class));
            tblSource.addColumn(new DataColumn<>("Stamp", String.class));
            tblSource.addColumn(new DataColumn<>("Ignored", Integer.class));
            tblSource.addRow("A", "Manual", "MANUAL", "source", 1);
            tblSource.addRow("B", "Generated", null, "source", 2);
            var result = module.batchInsert(tblSource);
            assertEquals(new BatchCommitResult(BatchCommitStatus.Success, 2, 1, null), result);
            assertEquals(DataMode.Edit, module.state());
            assertEquals(4, count(items));
            assertEquals(4, store.integerResult("select NextNumber from " + series, -1));
            assertEquals("MANUAL", store.stringResult("select Code from " + items + " where Id='A'"));
            assertEquals("B-0003", store.stringResult("select Code from " + items + " where Id='B'"));
            assertEquals("Generated", store.stringResult("select Caption from " + items + " where Id='B'"));
            try (var tblSaved = store.select("select Stamp from " + items)) {
                for (var row : tblSaved.rows()) {
                    UUID.fromString((String) row.get("Stamp"));
                }
            }
            assertEquals(2, tblSource.rowCount());
            assertEquals("MANUAL", tblSource.rows().getFirst().get("Code"));
            assertNull(tblSource.rows().getLast().get("Code"));
            for (var row : tblSource.rows()) {
                assertEquals(DataRowState.Added, row.state());
                assertEquals("source", row.get("Stamp"));
            }
        }
    }
}
