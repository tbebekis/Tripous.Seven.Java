/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;
import tripous.TripousRuntimeException;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the in-memory list and item operations without opening a database. */
class TableSetTest {
    private final SqlStore store = new SqlStore(new DbConnectionInfo());

    //  ● Fixtures
    /** Defines a string-keyed table and optionally attaches it as a detail. */
    private static MemTable table(String name, MemTable tblMaster) {
        var tbl = new MemTable(name);
        tbl.addColumn(new DataColumn<>("Id", String.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        if (tblMaster != null) {
            var colParent = new DataColumn<>("ParentId", String.class);
            tbl.addColumn(colParent);
            tblMaster.details().add(tbl, tblMaster.findColumn("Id"), colParent);
        }
        return tbl;
    }

    //  ● Construction
    /** Every overload requires a store and both tables. */
    @Test
    void requiresStoreAndTables() {
        try (var tblList = new MemTable(); var tblItem = new MemTable()) {
            assertThrows(NullPointerException.class, () -> new TableSet(null, tblList, tblItem));
            assertThrows(NullPointerException.class, () -> new TableSet(store, null, tblItem));
            assertThrows(NullPointerException.class, () -> new TableSet(store, tblList, null));
            assertThrows(NullPointerException.class, () -> new TableSet(store, tblList, tblItem, null));
            var flags = EnumSet.of(TableSetFlags.GenerateSql);
            assertFalse(new TableSet(store, tblList, tblItem, flags).hasChanges());
            assertFalse(new TableSet(store, tblList, tblItem, flags, "Version").hasChanges());
        }
    }

    //  ● Independent changes
    /** Canceling the list restores its own baseline without touching the item or list details. */
    @Test
    void listCancelAffectsOnlyTheList() {
        try (var tblList = table("List", null); var tblChild = table("Child", tblList);
             var tblItem = table("Item", null)) {
            var tables = new TableSet(store, tblList, tblItem);
            var modified = tblList.loadRow("GR", "Greece");
            var deleted = tblList.loadRow("IT", "Italy");
            modified.set("Name", "Changed");
            deleted.remove();
            var added = tblList.addRow("ES", "Spain");
            tblChild.loadRow("A", "Original", "GR").set("Name", "Changed");
            assertFalse(tables.hasChanges());
            tblItem.addNewRow();
            tables.listCancel();
            assertEquals(List.of(modified, deleted), tblList.rows());
            assertEquals("Greece", modified.get("Name"));
            assertEquals(DataRowState.Detached, added.state());
            assertFalse(tblList.hasChanges());
            assertTrue(tblChild.hasChanges());
            assertTrue(tables.hasChanges());
        }
    }
    /** Accept and reject reach the deepest details and leave pending list edits alone. */
    @Test
    void tracksThreeLevelsIndependentlyOfList() {
        try (var tblList = table("List", null); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem); var tblLeaf = table("Phone", tblDetail)) {
            var tables = new TableSet(store, tblList, tblItem);
            tblList.addNewRow();
            var item = tblItem.addRow("C", "Customer");
            var detail = tblDetail.addRow("D", "Contact", null);
            var leaf = tblLeaf.addRow("P", "Phone", null);
            assertEquals("C", detail.get("ParentId"));
            assertEquals("D", leaf.get("ParentId"));
            assertTrue(tables.hasChanges());
            tables.acceptChanges();
            assertFalse(tables.hasChanges());
            leaf.remove();
            assertTrue(tables.hasChanges());
            detail.set("Name", "Changed");
            item.set("Name", "Changed");
            tables.rejectChanges();
            assertEquals("Customer", item.get("Name"));
            assertEquals("Contact", detail.get("Name"));
            assertEquals(DataRowState.Unchanged, leaf.state());
            assertSame(leaf, tblLeaf.currentRow());
            assertFalse(tables.hasChanges());
            assertTrue(tblList.hasChanges());
        }
    }

    //  ● Item preparation
    /** Clearing drops all row versions while retaining schema, SQL and detail relations. */
    @Test
    void emptiesTreeAndPreservesConfiguration() {
        try (var tblList = new MemTable(); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem); var tblLeaf = table("Phone", tblDetail)) {
            var tables = new TableSet(store, tblList, tblItem);
            tblItem.sqls().setSelectRowSql("select * from Customer where Id = :Id");
            var colId = tblItem.findColumn("Id");
            var item = tblItem.loadRow("C", "Old");
            var detail = tblDetail.loadRow("D", "Contact", "C");
            var leaf = tblLeaf.loadRow("P", "Phone", "D");
            leaf.remove();
            detail.set("Name", "Modified");
            item.set("Name", "Modified");
            tables.processEmpty();
            for (var tbl : List.of(tblItem, tblDetail, tblLeaf)) {
                assertTrue(tbl.isEmpty());
                assertNull(tbl.currentRow());
                assertFalse(tbl.eventsDisabled());
            }
            for (var row : List.of(item, detail, leaf)) {
                assertEquals(DataRowState.Detached, row.state());
            }
            assertFalse(tables.hasChanges());
            assertSame(colId, tblItem.findColumn("Id"));
            assertSame(tblDetail, tblItem.details().get("Contact"));
            assertSame(tblLeaf, tblDetail.details().get("Phone"));
            assertEquals("select * from Customer where Id = :Id", tblItem.sqls().selectRowSql());
        }
    }
    /** The work view publishes each transition once and row events remain suspended. */
    @Test
    void insertsOneGuidRowWithoutDuplicateNotifications() {
        try (var tblList = new MemTable(); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem)) {
            var tables = new TableSet(store, tblList, tblItem);
            tblItem.loadRow("C", "Old");
            tblDetail.loadRow("D", "Contact", "C");
            var changes = new ArrayList<DataRow>();
            var events = new ArrayList<DataTableEvent.Kind>();
            tblItem.addCurrentRowChangedListener(args -> changes.add(args.row()));
            tblItem.addTableListener(event -> events.add(event.kind()));
            tblDetail.addTableListener(event -> events.add(event.kind()));
            ITransactionListener listener = args -> fail("Memory edits must not start a transaction");
            tables.addTransactionStageCommitListener(listener);
            tables.addTransactionStageDeleteListener(listener);
            tables.processInsert();
            tables.removeTransactionStageCommitListener(listener);
            tables.removeTransactionStageDeleteListener(listener);
            assertEquals(1, tblItem.rowCount());
            var row = tblItem.rows().getFirst();
            assertEquals(DataRowState.Added, row.state());
            assertNotNull(UUID.fromString((String) row.get("Id")));
            assertSame(row, tblItem.currentRow());
            assertEquals(2, changes.size());
            assertNull(changes.getFirst());
            assertSame(row, changes.getLast());
            assertTrue(tblDetail.isEmpty());
            assertFalse(events.isEmpty());
            assertTrue(events.stream().allMatch(kind -> kind == DataTableEvent.Kind.BatchModified));
        }
    }
    /** Temporary keys and defaults are available before the expression is evaluated. */
    @Test
    void insertsWithIntegerKeysAndCalculatedDefaults() {
        for (var type : List.of(DataFieldType.Integer, DataFieldType.Int64)) {
            var def = new TableDef();
            def.setName("Item");
            def.addId("Id", type);
            def.addInteger("Units").setDefaultValue("3");
            def.addInt64("Result").setExpression("Units + Id");
            try (var tblList = new MemTable(); var tblItem = def.createDescriptorTable()) {
                var tables = new TableSet(store, tblList, tblItem);
                tables.processInsert();
                var row = tblItem.currentRow();
                assertEquals(type.getJavaType(), row.get("Id").getClass());
                assertEquals(-1L, ((Number) row.get("Id")).longValue());
                assertEquals(3, row.get("Units"));
                assertEquals(2L, row.get("Result"));
                assertTrue(tables.hasChanges());
            }
        }
    }
    /** An outer suspension remains in force across both phases of insertion. */
    @Test
    void respectsOuterSuspension() {
        try (var tblList = new MemTable(); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem)) {
            var tables = new TableSet(store, tblList, tblItem);
            tblItem.loadRow("C", "Old");
            var changes = new ArrayList<DataRow>();
            tblItem.addCurrentRowChangedListener(args -> changes.add(args.row()));
            tblItem.setEventsDisabled(true);
            try {
                tables.processInsert();
                assertTrue(changes.isEmpty());
                assertTrue(tblItem.eventsDisabled());
                assertTrue(tblDetail.eventsDisabled());
            } finally {
                tblItem.setEventsDisabled(false);
            }
            assertEquals(tblItem.rows(), changes);
            assertSame(tblItem.rows().getFirst(), tblItem.currentRow());
        }
    }
    /** Repeated item preparation exposes each new parent to the next level before events resume. */
    @Test
    void preparesSuccessiveTreesDuringOuterSuspension() {
        try (var tblList = new MemTable(); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem); var tblLeaf = table("Phone", tblDetail)) {
            var tables = new TableSet(store, tblList, tblItem);
            var events = new ArrayList<String>();
            var positions = new ArrayList<DataView.PositionChangedArgs>();
            for (var tbl : List.of(tblItem, tblDetail, tblLeaf)) {
                tbl.addTableListener(event -> events.add(tbl.name() + ":" + event.kind()));
                tbl.dataView().addChangeListener(() -> events.add(tbl.name()));
                tbl.addCurrentRowChangedListener(positions::add);
            }
            tblItem.setEventsDisabled(true);
            try {
                for (String name : List.of("First", "Second")) {
                    tables.processInsert();
                    var item = tblItem.currentRow();
                    assertSame(tblItem.rows().getFirst(), item);
                    item.set("Name", name);
                    assertNull(tblDetail.currentRow());
                    assertNull(tblLeaf.currentRow());
                    var detail = tblDetail.addNewRow();
                    assertSame(detail, tblDetail.currentRow());
                    assertEquals(item.get("Id"), detail.get("ParentId"));
                    var leaf = tblLeaf.addNewRow();
                    assertSame(leaf, tblLeaf.currentRow());
                    assertEquals(detail.get("Id"), leaf.get("ParentId"));
                    assertTrue(events.isEmpty());
                    assertTrue(positions.isEmpty());
                    if (name.equals("First")) {
                        tables.processEmpty();
                        assertNull(tblItem.currentRow());
                        assertNull(tblDetail.currentRow());
                        assertNull(tblLeaf.currentRow());
                    }
                }
            } finally {
                tblItem.setEventsDisabled(false);
            }
            assertEquals("Second", tblItem.currentRow().get("Name"));
            assertEquals(6, events.size());
            assertEquals(3, positions.size());
            for (var change : positions) {
                assertNull(change.previousRow());
                assertEquals(DataRowState.Added, change.row().state());
            }
        }
    }
    /** A failed calculation restores event delivery and permits another attempt. */
    @Test
    void restoresEventsAfterFailedInsert() {
        try (var tblList = new MemTable(); var tblItem = table("Customer", null);
             var tblDetail = table("Contact", tblItem)) {
            var tables = new TableSet(store, tblList, tblItem);
            var colDivisor = new DataColumn<>("Divisor", Integer.class);
            colDivisor.setDefaultValue(0);
            tblItem.addColumn(colDivisor);
            var colResult = new DataColumn<>("Result", Integer.class);
            tblItem.addColumn(colResult);
            colResult.setExpression("12 / Divisor");
            assertThrows(TripousRuntimeException.class, tables::processInsert);
            assertFalse(tblItem.eventsDisabled());
            assertFalse(tblDetail.eventsDisabled());
            assertTrue(tblItem.isEmpty());
            colDivisor.setDefaultValue(3);
            tables.processInsert();
            assertEquals(4, tblItem.currentRow().get(colResult));
        }
    }
}
