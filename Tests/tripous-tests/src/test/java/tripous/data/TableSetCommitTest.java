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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises transactional item posting, optimistic concurrency and recovery with SQLite. */
class TableSetCommitTest {
    private final MemTable tblList = new MemTable("List");
    private final MemTable tblItem = new MemTable("Item");
    private final MemTable tblLine = new MemTable("Line");
    private final MemTable tblPart = new MemTable("Part");
    private SqlStore store;
    private TableSet set;

    //  ● Fixtures
    /** Defines the top table and its optimistic version. */
    private static void defineItem(MemTable tbl) {
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.addColumn(new DataColumn<>("Version", String.class));
        tbl.initializeAutoInc();
        tbl.sqls().setSelectRowSql("select * from Item where Id=:Id");
        tbl.sqls().setInsertRowSql("insert into Item(Name, Version) values(:Name, :Version)");
        tbl.sqls().setUpdateRowSql("update Item set Name=:Name, Version=:Version where Id=:Id");
    }
    /** Adds a child table with a generated key and a required name. */
    private void defineDetail(MemTable tblMaster, MemTable tbl) throws SQLException {
        String name = tbl.name();
        store.execSql("create table " + name + "(Id integer primary key, ParentId integer not null references "
                + tblMaster.name() + "(Id), Name text not null)");
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("ParentId", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.initializeAutoInc();
        tbl.sqls().setSelectSql("select * from " + name + " order by Id");
        tbl.sqls().setInsertRowSql("insert into " + name + "(ParentId, Name) values(:ParentId, :Name)");
        tbl.sqls().setUpdateRowSql("update " + name + " set Name=:Name where Id=:Id");
        tbl.sqls().setDeleteRowSql("delete from " + name + " where Id=:Id");
        tblMaster.details().add(tbl, tblMaster.keyFieldColumn(), tbl.findColumn("ParentId"));
    }
    /** Starts with an isolated database and a three-level working tree. */
    @BeforeEach
    void open(@TempDir Path directory) throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=" + directory.resolve("commit.db") + ";foreign_keys=true");
        store = new SqlStore(info);
        store.execSql("create table Item(Id integer primary key, Name text not null, Version text not null)");
        defineItem(tblItem);
        defineDetail(tblItem, tblLine);
        defineDetail(tblLine, tblPart);
        set = versioned(tblItem);
    }
    /** Uses a case-insensitive version field lookup. */
    private TableSet versioned(MemTable tbl) {
        return new TableSet(store, tblList, tbl, EnumSet.noneOf(TableSetFlags.class), "version");
    }
    /** Releases work views. */
    @AfterEach
    void close() {
        tblPart.close();
        tblLine.close();
        tblItem.close();
        tblList.close();
    }
    /** Creates a pending master with the required name. */
    private DataRow insert() {
        set.processInsert();
        var row = tblItem.currentRow();
        row.set("Name", "Original");
        return row;
    }
    /** Requires a confirmed save and returns its item identifier. */
    private Object save(boolean reselect) {
        var result = set.commit(reselect);
        assertNull(result.exception(), () -> String.valueOf(result.exception()));
        assertEquals(TableSetResultStatus.Success, result.status());
        assertFalse(set.hasChanges());
        assertFalse(tblItem.eventsDisabled());
        return result.id();
    }

    //  ● Tree posting
    /** Real identities propagate to the correct branch and listener SQL shares the transaction. */
    @Test
    void savesTreeAndNotifiesListeners() throws SQLException {
        store.execSql("create table Audit(Message text)");
        var stages = new ArrayList<String>();
        set.addTransactionStageCommitListener(args -> {
            assertNull(args.rowId());
            stages.add(args.stage() + "/" + args.execTime());
            if (args.stage() == TransactionStage.Start && args.execTime() == ExecTime.Before) {
                assertNull(args.transaction());
            } else if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                assertTrue(args.transaction().isCompleted());
                assertFalse(set.hasChanges());
            } else {
                assertTrue(args.transaction().isActive());
            }
            if (args.stage() == TransactionStage.Post && args.execTime() == ExecTime.After) {
                store.execSql(args.transaction(), "insert into Audit select Name from Part");
            }
        });
        var item = insert();
        for (String name : List.of("A", "B")) {
            tblLine.addNewRow().set("Name", name);
            tblPart.addNewRow().set("Name", name);
        }
        assertEquals(1, save(false));
        assertEquals(List.of("Start/Before", "Start/After", "Post/Before", "Post/After",
                "Commit/Before", "Commit/After"), stages);
        assertEquals(2, store.integerResult("select count(*) from Audit", -1));
        assertEquals(2, store.integerResult("select count(*) from Part P join Line L on P.ParentId=L.Id "
                + "where L.Name=P.Name and L.ParentId=1", -1));
        assertEquals(1, item.get("Id"));
        assertEquals(1, tblLine.rows().getLast().get("ParentId"));
        assertEquals(2, tblPart.rows().getLast().get("ParentId"));
        assertEquals(List.of("A", "B"), tblPart.rows().stream().map(row -> row.get("Name")).toList());
    }
    /** Failed grandchild SQL reverses all generated values and allows retry on the same objects. */
    @Test
    void restoresKeysAndVersionOnInsertFailure() throws SQLException {
        var item = insert();
        var line = tblLine.addNewRow();
        line.set("Name", "Keep");
        var part = tblPart.addNewRow();
        var stages = new ArrayList<ExecTime>();
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Rollback) {
                stages.add(args.execTime());
                assertEquals(args.execTime() == ExecTime.Before ? 1 : -1, line.get("Id"));
            }
        });
        var result = set.commit(false);
        assertEquals(TableSetResultStatus.CommitFailed, result.status());
        assertInstanceOf(SQLException.class, result.exception());
        assertNull(result.id());
        assertEquals(List.of(ExecTime.Before, ExecTime.After), stages);
        for (var tbl : tblItem.getTreeAsFlatList()) {
            assertEquals(0, store.integerResult("select count(*) from " + tbl.name(), -1));
            assertEquals(-1, tbl.currentRow().get("Id"));
            assertEquals(DataRowState.Added, tbl.currentRow().state());
        }
        assertNull(item.get("Version"));
        assertEquals(-1, line.get("ParentId"));
        assertEquals(-1, part.get("ParentId"));
        assertEquals("Keep", line.get("Name"));
        part.set("Name", "Corrected");
        assertEquals(1, save(false));
        assertEquals(1, part.get("ParentId"));
        assertEquals("Corrected", store.stringResult("select Name from Part"));
    }
    /** Deletions precede updates and inserts, and reselect reads a server-generated value. */
    @Test
    void savesMixedEditsAndReselects() throws SQLException {
        store.execSql("create unique index UniqueName on Line(Name)");
        insert();
        tblLine.addNewRow().set("Name", "A");
        tblPart.addNewRow().set("Name", "Part");
        tblLine.addNewRow().set("Name", "B");
        save(true);
        tblPart.rows().getFirst().remove();
        tblLine.rows().getFirst().remove();
        tblLine.rows().getFirst().set("Name", "A");
        tblLine.addNewRow().set("Name", "B");
        tblItem.currentRow().set("Name", "edited");
        store.execSql("create trigger normalize after update of Name on Item begin "
                + "update Item set Name=upper(new.Name) where Id=new.Id; end");
        assertEquals(1, save(true));
        assertEquals("EDITED", tblItem.currentRow().get("Name"));
        assertEquals(2, tblLine.rowCount());
        assertEquals(0, store.integerResult("select count(*) from Part", -1));
    }
    /** Generated descriptor SQL preserves master and detail keys above the signed 32-bit range. */
    @Test
    void savesLongKeysWithDescriptorSql() throws SQLException {
        store.execSql("create table Customer(Id integer primary key, Name text)");
        store.execSql("create table Address(Id integer primary key, CustomerId integer references Customer(Id), City text)");
        store.execSql("insert into Customer values(2147483647,'Existing')");
        store.execSql("insert into Address values(2147483650,2147483647,'Existing')");
        var customer = new TableDef();
        customer.setName("Customer");
        customer.addInt64Id();
        customer.addString("Name");
        var address = customer.addDetail("Address", "Id", "CustomerId");
        address.addInt64Id();
        address.addInt64("CustomerId");
        address.addString("City");
        try (var tblCustomer = customer.createDescriptorTable(); var tblAddress = address.createDescriptorTable()) {
            tblCustomer.sqls().assignFrom(customer.buildSql(store.oidMode()));
            tblAddress.sqls().assignFrom(address.buildSql(store.oidMode()));
            tblCustomer.details().add(tblAddress);
            var customers = new TableSet(store, tblList, tblCustomer);
            tblCustomer.addNewRow().set("Name", "Theo");
            var row = tblAddress.addNewRow();
            row.set("City", "Athens");
            assertEquals(-1L, row.get("CustomerId"));
            var result = customers.commit(true);
            assertEquals(new TableSetResult(TableSetResultStatus.Success, 2147483648L, null), result);
            assertEquals(2147483651L, tblAddress.currentRow().get("Id"));
            assertEquals(result.id(), tblAddress.currentRow().get("CustomerId"));
            assertEquals("Athens", tblAddress.currentRow().get("City"));
        }
    }
    /** A string key tree keeps its original GUIDs without optimistic versioning. */
    @Test
    void savesGuidTree() throws SQLException {
        store.execSql("create table Customer(Id text primary key)");
        store.execSql("create table Contact(Id text primary key, CustomerId text references Customer(Id))");
        try (var tblCustomer = new MemTable("Customer"); var tblContact = new MemTable("Contact")) {
            tblCustomer.addColumn(new DataColumn<>("Id", String.class));
            tblContact.addColumn(new DataColumn<>("Id", String.class));
            tblContact.addColumn(new DataColumn<>("CustomerId", String.class));
            tblContact.setDetailField("CustomerId");
            tblCustomer.details().add(tblContact);
            tblCustomer.sqls().setInsertRowSql("insert into Customer values(:Id)");
            tblContact.sqls().setInsertRowSql("insert into Contact values(:Id,:CustomerId)");
            var customers = new TableSet(store, tblList, tblCustomer);
            customers.processInsert();
            Object id = tblCustomer.currentRow().get("Id");
            UUID.fromString((String) id);
            var contact = tblContact.addNewRow();
            assertEquals(new TableSetResult(TableSetResultStatus.Success, id, null), customers.commit(false));
            assertEquals(id, store.stringResult("select CustomerId from Contact"));
            assertEquals(contact.get("Id"), store.stringResult("select Id from Contact"));
        }
    }

    //  ● Item ownership
    /** Missing and duplicate keys include deleted rows and must fail before advancing the version. */
    @Test
    void checksAllDetailKeys() throws SQLException {
        var item = insert();
        save(false);
        var version = item.get("Version");
        tblLine.loadRow(10, 1, "Deleted").remove();
        tblLine.loadRow(10, 1, "Duplicate");
        assertInvalidTree("duplicate key");
        tblLine.clearAll();
        tblLine.loadRow(null, 1, "Missing");
        assertInvalidTree("Missing");
        assertEquals(version, store.stringResult("select Version from Item"));
    }
    /** A live child cannot reference a deleted or absent parent, nor an existing child a new parent. */
    @Test
    void checksParentStates() {
        insert();
        tblLine.loadRow(7, -1, "Existing");
        assertInvalidTree("Invalid parent");
        set.processEmpty();
        tblItem.loadRow(1, "Item", UUID.randomUUID().toString());
        var line = tblLine.loadRow(10, 1, "Line");
        tblPart.loadRow(20, 10, "Child");
        line.remove();
        assertInvalidTree("Invalid parent");
        tblLine.clearAll();
        tblLine.loadRow(11, 99, "Orphan");
        assertInvalidTree("Invalid parent");
    }
    /** An ownership failure must undo the tentative version but retain the detail edit. */
    @Test
    void restoresVersionOnMissingOrForeignDetail() throws SQLException {
        var item = insert();
        save(false);
        var previous = item.get("Version");
        var line = tblLine.loadRow(21, 1, "Original");
        line.set("Name", "Pending");
        assertInvalidTree("Missing item tree row");
        store.execSql("insert into Item values(2,'Other','other')");
        store.execSql("insert into Line values(21,2,'Other line')");
        assertInvalidTree("ownership");
        assertEquals(previous, item.get("Version"));
        assertEquals(previous, store.stringResult("select Version from Item where Id=1"));
        assertEquals(DataRowState.Unchanged, item.state());
        assertEquals(DataRowState.Modified, line.state());
        assertEquals("Pending", line.get("Name"));
        assertEquals("Other line", store.stringResult("select Name from Line where Id=21"));
    }
    /** A deleted row uses its original parent even if the last edited link was invalid. */
    @Test
    void deletesUsingStoredLink() throws SQLException {
        insert();
        tblLine.addNewRow().set("Name", "First");
        save(false);
        var line = tblLine.rows().getFirst();
        line.set("ParentId", 99);
        line.remove();
        save(false);
        assertEquals(0, store.integerResult("select count(*) from Line", -1));
    }
    /** Checks the stored master link as well as the child link for relations using a non-key column. */
    @Test
    void checksNonKeyRelations() throws SQLException {
        store.execSql("create table Branch(Id integer primary key, ParentId integer, RefCode text)");
        store.execSql("create table Leaf(Id integer primary key, BranchCode text, Qty integer)");
        insert();
        save(false);
        store.execSql("insert into Branch values(10,1,'A')");
        store.execSql("insert into Leaf values(20,'B',1)");
        try (var tblBranch = new MemTable("Branch"); var tblLeaf = new MemTable("Leaf")) {
            tblBranch.addColumn(new DataColumn<>("Id", Integer.class));
            tblBranch.addColumn(new DataColumn<>("ParentId", Integer.class));
            tblBranch.addColumn(new DataColumn<>("RefCode", String.class));
            tblLeaf.addColumn(new DataColumn<>("Id", Integer.class));
            tblLeaf.addColumn(new DataColumn<>("BranchCode", String.class));
            tblLeaf.addColumn(new DataColumn<>("Qty", Integer.class));
            tblItem.details().add(tblBranch, tblItem.findColumn("Id"), tblBranch.findColumn("ParentId"));
            tblBranch.details().add(tblLeaf, tblBranch.findColumn("RefCode"), tblLeaf.findColumn("BranchCode"));
            tblLeaf.sqls().setUpdateRowSql("update Leaf set Qty=:Qty where Id=:Id");
            tblBranch.loadRow(10, 1, "B");
            tblLeaf.loadRow(20, "B", 1).set("Qty", 2);
            assertInvalidTree("ownership");
            tblBranch.loadRow(11, 1, "B");
            assertInvalidTree("Ambiguous parent");
            tblBranch.clearAll();
            tblBranch.loadRow(10, 1, "A");
            tblLeaf.loadRow(20, "A", 1).set("Qty", 2);
            assertInvalidTree("ownership");
            store.execSql("update Leaf set BranchCode='A'");
            save(false);
            assertEquals(2, store.integerResult("select Qty from Leaf", -1));
        }
    }
    /** Distinguishes ownership failures from version conflicts and SQL errors. */
    private void assertInvalidTree(String message) {
        var result = set.commit(false);
        assertEquals(TableSetResultStatus.CommitFailed, result.status());
        var failure = assertInstanceOf(IllegalStateException.class, result.exception());
        assertTrue(failure.getMessage().contains(message), failure::getMessage);
    }

    //  ● Optimistic concurrency
    /** Even an unchanged commit advances the version and invalidates a second reader. */
    @Test
    void detectsStaleAndDeletedItem() throws SQLException {
        var row = insert();
        save(false);
        var original = row.get("Version");
        UUID.fromString((String) original);
        try (var tblOther = new MemTable("Item")) {
            defineItem(tblOther);
            var other = versioned(tblOther);
            assertEquals(TableSetResultStatus.Success, other.load(1).status());
            tblItem.sqls().setUpdateRowSql("");
            save(false);
            assertNotEquals(original, row.get("Version"));
            assertEquals(row.get("Version"), store.stringResult("select Version from Item"));
            assertEquals(TableSetResultStatus.RowVersionConflict, other.commit(false).status());
            assertEquals(DataRowState.Unchanged, tblOther.currentRow().state());
            tblOther.currentRow().set("Name", "Pending");
            var result = other.commit(false);
            assertEquals(TableSetResultStatus.RowVersionConflict, result.status());
            assertInstanceOf(RowVersionConflictException.class, result.exception());
            assertEquals(original, tblOther.currentRow().get("Version"));
            assertEquals("Pending", tblOther.currentRow().get("Name"));
            assertEquals(DataRowState.Modified, tblOther.currentRow().state());
        }
        store.execSql("delete from Item");
        assertEquals(TableSetResultStatus.RowVersionConflict, set.commit(false).status());
    }
    /** Detail-only edits are protected by the master version and remain pending on conflict. */
    @Test
    void rejectsStaleDetailOnlyChange() throws SQLException {
        var row = insert();
        save(false);
        var previous = row.get("Version");
        store.execSql("update Item set Version=:V", new SqlParams().add("V", UUID.randomUUID().toString()));
        var line = tblLine.addNewRow();
        line.set("Name", "Pending");
        assertEquals(TableSetResultStatus.RowVersionConflict, set.commit(false).status());
        assertEquals(previous, row.get("Version"));
        assertEquals(DataRowState.Unchanged, row.state());
        assertEquals(DataRowState.Added, line.state());
        assertEquals(0, store.integerResult("select count(*) from Line", -1));
    }
    /** Reverting a version-only update restores the unchanged state before retry. */
    @Test
    void restoresUnchangedMasterAfterDetailError() throws SQLException {
        var row = insert();
        save(false);
        var previous = row.get("Version");
        var line = tblLine.addNewRow();
        assertEquals(TableSetResultStatus.CommitFailed, set.commit(false).status());
        assertEquals(previous, row.get("Version"));
        assertEquals(previous, store.stringResult("select Version from Item"));
        assertEquals(DataRowState.Unchanged, row.state());
        assertEquals(DataRowState.Added, line.state());
        line.set("Name", "Fixed");
        save(false);
        assertNotEquals(previous, row.get("Version"));
    }
    /** A failed update preserves the user's modified values while undoing the new version. */
    @Test
    void retainsTopEditsOnRollback() throws SQLException {
        var row = insert();
        save(false);
        var previous = row.get("Version");
        row.set("Name", null);
        assertEquals(TableSetResultStatus.CommitFailed, set.commit(false).status());
        assertEquals(previous, row.get("Version"));
        assertNull(row.get("Name"));
        assertEquals(DataRowState.Modified, row.state());
        assertEquals("Original", store.stringResult("select Name from Item"));
        assertEquals(previous, store.stringResult("select Version from Item"));
    }

    //  ● Validation and post-commit failures
    /** The top row must be unique, active and backed by valid version metadata. */
    @Test
    void rejectsInvalidInput() {
        assertEquals(TableSetResultStatus.CommitFailed, set.commit(false).status());
        insert();
        var invalid = new TableSet(store, tblList, tblItem, EnumSet.noneOf(TableSetFlags.class), "Id");
        assertEquals(TableSetResultStatus.CommitFailed, invalid.commit(false).status());
        tblItem.addNewRow();
        assertEquals(TableSetResultStatus.CommitFailed, set.commit(false).status());
    }
    /** Invalid version data is an input failure and leaves the stored row intact. */
    @Test
    void rejectsMalformedVersion() throws SQLException {
        var row = insert();
        save(false);
        var stored = row.get("Version");
        row.set("Version", "invalid");
        var result = set.commit(false);
        assertEquals(TableSetResultStatus.CommitFailed, result.status());
        assertInstanceOf(IllegalStateException.class, result.exception());
        assertEquals(stored, store.stringResult("select Version from Item"));
    }
    /** A veto after posting rolls back listener SQL and restores even the last generated key. */
    @Test
    void reversesAllAssignmentsBeforeRollbackNotification() throws SQLException {
        var item = insert();
        var line = tblLine.addNewRow();
        line.set("Name", "Line");
        var part = tblPart.addNewRow();
        part.set("Name", "Part");
        var veto = new SQLException("Commit veto");
        var stages = new ArrayList<ExecTime>();
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.Before) {
                store.execSql(args.transaction(), "insert into Item values(99,'Listener','test')");
                throw veto;
            }
            if (args.stage() == TransactionStage.Rollback) {
                stages.add(args.execTime());
                int expected = args.execTime() == ExecTime.Before ? 1 : -1;
                assertEquals(expected, item.get("Id"));
                assertEquals(expected, line.get("ParentId"));
                assertEquals(expected, line.get("Id"));
                assertEquals(expected, part.get("ParentId"));
                assertEquals(expected, part.get("Id"));
            }
        });
        var result = set.commit(false);
        assertSame(veto, result.exception());
        assertEquals(List.of(ExecTime.Before, ExecTime.After), stages);
        assertNull(item.get("Version"));
        assertEquals(0, store.integerResult("select count(*) from Item", -1));
    }
    /** A listener conflict after commit remains an after-commit failure. */
    @Test
    void retainsIdOnAfterCommitError() throws SQLException {
        var row = insert();
        set.addTransactionStageCommitListener(args -> {
            if (args.stage() == TransactionStage.Commit && args.execTime() == ExecTime.After) {
                throw new RowVersionConflictException("Item");
            }
        });
        var result = set.commit(false);
        assertEquals(TableSetResultStatus.AfterCommitFailed, result.status());
        assertEquals(1, result.id());
        assertInstanceOf(RowVersionConflictException.class, result.exception());
        assertEquals(DataRowState.Unchanged, row.state());
        assertEquals("Original", store.stringResult("select Name from Item"));
    }
    /** Both a missing result and a query failure preserve the committed key. */
    @Test
    void reportsReselectFailures() throws SQLException {
        insert();
        tblItem.sqls().setSelectRowSql("select * from Item where Id=:Id and 0");
        var missing = set.commit(true);
        assertEquals(TableSetResultStatus.AfterCommitFailed, missing.status());
        assertEquals(1, missing.id());
        assertEquals(0, tblItem.rowCount());
        insert();
        tblItem.sqls().setSelectRowSql("select * from MissingTable where Id=:Id");
        var failed = set.commit(true);
        assertEquals(TableSetResultStatus.AfterCommitFailed, failed.status());
        assertEquals(2, failed.id());
        assertInstanceOf(SQLException.class, failed.exception());
        assertEquals(2, store.integerResult("select count(*) from Item", -1));
    }
}
