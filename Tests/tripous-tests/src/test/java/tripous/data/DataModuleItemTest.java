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
import tripous.AppUser;
import tripous.ExecTime;
import tripous.UserContext;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises the synchronous item lifecycle, including confirmed and rolled back deletions. */
class DataModuleItemTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();

    /** Records state and operation flags at each application extension point. */
    private static class RecordingModule extends DataModule {
        private final List<String> calls = new ArrayList<>();

        //  ● Checks
        /** Checks run before the corresponding operation starts. */
        @Override
        public void checkCanInsert() throws SQLException {
            assertFalse(isInserting());
            assertNull(lastTableSetResult());
            super.checkCanInsert();
        }
        /** Checks run before loading the requested key. */
        @Override
        public void checkCanEdit(Object rowId) throws SQLException {
            assertFalse(isEditing());
            assertNull(lastTableSetResult());
            super.checkCanEdit(rowId);
        }
        /** Checks run before reloading the deletion target. */
        @Override
        public void checkCanDelete(Object rowId) throws SQLException {
            assertFalse(isDeleting());
            assertNull(lastTableSetResult());
            super.checkCanDelete(rowId);
        }

        //  ● Hooks
        /** Captures the previous mode. */
        @Override
        protected void inserting() {
            assertTrue(isInserting());
            calls.add("inserting:" + state());
        }
        /** Assigns a main row default while the mode is still None. */
        @Override
        protected void setDefaultValues() {
            assertTrue(isInserting());
            currentRow().set("Caption", "Default");
            calls.add("defaults:" + state());
        }
        /** Records audit timing relative to defaults and insert mode. */
        @Override
        protected void setAuditValues() throws SQLException {
            assertTrue(isInserting());
            calls.add("audit:" + state());
            super.setAuditValues();
        }
        /** Records the prepared item mode. */
        @Override
        protected void inserted() {
            assertTrue(isInserting());
            calls.add("inserted:" + state());
        }
        /** Captures the previous mode before loading. */
        @Override
        protected void editing(Object rowId) {
            assertTrue(isEditing());
            calls.add("editing:" + state());
        }
        /** Observes the successfully loaded key. */
        @Override
        protected void edited(Object rowId) {
            assertTrue(isEditing());
            assertEquals(rowId, lastEditedId());
            calls.add("edited:" + state());
        }
        /** Captures the previous mode before deletion. */
        @Override
        protected void deleting(Object rowId) {
            assertTrue(isDeleting());
            calls.add("deleting:" + state());
        }
        /** Observes a completed deletion. */
        @Override
        protected void deleted(Object rowId) {
            assertTrue(isDeleting());
            assertEquals(rowId, lastDeletedId());
            calls.add("deleted:" + state());
        }
    }

    //  ● Fixtures
    /** Defines the same string key on every provider. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Item" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("item.db"));
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Caption", 40);
    }
    /** Releases only registrations owned by this test. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Declares a child with the same parent link at each level. */
    private static TableDef child(TableDef parent, String name) {
        var detail = parent.addDetail(name, "Id", "ParentId");
        detail.addStringId();
        detail.addString("ParentId", 40);
        detail.addString("Caption", 40);
        return detail;
    }
    /** Populates a tree with two branches and an independent second item. */
    private static void populate(SqlStore store, String root, String detail, String leaf) throws SQLException {
        store.execSql("insert into " + root + " values ('C1','First')");
        store.execSql("insert into " + root + " values ('C2','Second')");
        store.execSql("insert into " + detail + " values ('A1','C1','Athens')");
        store.execSql("insert into " + detail + " values ('A2','C1','Patras')");
        store.execSql("insert into " + detail + " values ('A3','C2','Rome')");
        store.execSql("insert into " + leaf + " values ('P1','A1','Home')");
        store.execSql("insert into " + leaf + " values ('P2','A2','Office')");
        store.execSql("insert into " + leaf + " values ('P3','A3','Mobile')");
    }

    /** Seeds the local fixture for operations requiring an existing item. */
    private SqlStore seed() throws SQLException {
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer(Id text primary key, Caption text)");
        store.execSql("insert into Customer values ('C1','First'), ('C2','Second')");
        return store;
    }

    //  ● Item lifecycle
    /** Hooks see the old mode before preparation and the final mode after success. */
    @Test
    void invokesHooksAndKeepsListChangesSeparate() throws SQLException {
        seed();
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            module.listSelect("select * from Customer");
            var listRow = module.listTable().rows().getFirst();
            listRow.set("Caption", "List edit");
            assertFalse(module.hasChanges());
            assertTrue(module.edit("C1"));
            module.insert();
            assertEquals("Default", module.currentRow().get("Caption"));
            assertNull(module.lastTableSetResult());
            assertTrue(module.hasChanges());
            assertThrows(IllegalStateException.class, module::insert);
            assertFalse(module.isInserting());
            module.cancel();
            assertEquals(DataMode.None, module.state());
            assertNull(module.currentRow());
            assertFalse(module.hasChanges());
            assertTrue(module.edit("C2"));
            module.delete("C1");
            assertFalse(module.isEditing());
            assertFalse(module.isDeleting());
            assertEquals("C2", module.lastEditedId());
            assertEquals("C1", module.lastDeletedId());
            assertEquals("List edit", listRow.get("Caption"));
            assertTrue(module.listTable().hasChanges());
            assertEquals(List.of("editing:None", "edited:Edit", "inserting:Edit", "defaults:None",
                    "audit:None", "inserted:Insert", "editing:None", "edited:Edit", "deleting:Edit",
                    "deleted:None"), module.calls);
        }
    }
    /** Missing and invalid keys clear the current tree without replacing successful IDs. */
    @Test
    void distinguishesMissingItemsAndLoadFailures() throws SQLException {
        var store = seed();
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            assertTrue(module.edit("C1"));
            assertFalse(module.edit(null));
            assertEquals(TableSetResultStatus.InvalidId, module.lastTableSetResult().status());
            assertFalse(module.edit("missing"));
            assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
            assertNull(module.id());
            module.delete("C2");
            module.delete("missing");
            assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
            module.delete(" ");
            assertEquals(TableSetResultStatus.InvalidId, module.lastTableSetResult().status());
            assertEquals("deleting:None", module.calls.getLast());
            store.execSql("drop table Customer");
            var error = assertThrows(SQLException.class, () -> module.edit("C1"));
            assertSame(error, module.lastTableSetResult().exception());
            assertEquals(TableSetResultStatus.LoadFailed, module.lastTableSetResult().status());
            assertFalse(module.isEditing());
            assertThrows(SQLException.class, () -> module.delete("C1"));
            assertEquals(TableSetResultStatus.LoadFailed, module.lastTableSetResult().status());
            assertFalse(module.isDeleting());
            assertEquals("C1", module.lastEditedId());
            assertEquals("C2", module.lastDeletedId());
            assertEquals(DataMode.None, module.state());
            assertNull(module.currentRow());
        }
    }
    /** Cancel does nothing in None and keeps the previous operation result intact. */
    @Test
    void cancelInNonePreservesPendingRows() throws SQLException {
        seed();
        try (var module = definition.create()) {
            module.listSelect("select * from Customer");
            var result = module.lastTableSetResult();
            var row = module.itemTable().addNewRow();
            module.cancel();
            assertSame(row, module.currentRow());
            assertTrue(module.hasChanges());
            assertSame(result, module.lastTableSetResult());
        }
    }

    //  ● Audit fields
    /** A missing user aborts preparation. Existing creation values survive a later update. */
    @Test
    void stampsMainRowAndPreservesCreator() throws SQLException {
        Db.connections().add(info);
        definition.table().addString("CreatedBy");
        definition.table().addString("ModifiedBy");
        definition.table().addDateTime("CreatedAt");
        definition.table().addDateTime("ModifiedAt");
        try (var module = definition.create()) {
            assertThrows(IllegalStateException.class, module::insert);
            assertEquals(DataMode.None, module.state());
            assertFalse(module.hasChanges());
            assertFalse(module.isInserting());
            assertNull(module.currentRow());
        }
        var context = new UserContext(AppUser.builder().id("editor").build());
        try (var module = definition.create(context)) {
            var before = LocalDateTime.now(ZoneOffset.UTC);
            module.insert();
            var row = module.currentRow();
            assertEquals("editor", row.get("CreatedBy"));
            assertEquals("editor", row.get("ModifiedBy"));
            var created = assertInstanceOf(LocalDateTime.class, row.get("CreatedAt"));
            assertFalse(created.isBefore(before));
            assertFalse(created.isAfter(LocalDateTime.now(ZoneOffset.UTC)));
            assertEquals(created, row.get("ModifiedAt"));
            row.set("CreatedBy", "creator");
            row.set("ModifiedBy", "creator");
            row.set("ModifiedAt", created.minusDays(1));
            module.tableSet.acceptChanges();
            module.setAuditValues();
            assertEquals("creator", row.get("CreatedBy"));
            assertEquals(created, row.get("CreatedAt"));
            assertEquals("editor", row.get("ModifiedBy"));
            assertNotEquals(created.minusDays(1), row.get("ModifiedAt"));
        }
    }
    /** Timestamps need no user, but even a creation-only user field requires a user on update. */
    @Test
    void distinguishesDateAndUserRequirements() throws SQLException {
        Db.connections().add(info);
        definition.table().addDateTime("ModifiedAt");
        try (var module = definition.create()) {
            module.insert();
            assertInstanceOf(LocalDateTime.class, module.currentRow().get("ModifiedAt"));
        }
        definition.table().addString("CreatedBy");
        try (var module = definition.create()) {
            module.setAuditValues();
            module.itemTable().addNewRow();
            module.tableSet.acceptChanges();
            assertThrows(IllegalStateException.class, module::setAuditValues);
            module.itemTable().addNewRow();
            module.setAuditValues();
        }
    }

    //  ● Failure boundaries
    /** Application checks can reject operations before an item, mode or counter changes. */
    @Test
    void honorsOverriddenChecks() throws SQLException {
        seed();
        var denied = new SQLException("Denied");
        try (var module = new DataModule() {
            //  ● Checks
            /** Rejects a new item. */
            @Override
            public void checkCanInsert() throws SQLException {
                throw denied;
            }
            /** Permits the initial load only. */
            @Override
            public void checkCanEdit(Object rowId) throws SQLException {
                if (state() == DataMode.Edit) {
                    throw denied;
                }
            }
            /** Rejects deletion. */
            @Override
            public void checkCanDelete(Object rowId) throws SQLException {
                throw denied;
            }
        }) {
            module.initialize(definition);
            assertTrue(module.edit("C1"));
            var item = module.currentRow();
            assertSame(denied, assertThrows(SQLException.class, module::insert));
            assertNull(module.lastTableSetResult());
            assertSame(denied, assertThrows(SQLException.class, () -> module.edit("C2")));
            assertSame(denied, assertThrows(SQLException.class, () -> module.delete("C1")));
            assertSame(item, module.currentRow());
            assertEquals(DataMode.Edit, module.state());
            assertFalse(module.isInserting() || module.isEditing() || module.isDeleting());
        }
    }
    /** The outer counter survives an inner failure and all counters unwind after hook failures. */
    @Test
    void unwindsNestedCalls() throws SQLException {
        seed();
        var failure = new SQLException("Nested failure");
        try (var module = new DataModule() {
            private boolean nested;

            //  ● Hooks
            /** Fails inside a recursive insert before preparation. */
            @Override
            protected void inserting() throws SQLException {
                assertTrue(isInserting());
                if (nested) {
                    throw failure;
                }
                nested = true;
                assertSame(failure, assertThrows(SQLException.class, this::insert));
                assertTrue(isInserting());
                throw failure;
            }
            /** Fails before replacing the current item. */
            @Override
            protected void editing(Object rowId) throws SQLException {
                assertTrue(isEditing());
                throw failure;
            }
            /** Fails before reloading the deletion target. */
            @Override
            protected void deleting(Object rowId) throws SQLException {
                assertTrue(isDeleting());
                throw failure;
            }
        }) {
            module.initialize(definition);
            assertSame(failure, assertThrows(SQLException.class, module::insert));
            assertFalse(module.isInserting());
            assertSame(failure, assertThrows(SQLException.class, () -> module.edit("C1")));
            assertFalse(module.isEditing());
            assertSame(failure, assertThrows(SQLException.class, () -> module.delete("C1")));
            assertFalse(module.isDeleting());
        }
    }
    /** Cleanup failure is secondary to the original application error. */
    @Test
    void suppressesCleanupFailure() throws SQLException {
        seed();
        var failure = new SQLException("Defaults");
        var cleanup = new IllegalStateException("Cleanup");
        try (var module = new DataModule() {
            //  ● Hooks
            /** Fails after a new item has been added. */
            @Override
            protected void setDefaultValues() throws SQLException {
                throw failure;
            }
        }) {
            module.initialize(definition);
            module.tableSet = new TableSet(module.store(), module.listTable(), module.itemTable()) {
                //  ● Item editing
                /** Fails only on the cleanup call following preparation. */
                @Override
                public void processEmpty() {
                    boolean populated = module.itemTable().rowCount() > 0;
                    super.processEmpty();
                    if (populated) {
                        throw cleanup;
                    }
                }
            };
            assertSame(failure, assertThrows(SQLException.class, module::insert));
            assertArrayEquals(new Throwable[]{cleanup}, failure.getSuppressed());
            assertNull(module.currentRow());
            assertFalse(module.isInserting());
        }
    }
    /** A failure in the final hook leaves a fully prepared item available for cancellation. */
    @Test
    void retainsPreparedItemAfterInsertedFailure() throws SQLException {
        seed();
        try (var module = new DataModule() {
            //  ● Hooks
            /** Simulates an application failure after entering insert mode. */
            @Override
            protected void inserted() throws SQLException {
                throw new SQLException("Notification");
            }
        }) {
            module.initialize(definition);
            assertThrows(SQLException.class, module::insert);
            assertFalse(module.isInserting());
            assertEquals(DataMode.Insert, module.state());
            assertEquals(DataRowState.Added, module.currentRow().state());
            module.cancel();
            assertNull(module.currentRow());
        }
    }
    /** Only a confirmed delete advances the last deleted ID when a transaction callback fails. */
    @ParameterizedTest
    @EnumSource(value = ExecTime.class, names = {"Before", "After"})
    void distinguishesDeleteFailures(ExecTime timing) throws SQLException {
        var store = seed();
        var failure = new SQLException("Delete callback");
        try (var module = new RecordingModule()) {
            module.initialize(definition);
            module.delete("C2");
            module.tableSet.addTransactionStageDeleteListener(args -> {
                if (args.stage() == TransactionStage.Commit && args.execTime() == timing) {
                    assertTrue(module.isDeleting());
                    throw failure;
                }
            });
            assertSame(failure, assertThrows(SQLException.class, () -> module.delete("C1")));
            assertSame(failure, module.lastTableSetResult().exception());
            boolean committed = timing == ExecTime.After;
            assertEquals(committed ? TableSetResultStatus.AfterCommitFailed : TableSetResultStatus.DeleteFailed,
                    module.lastTableSetResult().status());
            assertEquals(committed ? "C1" : "C2", module.lastDeletedId());
            assertEquals(committed ? 0 : 1, store.int64Result("select count(*) from Customer", -1));
            assertEquals("deleting:None", module.calls.getLast());
            assertFalse(module.isDeleting());
            assertEquals(DataMode.None, module.state());
        }
    }

    //  ● Provider integration
    /** Enforces child-first deletion with real foreign keys on dedicated test connections. */
    @ParameterizedTest
    @EnumSource(DbServerType.class)
    void loadsAndDeletesTree(DbServerType type) throws SQLException {
        if (type != DbServerType.Sqlite) {
            String key = "TRIPOUS_TEST_" + type.name().toUpperCase(Locale.ROOT) + "_MODULE_CONNECTION_STRING";
            String source = System.getenv(key);
            assumeTrue(source != null && !source.isBlank(), key + " is not configured.");
            info.setDbServerType(type);
            info.setConnectionString(source);
        }
        Db.connections().add(info);
        var store = new SqlStore(info);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String root = "TPR" + suffix;
        String detail = "TPD" + suffix;
        String leaf = "TPL" + suffix;
        definition.table().setName(root);
        child(child(definition.table(), detail), leaf);
        String text = type == DbServerType.Oracle ? "varchar2(40 char)" : "varchar(40)";
        String id = "(Id " + text + " primary key, ";
        String link = id + "ParentId " + text + " not null, Caption " + text + ", foreign key (ParentId) references ";
        store.execSql("create table " + root + id + "Caption " + text + ")");
        try {
            store.execSql("create table " + detail + link + root + "(Id))");
            try {
                store.execSql("create table " + leaf + link + detail + "(Id))");
                try {
                    populate(store, root, detail, leaf);
                    try (var module = definition.create()) {
                        checkTree(module, detail, leaf);
                        module.delete("C1");
                        assertEquals(TableSetResultStatus.Success, module.lastTableSetResult().status());
                        assertEquals("C1", module.lastDeletedId());
                        assertEquals(DataMode.None, module.state());
                        assertFalse(module.hasChanges());
                        for (var tbl : module.tables()) {
                            assertEquals(0, tbl.rowCount());
                            assertEquals(1, store.int64Result("select count(*) from " + tbl.name(), -1));
                        }
                        assertFalse(module.edit("C1"));
                        assertTrue(module.edit("C2"));
                        assertEquals("Mobile", module.getTable(leaf).currentRow().get("Caption"));
                    }
                } finally {
                    store.execSql("drop table " + leaf);
                }
            } finally {
                store.execSql("drop table " + detail);
            }
        } finally {
            store.execSql("drop table " + root);
        }
    }
    /** Cancels changes at all levels while keeping the selected branch and local row identities. */
    private static void checkTree(DataModule module, String detail, String leaf) throws SQLException {
        assertTrue(module.edit("C1"));
        assertEquals(DataMode.Edit, module.state());
        assertEquals("C1", module.lastEditedId());
        var tblDetail = module.getTable(detail);
        var tblLeaf = module.getTable(leaf);
        assertEquals(2, tblDetail.rowCount());
        assertEquals(2, tblLeaf.rowCount());
        var item = module.currentRow();
        var address = tblDetail.rows().stream().filter(row -> "A2".equals(row.get("Id"))).findFirst().orElseThrow();
        tblDetail.setCurrentRow(address);
        var phone = tblLeaf.currentRow();
        assertEquals("Office", phone.get("Caption"));
        phone.set("Caption", "Pending");
        assertTrue(module.hasChanges());
        assertThrows(IllegalStateException.class, () -> module.delete("C2"));
        assertThrows(IllegalStateException.class, () -> module.edit("C2"));
        assertThrows(IllegalStateException.class, module::insert);
        assertEquals("Pending", phone.get("Caption"));
        assertNull(module.lastTableSetResult());
        address.set("Caption", "Changed");
        item.set("Caption", "Changed");
        module.cancel();
        assertEquals(DataMode.Edit, module.state());
        assertSame(item, module.currentRow());
        assertSame(address, tblDetail.currentRow());
        assertSame(phone, tblLeaf.currentRow());
        assertEquals("First", item.get("Caption"));
        assertEquals("Patras", address.get("Caption"));
        assertEquals("Office", phone.get("Caption"));
        assertFalse(module.hasChanges());
    }
}
