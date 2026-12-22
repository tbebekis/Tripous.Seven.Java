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
import org.junit.jupiter.params.provider.ValueSource;
import tripous.AppUser;
import tripous.TripousRuntimeException;
import tripous.TypeStore;
import tripous.UserContext;
import tripous.UserLevel;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local module construction, event wiring, recovery and resource ownership. */
public class DataModuleTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();
    private final UserContext context = new UserContext(AppUser.builder().id("42")
            .userLevel(EnumSet.of(UserLevel.Admin)).build());
    private SqlStore store;

    /** Records initialization and callbacks on a registered application subclass. */
    public static class TestModule extends DataModule {
        private static int constructions;
        private final List<String> events = new ArrayList<>();
        private boolean failDefaults;
        private boolean failEdit;
        private MemTable tblSeen;
        private UserContext seenContext;

        //  ● Construction
        /** Counts instances to verify that access checks precede construction. */
        public TestModule() {
            constructions++;
        }

        //  ● Initialization
        /** Captures the context before delegating to the standard initialization. */
        @Override
        public void initialize(ModuleDef definition) throws SQLException {
            seenContext = userContext();
            super.initialize(definition);
        }
        /** Confirms that the module is usable and optionally simulates a late failure. */
        @Override
        protected void loadDefaultValues() throws SQLException {
            assertTrue(isInitialized());
            assertNotNull(store());
            assertNotNull(tableSet);
            assertNotNull(listTable());
            assertNotNull(stocks());
            assertSame(itemTable(), getTable("customer"));
            tblSeen = itemTable();
            if (failDefaults) {
                throw new SQLException("Default lookup failed");
            }
        }

        //  ● Hooks
        /** Supplies a detail default before the new row callback. */
        @Override
        protected void setDefaultValues(MemTable tbl, DataRow row) {
            events.add("defaults:" + tbl.name());
            row.set("Name", "Default");
        }
        /** Records detached row creation. */
        @Override
        protected void newRowAdding(MemTable tbl, DataTableEvent args) {
            events.add("adding:" + tbl.name());
        }
        /** Records attachment to the table. */
        @Override
        protected void newRowAdded(MemTable tbl, DataTableEvent args) {
            events.add("added:" + tbl.name());
        }
        /** Rejects a proposed change on demand. */
        @Override
        protected void columnChanging(MemTable tbl, DataTableEvent args) throws SQLException {
            if (failEdit) {
                throw new SQLException("Unavailable");
            }
            events.add("changing:" + tbl.name());
        }
        /** Records the applied change. */
        @Override
        protected void columnChanged(MemTable tbl, DataTableEvent args) {
            events.add("changed:" + tbl.name());
        }
        /** Records the order of cascading deletions. */
        @Override
        protected void rowDeleting(MemTable tbl, DataTableEvent args) {
            events.add("deleting:" + tbl.name());
        }
        /** Observes the table set commit stages. */
        @Override
        protected void tableSetTransactionStageCommit(TransactionEventArgs args) {
            events.add("commit:" + args.stage());
        }
        /** Observes the table set delete stages. */
        @Override
        protected void tableSetTransactionStageDelete(TransactionEventArgs args) {
            events.add("delete:" + args.stage());
        }
    }

    //  ● Fixtures
    /** Registers a private SQLite connection and declares an item with a string key. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        info.setName("Local" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("module.db"));
        Db.connections().add(info);
        store = new SqlStore(info);
        TypeStore.register(TestModule.class);
        definition.setName("CustomerModule");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Name");
    }
    /** Releases local registrations after each scenario. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Adds two nested detail levels. */
    private void addDetails() {
        var address = definition.table().addDetail("Address", "Id", "CustomerId");
        address.addStringId();
        address.addString("CustomerId", 40);
        address.addString("Name");
        var phone = address.addDetail("Phone", "Id", "AddressId");
        phone.addStringId();
        phone.addString("AddressId", 40);
        phone.addString("Name");
    }

    //  ● Factories
    /** A registered description can produce independent editing sessions. */
    @Test
    void createsIndependentModules() throws SQLException {
        addDetails();
        definition.setClassName(TestModule.class.getName());
        DataRegistry.modules().add(definition);
        try (var first = DataRegistry.createModule("CUSTOMERMODULE", context);
                var other = DataRegistry.createModule("CustomerModule")) {
            assertSame(context, assertInstanceOf(TestModule.class, first).seenContext);
            assertEquals("42", first.currentUserId());
            assertNull(other.currentUserId());
            assertSame(definition, first.moduleDef());
            assertSame(definition, other.moduleDef());
            assertNotSame(first.itemTable(), other.itemTable());
            assertNotSame(first.store(), other.store());
            assertEquals("CustomerModule", first.name());
            assertEquals(first.name(), first.toString());
            assertEquals(DataMode.None, first.state());
            assertNull(first.currentRow());
            assertNull(first.id());
            assertNull(first.lastTableSetResult());
            assertNull(first.lastCommittedId());
            assertNull(first.lastEditedId());
            assertNull(first.lastDeletedId());
            assertSame(first.itemTable(), first.rowProviderHost());
            assertEquals(3, first.tables().size());
            assertSame(first.itemTable(), first.getTable("ADDRESS").master());
            assertSame(first.getTable("Address"), first.getTable("phone").master());
            assertTrue(first.tableExists("PHONE"));
            assertNull(first.findTable("List"));
            assertThrows(NoSuchElementException.class, () -> first.getTable("Missing"));
            assertTrue(first.getTable("Phone").detailsActive());
            first.setDetailsActive(false);
            assertFalse(first.getTable("Phone").detailsActive());
            first.setDetailsActive(true);
            assertTrue(first.detailsActive());
            assertTrue(first.getTable("Phone").sqls().selectSql().contains("from Phone"));
            assertEquals(1, definition.selectList().size());
            assertEquals("select * from Customer", definition.selectList().get("default").sqlText());
            assertSame(definition, definition.selectList().getFirst().owner());
            assertThrows(IllegalStateException.class, () -> first.initialize(definition));
            assertSame(context, first.userContext());
        } finally {
            DataRegistry.modules().remove(definition);
        }
    }
    /** Denial must prevent both factory construction and direct initialization. */
    @Test
    void enforcesAccessBeforeConstruction() throws SQLException {
        definition.setClassName(TestModule.class.getName()).setSecurityLevel(UserLevel.Admin);
        int before = TestModule.constructions;
        assertThrows(SecurityException.class, definition::create);
        assertEquals(before, TestModule.constructions);
        try (var module = new DataModule()) {
            assertThrows(SecurityException.class, () -> module.initialize(definition));
            assertThrows(SecurityException.class, () -> module.initialize(definition, new UserContext(null)));
            assertFalse(module.isInitialized());
            module.initialize(definition, context);
            assertSame(context, module.userContext());
        }
    }
    /** Explicit list SQL is retained without executing it or adding DEFAULT. */
    @Test
    void preservesExplicitList() throws SQLException {
        var select = definition.selectList().add("Active", "select Id from Customer");
        try (var module = definition.create()) {
            assertEquals(DataModule.class, module.getClass());
            assertEquals(List.of(select), module.moduleDef().selectList());
            assertSame(definition, select.owner());
            assertTrue(module.listTable().rows().isEmpty());
            assertTrue(module.itemTable().rows().isEmpty());
        }
    }

    //  ● Recovery and disposal
    /** Failing during connection resolution or stock loading permits another attempt. */
    @Test
    void retriesAfterConnectionAndStockFailure() throws SQLException {
        definition.setConnectionName("Missing" + info.name());
        definition.stocks().add("Country", null);
        try (var module = new DataModule()) {
            assertThrows(NoSuchElementException.class, () -> module.initialize(definition, context));
            assertNull(module.userContext());
            definition.setConnectionName(info.name());
            assertThrows(SQLException.class, () -> module.initialize(definition, context));
            assertNull(module.moduleDef());
            assertNull(module.tables());
            assertNull(module.store());
            assertNull(module.stocks());
            assertNull(module.userContext());
            store.execSql("create table Country(Id text primary key)");
            module.initialize(definition);
            assertTrue(module.isInitialized());
            assertNull(module.currentUserId());
            assertEquals("select * from Country", module.stocks().get("country").sqls().selectSql());
            assertFalse(module.tableExists("Country"));
        }
    }
    /** Failure after publication cleans up the old tree and session before retry. */
    @Test
    void retriesAfterDefaultFailure() throws SQLException {
        try (var module = new TestModule()) {
            module.failDefaults = true;
            assertThrows(SQLException.class, () -> module.initialize(definition, context));
            var tblPrevious = module.tblSeen;
            assertTrue(tblPrevious.isClosed());
            assertNull(module.userContext());
            assertNull(module.itemTable());
            assertNull(module.listTable());
            assertNull(module.tableSet);
            module.failDefaults = false;
            module.initialize(definition, context);
            assertNotSame(tblPrevious, module.itemTable());
            assertSame(module.tblSeen, module.itemTable());
            assertEquals(1, definition.selectList().size());
        }
    }
    /** Closing is final and releases only the module's own tables. */
    @Test
    void closesOwnedTablesOnce() throws SQLException {
        addDetails();
        definition.stocks().add("Stock", "select 1 as Id");
        try (var tblForeign = new MemTable("ForeignTable"); var module = definition.create(context)) {
            var tblList = module.listTable();
            var tblStock = module.stocks().getFirst();
            var tblDetail = module.getTable("Phone");
            var tblItem = module.itemTable();
            module.tables().remove(tblDetail);
            module.tables().add(tblForeign);
            module.close();
            module.close();
            assertTrue(tblDetail.isClosed());
            assertTrue(tblItem.isClosed());
            assertTrue(tblList.isClosed());
            assertTrue(tblStock.isClosed());
            assertFalse(tblForeign.isClosed());
            assertFalse(module.isInitialized());
            assertThrows(IllegalStateException.class, () -> module.initialize(definition));
            assertSame(info, Db.getConnectionInfo(info.name()));
        }
    }

    //  ● Table and transaction events
    /** Defaults apply to new detail rows before callbacks and skip disabled events. */
    @Test
    void dispatchesTableHooks() throws SQLException {
        addDetails();
        try (var module = new TestModule()) {
            module.initialize(definition);
            var tblItem = module.itemTable();
            var tblDetail = module.getTable("Address");
            var parent = tblItem.addNewRow();
            assertNotNull(module.id());
            assertEquals(parent.get("Id"), module.id());
            assertFalse(module.events.contains("defaults:Customer"));
            module.events.clear();
            var child = tblDetail.addNewRow();
            assertEquals(module.id(), child.get("CustomerId"));
            assertEquals("Default", child.get("Name"));
            assertTrue(module.events.indexOf("defaults:Address") >= 0);
            assertTrue(module.events.indexOf("defaults:Address") < module.events.indexOf("adding:Address"));
            assertEquals("added:Address", module.events.getLast());
            module.events.clear();
            child.set("Name", "Changed");
            assertEquals(List.of("changing:Address", "changed:Address"), module.events);
            module.failEdit = true;
            var failure = assertThrows(TripousRuntimeException.class, () -> child.set("Name", "Rejected"));
            assertInstanceOf(SQLException.class, failure.getCause());
            assertEquals("Changed", child.get("Name"));
            module.events.clear();
            tblItem.setEventsDisabled(true);
            try {
                assertNull(tblDetail.addNewRow().get("Name"));
                tblItem.deleteRow(parent);
            } finally {
                tblItem.setEventsDisabled(false);
            }
            assertTrue(module.events.isEmpty());
            assertEquals(2, tblDetail.rowCount());
        }
    }
    /** Cascades remove the deepest descendants before notifying their parents. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void respectsCascadePolicy(boolean cascade) throws SQLException {
        addDetails();
        definition.setCascadeDeletes(cascade);
        try (var module = new TestModule()) {
            module.initialize(definition);
            var parent = module.itemTable().addNewRow();
            module.getTable("Address").addNewRow();
            module.getTable("Phone").addNewRow();
            module.events.clear();
            module.itemTable().deleteRow(parent);
            assertEquals(cascade ? 0 : 1, module.getTable("Address").rowCount());
            assertEquals(cascade ? 0 : 1, module.getTable("Phone").rowCount());
            assertEquals(cascade ? List.of("deleting:Phone", "deleting:Address", "deleting:Customer")
                    : List.of("deleting:Customer"), module.events);
        }
    }
    /** Uses the generated statements to reload two detail levels from a fresh session. */
    @Test
    void persistsAndReloadsTheConnectedTree() throws SQLException {
        addDetails();
        store.execSql("create table Customer(Id text primary key, Name text)");
        store.execSql("create table Address(Id text primary key, CustomerId text, Name text)");
        store.execSql("create table Phone(Id text primary key, AddressId text, Name text)");
        Object id;
        try (var module = definition.create()) {
            module.itemTable().addNewRow().set("Name", "Theo");
            module.getTable("Address").addNewRow().set("Name", "Athens");
            module.getTable("Phone").addNewRow().set("Name", "Office");
            var result = module.tableSet.commit(false);
            assertEquals(TableSetResultStatus.Success, result.status(), () -> String.valueOf(result.exception()));
            id = result.id();
        }
        try (var module = definition.create()) {
            var result = module.tableSet.load(id);
            assertEquals(TableSetResultStatus.Success, result.status(), () -> String.valueOf(result.exception()));
            assertEquals(id, module.id());
            assertEquals("Athens", module.getTable("Address").currentRow().get("Name"));
            assertEquals("Office", module.getTable("Phone").currentRow().get("Name"));
        }
    }
    /** Exercises generated SQL and both transaction subscriptions through the protected table set. */
    @Test
    void connectsTableSetAndRowVersion() throws SQLException {
        store.execSql("create table Customer(Id text primary key, Name text, Version text not null)");
        definition.table().addString("Version", 36);
        definition.setRowVersionFieldName("Version");
        try (var module = new TestModule()) {
            module.initialize(definition);
            var row = module.itemTable().addNewRow();
            row.set("Name", "Theo");
            var saved = module.tableSet.commit(false);
            assertEquals(TableSetResultStatus.Success, saved.status(), () -> String.valueOf(saved.exception()));
            assertEquals(row.get("Id"), saved.id());
            assertEquals(row.get("Version"), store.selectResult("select Version from Customer"));
            assertTrue(module.events.contains("commit:Commit"));
            var deleted = module.tableSet.delete(saved.id());
            assertEquals(TableSetResultStatus.Success, deleted.status(), () -> String.valueOf(deleted.exception()));
            assertTrue(module.events.contains("delete:Commit"));
        }
    }
}
