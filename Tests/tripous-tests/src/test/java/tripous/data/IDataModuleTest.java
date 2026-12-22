/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the form contract without a database or a UI thread. */
class IDataModuleTest {
    /** Test source with a local list and an explicitly completed commit. */
    private static final class Source implements IDataModule, AutoCloseable {
        private final MemTable tblList = new MemTable("List");
        private final MemTable tblItem = new MemTable("Orders");
        private final CompletableFuture<Object> commit = new CompletableFuture<>();
        private Object lastId;

        //  ● Construction
        /** Creates the key columns used by the test source. */
        private Source() {
            tblList.addColumn(new DataColumn<>("Id", Long.class));
            tblItem.addColumn(new DataColumn<>("Id", Long.class));
        }

        //  ● Working tables
        /** Returns the independent list. */
        @Override
        public MemTable listTable() {
            return tblList;
        }
        /** Returns the item root. */
        @Override
        public MemTable itemTable() {
            return tblItem;
        }
        /** Returns the key supplied by a successful completion. */
        @Override
        public Object lastCommittedId() {
            return lastId;
        }
        /** Releases the two tables owned by this source. */
        @Override
        public void close() {
            tblItem.close();
            tblList.close();
        }

        //  ● List operations
        /** Simulates a metadata failure when no filters were declared. */
        @Override
        public SqlFilterDefs getListFilterDefinitions(SelectDef select) throws SQLException {
            if (select.filterDefs().isEmpty()) {
                throw new SQLException("Metadata unavailable");
            }
            return select.filterDefs();
        }
        /** Loads one list row immediately. */
        @Override
        public CompletionStage<Integer> listSelectAsync(SelectDef select, SqlFilterDefs filters) {
            tblList.loadRow(1L);
            return CompletableFuture.completedFuture(tblList.rowCount());
        }

        //  ● Item operations
        /** Adds an unsaved item. */
        @Override
        public CompletionStage<Void> insertAsync() {
            tblItem.addRow(1L);
            return CompletableFuture.completedFuture(null);
        }
        /** Returns the newly attached detail row. */
        @Override
        public CompletionStage<DataRow> addDetailAsync(MemTable tbl) {
            return CompletableFuture.completedFuture(tbl.addNewRow());
        }
        /** Simulates a rejected deletion. */
        @Override
        public CompletionStage<Void> deleteAsync(Object rowId) {
            return CompletableFuture.failedFuture(new SQLException("Delete failed"));
        }
        /** Loads an existing item. */
        @Override
        public CompletionStage<Void> editAsync(Object rowId) {
            tblItem.loadRow(rowId);
            return CompletableFuture.completedFuture(null);
        }
        /** Publishes the key only after the test completes the commit. */
        @Override
        public CompletionStage<Void> commitAsync() {
            return commit.thenAccept(id -> {
                tblItem.acceptChangesAll();
                lastId = id;
            });
        }
        /** Checks the test item's changes. */
        @Override
        public boolean hasChanges() {
            return tblItem.hasChangesAll();
        }
        /** Discards the test item's changes. */
        @Override
        public void cancel() {
            tblItem.rejectChangesAll();
        }
    }

    //  ● Editing modes
    /** Packet values are independent of ordinal positions and cannot be combined. */
    @Test
    void preservesModeValues() {
        assertEquals(0, DataMode.None.value());
        assertEquals(2, DataMode.Insert.value());
        assertEquals(4, DataMode.Edit.value());
        for (var mode : DataMode.values()) {
            assertSame(mode, DataMode.fromValue(mode.value()));
        }
        assertThrows(IllegalArgumentException.class, () -> DataMode.fromValue(1));
        assertThrows(IllegalArgumentException.class, () -> DataMode.fromValue(6));
    }

    //  ● Form contract
    /** The default lookup includes nested details and excludes the separate list. */
    @Test
    void searchesOnlyTheItemTree() {
        try (var source = new Source(); var tblLines = new MemTable("Lines"); var tblLots = new MemTable("Lots")) {
            var tblOrders = source.itemTable();
            var colOrder = new DataColumn<>("OrderId", Long.class);
            var colLine = new DataColumn<>("Id", Long.class);
            var colLotLine = new DataColumn<>("LineId", Long.class);
            tblLines.addColumn(colOrder);
            tblLines.addColumn(colLine);
            tblLots.addColumn(colLotLine);
            tblOrders.details().add(tblLines, tblOrders.findColumn("Id"), colOrder);
            tblLines.details().add(tblLots, colLine, colLotLine);
            assertSame(tblOrders, source.getTable("ORDERS"));
            assertSame(tblLines, source.getTable("lines"));
            assertSame(tblLots, source.getTable("LoTs"));
            assertThrows(NoSuchElementException.class, () -> source.getTable(source.listTable().name()));
            source.editAsync(1L).toCompletableFuture().join();
            var row = source.addDetailAsync(tblLines).toCompletableFuture().join();
            assertSame(tblLines, row.table());
            assertFalse(tblOrders.hasChanges());
            assertTrue(source.hasChanges());
            source.cancel();
            assertFalse(source.hasChanges());
        }
    }
    /** A caller can compose immediate operations with a pending commit. */
    @Test
    void observesCompletionAndCancellation() throws SQLException {
        try (var source = new Source()) {
            IDataModule module = source;
            var select = new SelectDef();
            select.addFilter("Name");
            var filters = module.getListFilterDefinitions(select);
            assertSame(select.filterDefs(), filters);
            assertEquals(1, module.listSelectAsync(select, filters).toCompletableFuture().join());
            module.insertAsync().toCompletableFuture().join();
            assertTrue(module.hasChanges());
            module.cancel();
            assertFalse(module.hasChanges());
            var result = module.insertAsync().thenCompose(ignored -> module.commitAsync())
                    .thenApply(ignored -> module.lastCommittedId()).toCompletableFuture();
            assertFalse(result.isDone());
            assertNull(module.lastCommittedId());
            source.commit.complete(42L);
            assertEquals(42L, result.join());
            assertFalse(module.hasChanges());
        }
    }
    /** Metadata errors are synchronous while deletion failures travel through the stage. */
    @Test
    void distinguishesFailureChannels() {
        try (var source = new Source()) {
            IDataModule module = source;
            assertThrows(SQLException.class, () -> module.getListFilterDefinitions(new SelectDef()));
            var versioned = module.deleteAsync(1L, "01a168cb-0892-4c7a-90cf-768761dbcb78").toCompletableFuture();
            assertInstanceOf(UnsupportedOperationException.class,
                    assertThrows(CompletionException.class, versioned::join).getCause());
            var result = module.deleteAsync(1L).toCompletableFuture();
            var error = assertThrows(CompletionException.class, result::join);
            assertInstanceOf(SQLException.class, error.getCause());
        }
    }
}
