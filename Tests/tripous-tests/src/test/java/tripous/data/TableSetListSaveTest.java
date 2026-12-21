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

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises list writes, transaction boundaries and temporary keys against SQLite. */
class TableSetListSaveTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final MemTable tblList = new MemTable("Customer");
    private final MemTable tblItem = new MemTable("Item");
    private SqlStore store;
    private TableSet set;

    //  ● Fixtures
    /** Gives each test an isolated database and metadata cache entry. */
    @BeforeEach
    void open(@TempDir Path directory) {
        info.setName(UUID.randomUUID().toString());
        info.setConnectionString("Database=" + directory.resolve("test.db"));
        store = new SqlStore(info);
        set = new TableSet(store, tblList, tblItem, EnumSet.of(TableSetFlags.GenerateSql));
    }
    /** Releases both tables and the registered metadata. */
    @AfterEach
    void close() {
        DbSchemas.remove(info.name());
        tblList.close();
        tblItem.close();
    }
    /** Creates matching memory and database columns with a unique name. */
    private void createTable(Class<?> keyType) throws SQLException {
        String type = keyType == String.class ? "text" : "integer";
        store.execSql("create table Customer(Id " + type + " primary key, Name text not null unique)");
        tblList.addColumn(new DataColumn<>("Id", keyType));
        tblList.addColumn(new DataColumn<>("Name", String.class));
        tblList.initializeAutoInc();
    }
    /** Adds one pending customer with a temporary integer key or a GUID. */
    private DataRow add(String name) {
        var row = tblList.addNewRow();
        row.set("Name", name);
        return row;
    }
    /** Checks the full success result, including the absence of an item id and list count. */
    private void save() {
        var result = set.listSave();
        assertNull(result.exception(), () -> String.valueOf(result.exception()));
        assertEquals(new TableSetResult(TableSetResultStatus.Success, null, null), result);
    }
    /** Returns the original exception for an uncommitted list operation. */
    private Exception failure() {
        var result = set.listSave();
        assertEquals(TableSetResultStatus.ListSaveFailed, result.status());
        assertNotNull(result.exception());
        return result.exception();
    }

    //  ● SQL preparation and posting
    /** An unchanged list needs neither a key nor SQL. */
    @Test
    void skipsEmptySave() {
        save();
        assertFalse(store.schema().isLoaded());
    }
    /** Unique names force delete before update and update before insert. */
    @Test
    void postsInOrderAndReusesMetadata() throws SQLException {
        createTable(String.class);
        store.execSql("insert into Customer values ('a','Alice'),('b','Bob')");
        assertEquals(2, set.listSelect("select * from Customer order by Id").rowCount());
        var schema = store.schema();
        schema.load();
        var metadata = schema.tables().getFirst();
        var deleted = tblList.rows().getFirst();
        deleted.set("Id", "changed");
        deleted.remove();
        tblList.rows().getFirst().set("Name", "Alice");
        var added = add("Bob");
        var id = added.get("Id");
        assertNotNull(id);
        save();
        assertSame(metadata, schema.tables().getFirst());
        assertEquals("Alice", store.stringResult("select Name from Customer where Id='b'"));
        assertEquals(id, store.stringResult("select Id from Customer where Name='Bob'"));
        assertFalse(tblList.hasChanges());
        assertEquals(DataRowState.Detached, deleted.state());
        assertEquals(DataRowState.Unchanged, added.state());
    }
    /** Explicit SQL works without generation and leaves related rows alone. */
    @Test
    void requiresOnlyPendingStatementsAndIgnoresDetails() throws SQLException {
        createTable(String.class);
        set = new TableSet(store, tblList, tblItem);
        var row = add("Alice");
        assertInstanceOf(IllegalStateException.class, failure());
        assertEquals(DataRowState.Added, row.state());
        tblList.sqls().setInsertRowSql("insert into Customer values (:Id, upper(:Name))");
        try (var tblDetail = new MemTable("Contact")) {
            var colParent = new DataColumn<>("ParentId", String.class);
            tblDetail.addColumn(colParent);
            tblList.details().add(tblDetail, tblList.findColumn("Id"), colParent);
            tblDetail.addNewRow();
            tblItem.addColumn(new DataColumn<>("Id", String.class));
            tblItem.addNewRow();
            save();
            assertEquals("ALICE", store.stringResult("select Name from Customer"));
            assertTrue(tblDetail.hasChanges());
            assertTrue(tblItem.hasChanges());
            assertFalse(store.schema().isLoaded());
        }
    }
    /** A key edit must fail before posting any changes. */
    @Test
    void rejectsModifiedKey() throws SQLException {
        createTable(String.class);
        var row = add("Alice");
        save();
        var id = row.get("Id");
        row.set("Id", "another");
        assertInstanceOf(IllegalStateException.class, failure());
        assertEquals(id, store.stringResult("select Id from Customer"));
        assertEquals(DataRowState.Modified, row.state());
    }
    /** Only one supported key column may participate in a save. */
    @Test
    void rejectsInvalidKeys() {
        tblList.addColumn(new DataColumn<>("Name", String.class));
        add("Alice");
        assertInstanceOf(IllegalStateException.class, failure());
        tblList.addColumn(new DataColumn<>("Id", Double.class));
        assertInstanceOf(UnsupportedOperationException.class, failure());
        tblList.setKeyFields(List.of("Id", "Name"));
        assertInstanceOf(IllegalStateException.class, failure());
    }

    //  ● Transactions
    /** A missing update target rolls back the preceding deletion. Missing deletes also fail. */
    @Test
    void rejectsMissingRows() throws SQLException {
        createTable(String.class);
        store.execSql("insert into Customer values ('a','Alice'),('b','Bob')");
        assertEquals(2, set.listSelect("select * from Customer order by Id").rowCount());
        var row = tblList.rows().getLast();
        tblList.rows().getFirst().remove();
        row.set("Name", "Carol");
        store.execSql("delete from Customer where Id='b'");
        assertInstanceOf(IllegalStateException.class, failure());
        assertEquals("Alice", store.stringResult("select Name from Customer"));
        assertEquals(DataRowState.Modified, row.state());
        assertEquals(1, tblList.deletedRows().size());
        row.remove();
        assertInstanceOf(IllegalStateException.class, failure());
        assertEquals("Alice", store.stringResult("select Name from Customer"));
    }
    /** A late constraint error reverses both earlier writes without accepting any list edits. */
    @Test
    void rollsBackDeletesAndUpdatesWhenInsertFails() throws SQLException {
        createTable(String.class);
        store.execSql("insert into Customer values ('a','Alice'),('b','Bob')");
        assertEquals(2, set.listSelect("select * from Customer order by Id").rowCount());
        tblList.rows().getFirst().remove();
        var modified = tblList.rows().getFirst();
        modified.set("Name", "Carol");
        var added = add("Carol");
        assertInstanceOf(SQLException.class, failure());
        assertEquals("Alice", store.stringResult("select Name from Customer where Id='a'"));
        assertEquals("Bob", store.stringResult("select Name from Customer where Id='b'"));
        assertEquals(1, tblList.deletedRows().size());
        assertEquals(DataRowState.Modified, modified.state());
        assertEquals(DataRowState.Added, added.state());
    }
    /** A failed insert restores earlier identities and keeps all edits available for retry. */
    @Test
    void restoresTemporaryKeysAfterRollback() throws SQLException {
        createTable(Integer.class);
        store.execSql("insert into Customer values (10,'Existing')");
        var first = add("Alice");
        var second = add("Bob");
        var third = add("Existing");
        var firstId = first.get("Id");
        var secondId = second.get("Id");
        var thirdId = third.get("Id");
        assertTrue((Integer) firstId < 0);
        var assignments = new ArrayList<Object>();
        tblList.addTableListener(event -> {
            if (event.kind() == DataTableEvent.Kind.ColumnChanged && event.column() == tblList.keyFieldColumn()) {
                assignments.add(event.newValue());
            }
        });
        assertInstanceOf(SQLException.class, failure());
        assertEquals(List.of(11, 12, secondId, firstId), assignments);
        assertEquals(firstId, first.get("Id"));
        assertEquals(secondId, second.get("Id"));
        assertEquals(thirdId, third.get("Id"));
        assertTrue(tblList.rows().stream().allMatch(row -> row.state() == DataRowState.Added));
        assertEquals(1L, store.int64Result("select count(*) from Customer", -1));
        third.set("Name", "Carol");
        save();
        assertEquals(11, first.get("Id"));
        assertEquals(12, second.get("Id"));
        assertEquals(13, third.get("Id"));
        assertFalse(tblList.hasChanges());
    }
    /** A long identity retains all bits above the signed 32-bit range. */
    @Test
    void acceptsLongIdentity() throws SQLException {
        createTable(Long.class);
        store.execSql("insert into Customer values (2147483647,'Existing')");
        var row = add("Alice");
        save();
        assertEquals(2147483648L, row.get("Id"));
    }
    /** Overflow after a successful insert still rolls back the write. */
    @Test
    void rejectsOverflow() throws SQLException {
        createTable(Integer.class);
        store.execSql("insert into Customer values (2147483647,'Existing')");
        var row = add("Alice");
        var id = row.get("Id");
        assertInstanceOf(ArithmeticException.class, failure());
        assertEquals(id, row.get("Id"));
        assertEquals(1L, store.int64Result("select count(*) from Customer", -1));
    }
    /** A zero-row insert cannot reuse the last generated identity. */
    @Test
    void rejectsIgnoredInsert() throws SQLException {
        createTable(Integer.class);
        tblList.sqls().setInsertRowSql("insert or ignore into Customer(Name) values (:Name)");
        var first = add("Alice");
        var id = first.get("Id");
        add("Alice");
        assertInstanceOf(IllegalStateException.class, failure());
        assertEquals(id, first.get("Id"));
        assertEquals(0L, store.int64Result("select count(*) from Customer", -1));
    }
    /** An acceptance failure cannot undo the committed insert or restore a temporary key. */
    @Test
    void reportsFailureAfterCommit() throws SQLException {
        createTable(Integer.class);
        var row = add("Alice");
        var error = new IllegalStateException("Acceptance failed");
        tblList.addTableListener(event -> {
            if (event.kind() == DataTableEvent.Kind.ChangesAccepting) {
                throw error;
            }
        });
        var result = set.listSave();
        assertEquals(TableSetResultStatus.AfterCommitFailed, result.status());
        assertSame(error, result.exception());
        assertEquals(1, row.get("Id"));
        assertEquals("Alice", store.stringResult("select Name from Customer where Id=1"));
    }
}
