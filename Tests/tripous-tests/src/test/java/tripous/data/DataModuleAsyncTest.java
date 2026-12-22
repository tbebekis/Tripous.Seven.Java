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
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local IDataModule operations against SQLite on the caller's thread. */
class DataModuleAsyncTest {
    private final DbConnectionInfo info = new DbConnectionInfo();
    private final ModuleDef definition = new ModuleDef();

    //  ● Fixtures
    /** Defines a private customer tree with two detail levels. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        info.setName("Local" + UUID.randomUUID());
        info.setConnectionString("Database=" + directory.resolve("local.db"));
        Db.connections().add(info);
        var store = new SqlStore(info);
        store.execSql("create table Customer(Id text primary key, Name text not null)");
        store.execSql("create table Address(Id text primary key, CustomerId text, City text)");
        store.execSql("create table Phone(Id text primary key, AddressId text)");
        definition.setName("Customers");
        definition.setConnectionName(info.name());
        definition.table().setName("Customer");
        definition.table().addStringId();
        definition.table().addString("Name");
        var address = definition.table().addDetail("Address", "Id", "CustomerId");
        address.addStringId();
        address.addString("CustomerId", 40);
        address.addString("City");
        var phone = address.addDetail("Phone", "Id", "AddressId");
        phone.addStringId();
        phone.addString("AddressId", 40);
        definition.selectList().add("Customers", "select Id, Name from Customer").addFilter("Name");
    }
    /** Releases the connection and metadata cache. */
    @AfterEach
    void restore() {
        Db.connections().remove(info.name());
        DbSchemas.remove(info.name());
    }
    /** Requires completion before the caller receives the local stage. */
    private static <T> T completed(CompletionStage<T> stage) {
        var future = stage.toCompletableFuture();
        assertTrue(future.isDone());
        return future.join();
    }
    /** Returns the original cause of an already failed local stage. */
    private static Throwable failure(CompletionStage<?> stage) {
        var future = stage.toCompletableFuture();
        assertTrue(future.isCompletedExceptionally());
        return assertThrows(CompletionException.class, future::join).getCause();
    }

    //  ● Local form operations
    /** Composes a save without reselect and loads, filters and deletes through the interface. */
    @Test
    void runsLocalWorkflow() throws SQLException {
        var caller = Thread.currentThread();
        try (var module = new DataModule() {
            //  ● Application hooks
            /** Supplies a default through the regular insert path. */
            @Override
            protected void setDefaultValues() {
                assertSame(caller, Thread.currentThread());
                currentRow().set("Name", "Alice");
            }
            /** Checks that detail defaults run exactly once during addition. */
            @Override
            protected void setDefaultValues(MemTable tbl, DataRow row) {
                assertSame(caller, Thread.currentThread());
                if (tbl.name().equals("Address")) {
                    assertNull(row.get("City"));
                    row.set("City", "Athens");
                }
            }
            /** Checks the fixed local commit policy. */
            @Override
            protected void committing(boolean reselect) {
                assertSame(caller, Thread.currentThread());
                assertFalse(reselect);
            }
        }) {
            module.initialize(definition);
            IDataModule source = module;
            var tblAddress = source.getTable("ADDRESS");
            var tblPhone = source.getTable("phone");
            assertThrows(NoSuchElementException.class, () -> source.getTable(source.listTable().name()));
            var saved = source.insertAsync().thenCompose(ignored -> source.addDetailAsync(tblAddress))
                    .thenCompose(address -> {
                        assertEquals("Athens", address.get("City"));
                        assertEquals(module.id(), address.get("CustomerId"));
                        return source.addDetailAsync(tblPhone);
                    }).thenCompose(phone -> {
                        assertEquals(tblAddress.currentRow().get("Id"), phone.get("AddressId"));
                        assertTrue(source.hasChanges());
                        return source.commitAsync();
                    }).thenApply(ignored -> source.lastCommittedId());
            var id = completed(saved);
            assertNotNull(id);
            assertEquals(module.id(), id);
            assertFalse(source.hasChanges());
            var select = definition.selectList().getFirst();
            assertSame(select.filterDefs(), source.getListFilterDefinitions(select));
            var filters = new SqlFilterDefs();
            filters.add("Name").setValue("Bob");
            assertEquals(0, completed(source.listSelectAsync(select, filters)));
            filters.getFirst().setValue("Alice");
            assertEquals(1, completed(source.listSelectAsync(select, filters)));
            assertEquals(id, source.listTable().rows().getFirst().get("Id"));
            assertNull(completed(source.editAsync(id)));
            assertEquals("Athens", tblAddress.currentRow().get("City"));
            assertEquals(1, tblPhone.rowCount());
            tblAddress.currentRow().set("City", "Pending");
            source.cancel();
            assertEquals("Athens", tblAddress.currentRow().get("City"));
            assertNull(completed(source.deleteAsync(id)));
            assertEquals(id, module.lastDeletedId());
            assertEquals(0, completed(source.listSelectAsync(select, null)));
        }
    }
    /** A missing or invalid ID is a normal completion with an inspectable table set status. */
    @Test
    void completesNormallyWhenEditReturnsFalse() throws SQLException {
        try (var module = definition.create()) {
            assertNull(completed(module.editAsync("Missing")));
            assertEquals(TableSetResultStatus.NotFound, module.lastTableSetResult().status());
            assertNull(completed(module.editAsync(null)));
            assertEquals(TableSetResultStatus.InvalidId, module.lastTableSetResult().status());
            assertEquals(DataMode.None, module.state());
        }
    }
    /** A detail requires a current immediate parent and can be subject to additional application checks. */
    @Test
    void checksParentBeforeAdding() throws SQLException {
        try (var module = new DataModule() {
            //  ● Application checks
            /** Requires a customer name before the first address may be added. */
            @Override
            public boolean canAddDetailLine(MemTable tblDetail) {
                return super.canAddDetailLine(tblDetail) && !currentRow().isNullOrEmpty("Name");
            }
        }) {
            module.initialize(definition);
            var tblAddress = module.getTable("Address");
            var tblPhone = module.getTable("Phone");
            assertFalse(module.canAddDetailLine(null));
            assertFalse(module.canAddDetailLine(module.itemTable()));
            assertFalse(module.canAddDetailLine(tblAddress));
            assertInstanceOf(IllegalStateException.class, failure(module.addDetailAsync(null)));
            completed(module.insertAsync());
            assertInstanceOf(IllegalStateException.class, failure(module.addDetailAsync(tblAddress)));
            assertEquals(0, tblAddress.rowCount());
            module.currentRow().set("Name", "Alice");
            assertTrue(module.canAddDetailLine(tblAddress));
            assertFalse(module.canAddDetailLine(tblPhone));
            assertSame(tblAddress, completed(module.addDetailAsync(tblAddress)).table());
            assertTrue(module.canAddDetailLine(tblPhone));
            module.cancel();
            assertFalse(module.canAddDetailLine(tblPhone));
        }
    }

    //  ● Detail requests
    /** Local and JSON requests check the selected address before creating a phone row. */
    @Test
    void checksSelectedParentBeforeDetailDefaults() throws SQLException {
        class PhoneModule extends DataModule {
            int checks;
            int defaults;

            //  ● Application hooks
            /** Requires a city on the selected address. */
            @Override
            public boolean canAddDetailLine(MemTable tblDetail) {
                checks++;
                return super.canAddDetailLine(tblDetail) && !tblDetail.master().currentRow().isNullOrEmpty("City");
            }
            /** Records whether a phone row reached default assignment. */
            @Override
            protected void setDefaultValues(MemTable tbl, DataRow row) {
                if (tbl.name().equals("Phone")) {
                    defaults++;
                }
            }
        }
        try (var client = new PhoneModule(); var denied = new PhoneModule(); var allowed = new PhoneModule()) {
            client.initialize(definition);
            client.insert();
            var tblAddress = client.getTable("Address");
            var first = tblAddress.addNewRow();
            first.set("City", "Athens");
            var second = tblAddress.addNewRow();
            assertInstanceOf(IllegalStateException.class, failure(client.addDetailAsync(client.getTable("Phone"))));
            assertEquals(1, client.checks);
            assertEquals(0, client.defaults);
            var packet = client.jsonInitialize();
            denied.initialize(definition);
            String secondId = (String) second.get("Id");
            assertThrows(IllegalStateException.class, () -> denied.jsonGetRowDefaults("Phone", secondId, packet));
            assertEquals(secondId, denied.getTable("Address").currentRow().get("Id"));
            assertEquals(1, denied.checks);
            assertEquals(0, denied.defaults);
            assertEquals(0, denied.getTable("Phone").rowCount());
            allowed.initialize(definition);
            String firstId = (String) first.get("Id");
            var result = allowed.jsonGetRowDefaults("Phone", firstId, packet);
            assertEquals(firstId, result.rows().getFirst().data()[1]);
            assertEquals(1, allowed.checks);
            assertEquals(1, allowed.defaults);
        }
    }

    //  ● Failure reporting
    /** Checked and unchecked errors travel through the stage with the original exception intact. */
    @Test
    void reportsFailuresThroughStages() throws SQLException {
        try (var module = definition.create()) {
            var invalid = new SelectDef().setSqlText("select * from MissingTable");
            var selectError = failure(module.listSelectAsync(invalid, null));
            assertInstanceOf(SQLException.class, selectError);
            assertSame(module.lastTableSetResult().exception(), selectError);
            completed(module.insertAsync());
            assertInstanceOf(IllegalStateException.class, failure(module.insertAsync()));
            assertInstanceOf(IllegalStateException.class, failure(module.editAsync("C1")));
            assertInstanceOf(IllegalStateException.class, failure(module.deleteAsync("C1")));
            var error = failure(module.commitAsync());
            assertInstanceOf(SQLException.class, error);
            assertSame(module.lastTableSetResult().exception(), error);
            assertTrue(module.hasChanges());
            assertEquals(DataMode.Insert, module.state());
        }
    }
    /** The final adapter delegates to the synchronous override without scheduling another thread. */
    @Test
    void preservesCheckedOverrideFailure() throws SQLException {
        var caller = Thread.currentThread();
        var error = new SQLException("Rejected");
        try (var module = new DataModule() {
            //  ● Application operations
            /** Rejects the requested key with a checked exception. */
            @Override
            public void delete(Object rowId) throws SQLException {
                assertSame(caller, Thread.currentThread());
                assertEquals("C1", rowId);
                throw error;
            }
        }) {
            module.initialize(definition);
            assertSame(error, failure(module.deleteAsync("C1")));
        }
    }
}
