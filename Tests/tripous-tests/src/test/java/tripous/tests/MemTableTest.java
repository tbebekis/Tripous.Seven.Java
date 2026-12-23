/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.DataTableEvent;
import tripous.data.MemTable;
import tripous.data.IRowProviderHost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Tests master-detail selection through the dedicated work views. */
class MemTableTest {
    //  ● Direct detail collection
    /** Makes direct details available by index and through read-only snapshots. */
    @Test
    void exposesDirectDetailsInRegistrationOrder() {
        try (var tblRoot = new MemTable(); var tblFirst = new MemTable(); var tblSecond = new MemTable()) {
            var details = tblRoot.details();
            assertTrue(details.isEmpty());
            assertThrows(NullPointerException.class, () -> tblRoot.addDetail(null));
            assertThrows(NullPointerException.class, () -> tblRoot.removeDetail(null));
            tblRoot.addDetail(tblFirst);
            tblRoot.addDetail(tblSecond);
            assertEquals(2, details.size());
            assertSame(tblSecond, details.get(1));
            assertThrows(IndexOutOfBoundsException.class, () -> details.get(2));
            var snapshot = tblRoot.getDetails();
            assertThrows(UnsupportedOperationException.class, snapshot::clear);
            var iterator = details.iterator();
            assertSame(tblFirst, iterator.next());
            assertThrows(UnsupportedOperationException.class, iterator::remove);
            var visited = new ArrayList<MemTable>();
            for (var tblDetail : details) {
                visited.add(tblDetail);
                tblRoot.removeDetail(tblDetail);
            }
            assertEquals(List.of(tblFirst, tblSecond), snapshot);
            assertEquals(snapshot, visited);
            assertTrue(details.isEmpty());
            assertNull(tblFirst.master());
            assertFalse(details.remove(tblFirst));
            assertThrows(IllegalStateException.class, () -> tblRoot.removeDetail(tblFirst));
        }
    }
    /** Detaches siblings in reverse order while retaining user filters and independent activation levels. */
    @Test
    void clearsActiveDetailsWithoutBreakingTheirSubtrees() {
        try (var tblRoot = new MemTable(); var tblFirst = new MemTable();
             var tblSecond = new MemTable(); var tblChild = new MemTable()) {
            for (var tbl : List.of(tblRoot, tblFirst, tblSecond, tblChild)) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
                tbl.loadRow(1);
                tbl.loadRow(2);
                tbl.loadRow(3);
            }
            tblFirst.setUserRowFilter("Id < 3");
            tblFirst.setDetailField("Id");
            tblSecond.setDetailField("Id");
            tblChild.setDetailField("Id");
            tblFirst.addDetail(tblChild);
            tblFirst.setDetailsActive(true);
            tblRoot.addDetail(tblFirst);
            tblRoot.addDetail(tblSecond);
            tblRoot.setDetailsActive(true);
            tblRoot.setDetailsActive(true);
            assertEquals(1, tblFirst.dataView().rows().size());
            var removed = new ArrayList<MemTable>();
            tblFirst.addMasterChangedListener(args -> removed.add(args.detail()));
            tblSecond.addMasterChangedListener(args -> removed.add(args.detail()));
            tblRoot.details().clear();
            tblRoot.details().clear();
            assertEquals(List.of(tblSecond, tblFirst), removed);
            assertTrue(tblRoot.details().isEmpty());
            assertNull(tblFirst.master());
            assertNull(tblSecond.master());
            assertFalse(tblSecond.detailsActive());
            assertEquals("", tblFirst.detailRowFilter());
            assertEquals("Id < 3", tblFirst.userRowFilter());
            assertEquals(2, tblFirst.dataView().rows().size());
            assertSame(tblFirst, tblChild.master());
            assertTrue(tblFirst.detailsActive());
            tblFirst.setCurrentRow(tblFirst.dataView().rows().getLast());
            assertEquals(2, tblChild.currentRow().get("Id"));
            tblFirst.setDetailsActive(false);
            assertEquals(3, tblChild.dataView().rows().size());
            tblRoot.setDetailsActive(false);
            assertTrue(tblRoot.detailsActive());
            tblRoot.addDetail(tblSecond);
            assertEquals(1, tblSecond.dataView().rows().size());
            tblRoot.setDetailsActive(false);
            assertEquals(3, tblSecond.dataView().rows().size());
        }
    }
    /** Checks all siblings for pending loads before disconnecting any of them. */
    @Test
    void refusesToClearDetailsDuringAnIndependentLoad() {
        try (var tblRoot = new MemTable(); var tblFirst = new MemTable(); var tblSecond = new MemTable()) {
            tblRoot.addDetail(tblFirst);
            tblRoot.addDetail(tblSecond);
            tblFirst.beginDataLoad();
            try {
                assertThrows(IllegalStateException.class, tblRoot.details()::clear);
                assertEquals(List.of(tblFirst, tblSecond), tblRoot.getDetails());
                assertSame(tblRoot, tblSecond.master());
            } finally {
                tblFirst.endDataLoad();
            }
            tblRoot.details().clear();
            assertTrue(tblRoot.details().isEmpty());
        }
    }

    //  ● Master-detail selection
    /** Keeps detail selection tied to the work view when the default view selects another row. */
    @Test
    void followsTheWorkViewIndependentlyOfTheDefaultView() {
        try (var tblCustomers = new MemTable(); var tblContacts = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colCustomerId = new DataColumn<>("CustomerId", Long.class);
            tblCustomers.addColumn(colId);
            tblContacts.addColumn(colCustomerId);
            var dana = tblCustomers.loadRow(1L);
            var alex = tblCustomers.loadRow(2L);
            var danaContact = tblContacts.loadRow(1L);
            var alexContact = tblContacts.loadRow(2L);

            tblCustomers.details().add(tblContacts, colId, colCustomerId);
            tblCustomers.setDetailsActive(true);
            assertEquals(List.of(tblContacts), tblCustomers.details().tables());
            assertEquals(List.of(danaContact), tblContacts.dataView().rows());

            tblCustomers.setCurrentRow(alex);
            assertEquals(List.of(alexContact), tblContacts.dataView().rows());
            tblCustomers.defaultView().select(alex);
            tblCustomers.defaultView().select(dana);
            assertSame(dana, tblCustomers.defaultView().current());
            assertSame(alex, tblCustomers.currentRow());
            assertEquals(List.of(alexContact), tblContacts.dataView().rows());
            assertEquals(List.of(danaContact, alexContact), tblContacts.defaultView().rows());

            tblCustomers.dataView().select(dana);
            assertSame(dana, tblCustomers.currentRow());
            assertEquals(List.of(danaContact), tblContacts.dataView().rows());
        }
    }

    //  ● Detail row creation
    /** Assigns the work view's master key and rejects insertion without a current master. */
    @Test
    void initializesDetailRowsFromTheMasterWorkView() {
        try (var tblCustomers = new MemTable(); var tblContacts = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colCustomerId = new DataColumn<>("CustomerId", Long.class);
            tblCustomers.addColumn(colId);
            tblContacts.addColumn(colCustomerId);
            var dana = tblCustomers.loadRow(1L);
            var alex = tblCustomers.loadRow(2L);
            tblCustomers.details().add(tblContacts, colId, colCustomerId);
            tblCustomers.setCurrentRow(alex);
            tblCustomers.defaultView().select(dana);

            var draft = tblContacts.newRow();
            assertEquals(2L, draft.get(colCustomerId));
            tblContacts.addRow(draft);
            var supplied = tblContacts.addRow(99L);
            assertEquals(2L, supplied.get(colCustomerId));
            var addedThroughView = tblContacts.dataView().addRow(Map.of("CustomerId", 99L));
            assertEquals(2L, addedThroughView.get(colCustomerId));

            tblCustomers.setCurrentRow(null);
            assertThrows(IllegalStateException.class, tblContacts::newRow);
            assertThrows(IllegalStateException.class, tblContacts::addEmptyRow);
            assertThrows(IllegalStateException.class, () -> tblContacts.dataView().addRow(Map.of()));
            assertEquals(List.of(draft, supplied, addedThroughView), tblContacts.rows());
        }
    }
    /** Filters and inserts detail rows using both parts of the configured key. */
    @Test
    void matchesAndCopiesTheEntireCompoundKey() {
        try (var tblOrders = new MemTable(); var tblLines = new MemTable()) {
            tblOrders.addColumn(new DataColumn<>("CompanyId", Long.class));
            tblOrders.addColumn(new DataColumn<>("OrderNo", Long.class));
            tblLines.addColumn(new DataColumn<>("CompanyId", Long.class));
            tblLines.addColumn(new DataColumn<>("ParentOrderNo", Long.class));
            var first = tblOrders.loadRow(1L, 10L);
            var second = tblOrders.loadRow(2L, 10L);
            var firstLine = tblLines.loadRow(1L, 10L);
            var secondLine = tblLines.loadRow(2L, 10L);
            tblLines.loadRow(2L, 11L);

            tblOrders.setKeyFields(List.of("CompanyId", "OrderNo"));
            tblOrders.setKeyField("companyId");
            assertEquals(List.of("companyId", "OrderNo"), tblOrders.keyFields());
            tblLines.setMasterFields(List.of("companyId", "OrderNo"));
            tblLines.setDetailFields(List.of("CompanyId", "ParentOrderNo"));
            assertEquals("companyId", tblLines.masterField());
            assertEquals("CompanyId", tblLines.detailField());
            tblOrders.details().add(tblLines);
            tblOrders.setDetailsActive(true);

            tblOrders.setCurrentRow(first);
            assertEquals(List.of(firstLine), tblLines.dataView().rows());
            tblOrders.setCurrentRow(second);
            assertEquals(List.of(secondLine), tblLines.dataView().rows());
            var direct = tblLines.addRow(99L, 99L);
            var viaView = tblLines.dataView().addRow(Map.of("CompanyId", 99L, "ParentOrderNo", 99L));
            assertEquals(Map.of("CompanyId", 2L, "ParentOrderNo", 10L), direct.toObject());
            assertEquals(direct.toObject(), viaView.toObject());
            assertEquals(List.of(secondLine, direct, viaView), tblLines.dataView().rows());
        }
    }

    //  ● Work-view selection
    /** Rejects hidden and invalid requests and tracks selection through filtered row changes. */
    @Test
    void selectsOnlyActiveVisibleRows() {
        try (var tbl = new MemTable(); var tblOther = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            tbl.addColumn(colId);
            var first = tbl.loadRow(1L);
            var second = tbl.loadRow(2L);
            var hidden = tbl.loadRow(9L);
            var deleted = tbl.loadRow(8L);
            tbl.deleteRow(deleted);
            tbl.acceptChanges();
            deleted = tbl.loadRow(7L);
            tbl.deleteRow(deleted);
            var detached = tbl.newRow(6L);
            var foreign = tblOther.loadRow();
            tbl.setUserRowFilter("Id < 7");
            var events = new ArrayList<DataRow>();
            tbl.addCurrentRowChangedListener(args -> events.add(args.row()));

            assertTrue(tbl.trySetCurrentRow(second));
            assertTrue(tbl.trySetCurrentRow(second));
            for (var rejected : List.of(hidden, deleted, detached, foreign)) {
                assertFalse(tbl.trySetCurrentRow(rejected));
                assertSame(second, tbl.currentRow());
            }
            tbl.setCurrentRow(hidden);
            tbl.dataView().sort((left, right) -> Long.compare(right.get(colId), left.get(colId)));
            assertSame(second, tbl.currentRow());
            assertEquals(List.of(second), events);

            second.set(colId, 10L);
            assertSame(first, tbl.currentRow());
            var added = tbl.addRow(3L);
            assertSame(added, tbl.currentRow());
            tbl.rejectChanges();
            assertSame(second, tbl.currentRow());
            tbl.deleteRow(second);
            assertSame(first, tbl.currentRow());
            assertEquals(java.util.Arrays.asList(second, first, null, added, second, first), events);

            assertTrue(tbl.trySetCurrentRow(null));
            assertTrue(tbl.trySetCurrentRow(null));
            assertEquals(7, events.size());
            assertNull(events.getLast());
            tbl.setUserRowFilter("FALSE");
            assertNull(tbl.currentRow());
            assertFalse(tbl.trySetCurrentRow(first));
            assertEquals(7, events.size());
        }
    }

    //  ● Nested detail selection
    /** Shows lots for the current order line and empties the view without a line. */
    @Test
    void followsTheCurrentOrderLineAcrossThreeLevels() {
        try (var tblOrders = new MemTable(); var tblLines = new MemTable(); var tblLots = new MemTable()) {
            var colOrderId = new DataColumn<>("Id", Long.class);
            var colLineId = new DataColumn<>("Id", Long.class);
            var colLineOrderId = new DataColumn<>("OrderId", Long.class);
            var colLotLineId = new DataColumn<>("LineId", Long.class);
            tblOrders.addColumn(colOrderId);
            tblLines.addColumn(colLineId);
            tblLines.addColumn(colLineOrderId);
            tblLots.addColumn(colLotLineId);

            var firstOrder = tblOrders.loadRow(1L);
            var secondOrder = tblOrders.loadRow(2L);
            var emptyOrder = tblOrders.loadRow(3L);
            var firstLine = tblLines.loadRow(11L, 1L);
            var otherLine = tblLines.loadRow(12L, 1L);
            var secondOrderLine = tblLines.loadRow(21L, 2L);
            var firstLot = tblLots.loadRow(11L);
            var otherLot = tblLots.loadRow(12L);
            var secondOrderLot = tblLots.loadRow(21L);
            tblOrders.details().add(tblLines, colOrderId, colLineOrderId);
            tblLines.details().add(tblLots, colLineId, colLotLineId);
            tblOrders.setDetailsActive(true);

            tblOrders.setCurrentRow(firstOrder);
            tblLines.setCurrentRow(firstLine);
            assertEquals(List.of(firstLot), tblLots.dataView().rows());
            var lineEvents = new ArrayList<DataRow>();
            tblLines.addCurrentRowChangedListener(args -> lineEvents.add(args.row()));
            tblLines.setUserRowFilter("Id <> 12");
            assertFalse(tblLines.trySetCurrentRow(otherLine));
            assertFalse(tblLines.trySetCurrentRow(secondOrderLine));
            assertSame(firstLine, tblLines.currentRow());
            assertSame(firstLot, tblLots.currentRow());
            var addedLot = tblLots.addEmptyRow();
            assertEquals(11L, addedLot.get(colLotLineId));
            assertTrue(lineEvents.isEmpty());
            tblLots.deleteRow(addedLot);
            tblLines.setUserRowFilter(null);

            tblLines.setCurrentRow(otherLine);
            assertEquals(List.of(otherLot), tblLots.dataView().rows());

            tblOrders.setCurrentRow(secondOrder);
            assertSame(secondOrderLine, tblLines.currentRow());
            assertEquals(List.of(secondOrderLot), tblLots.dataView().rows());

            tblLines.setCurrentRow(null);
            assertEquals(List.of(secondOrderLine), tblLines.dataView().rows());
            assertEquals(List.of(), tblLots.dataView().rows());

            tblLines.setCurrentRow(secondOrderLine);
            assertEquals(List.of(secondOrderLot), tblLots.dataView().rows());

            tblOrders.setCurrentRow(emptyOrder);
            assertNull(tblLines.currentRow());
            assertNull(tblLots.currentRow());
            assertEquals(List.of(), tblLots.dataView().rows());
            assertEquals(List.of(firstLot, otherLot, secondOrderLot), tblLots.rows());
        }
    }

    //  ● Key field views
    /** Keeps read-only field views and the single-field API in sync. */
    @Test
    void exposesLiveReadOnlyKeyFields() {
        try (var tbl = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colTenant = new DataColumn<>("TenantId", Long.class);
            tbl.addColumn(colId);
            tbl.addColumn(colTenant);
            var row = tbl.loadRow(1L, 42L);
            var keys = tbl.keyFields();
            var masters = tbl.masterFields();
            var details = tbl.detailFields();
            tbl.setKeyFields(List.of("TenantId", "Id"));
            tbl.setMasterFields(List.of("TenantId", "Id"));
            tbl.setDetailFields(List.of("TenantId", "Id"));
            assertEquals(List.of("TenantId", "Id"), keys);
            assertEquals(keys, masters);
            assertEquals(keys, details);
            assertEquals(1, tbl.keyFieldIndex());
            assertSame(colTenant, tbl.keyFieldColumn());
            assertSame(row, tbl.findRowByKey(42L));
            assertThrows(UnsupportedOperationException.class, () -> keys.set(0, "Id"));
            assertThrows(UnsupportedOperationException.class, masters::clear);
            assertThrows(UnsupportedOperationException.class, () -> details.add("Other"));

            tbl.setKeyField("Id");
            tbl.setMasterField("MasterId");
            tbl.setDetailField("DetailId");
            assertEquals(List.of("Id", "Id"), keys);
            assertEquals(List.of("MasterId", "Id"), masters);
            assertEquals(List.of("DetailId", "Id"), details);
            assertSame(row, tbl.findRowByKey(1L));
        }
    }

    //  ● Tree change tracking
    /** Accepts and rejects changes in a subdetail hidden by the current master selection. */
    @Test
    void tracksChangesBeyondTheVisibleRowsInTheTree() {
        try (var tblOrders = new MemTable(); var tblLines = new MemTable(); var tblLots = new MemTable()) {
            var colOrderId = new DataColumn<>("Id", Long.class);
            var colLineId = new DataColumn<>("Id", Long.class);
            var colLineOrderId = new DataColumn<>("OrderId", Long.class);
            var colLotLineId = new DataColumn<>("LineId", Long.class);
            var colLotCode = new DataColumn<>("Code", String.class);
            tblOrders.addColumn(colOrderId);
            tblLines.addColumn(colLineId);
            tblLines.addColumn(colLineOrderId);
            tblLots.addColumn(colLotLineId);
            tblLots.addColumn(colLotCode);

            var order = tblOrders.loadRow(1L);
            tblOrders.loadRow(2L);
            tblLines.loadRow(11L, 1L);
            tblLines.loadRow(21L, 2L);
            var visible = tblLots.loadRow(11L, "Visible");
            var hidden = tblLots.loadRow(21L, "Original");
            tblOrders.details().add(tblLines, colOrderId, colLineOrderId);
            tblLines.details().add(tblLots, colLineId, colLotLineId);
            tblOrders.setDetailsActive(true);
            tblOrders.setCurrentRow(order);
            assertEquals(List.of(visible), tblLots.dataView().rows());

            hidden.set(colLotCode, "Accepted");
            assertFalse(tblOrders.hasChanges());
            assertFalse(tblLines.hasChanges());
            assertTrue(tblOrders.hasChangesAll());
            tblOrders.acceptChangesAll();
            assertFalse(tblOrders.hasChangesAll());
            assertEquals("Accepted", hidden.getOriginal(colLotCode));
            assertEquals(List.of(visible), tblLots.dataView().rows());

            hidden.set(colLotCode, "Discarded");
            tblLots.deleteRow(hidden);
            assertTrue(tblOrders.hasChangesAll());
            tblOrders.rejectChangesAll();
            assertFalse(tblOrders.hasChangesAll());
            assertEquals("Accepted", hidden.get(colLotCode));
            assertEquals(List.of(visible, hidden), tblLots.rows());
            assertEquals(List.of(visible), tblLots.dataView().rows());
            assertSame(order, tblOrders.currentRow());
        }
    }

    //  ● Relation removal
    /** Preserves the user filter while moving a detail from one master to another. */
    @Test
    void detachesFromTheOldMasterAndFollowsTheNewOne() {
        try (var tblOldMaster = new MemTable(); var tblNewMaster = new MemTable(); var tblDetails = new MemTable()) {
            var colOldId = new DataColumn<>("Id", Long.class);
            var colNewId = new DataColumn<>("Id", Long.class);
            var colParentId = new DataColumn<>("ParentId", Long.class);
            var colVisible = new DataColumn<>("Visible", Boolean.class);
            tblOldMaster.addColumn(colOldId);
            tblNewMaster.addColumn(colNewId);
            tblDetails.addColumn(colParentId);
            tblDetails.addColumn(colVisible);

            var oldFirst = tblOldMaster.loadRow(1L);
            var oldSecond = tblOldMaster.loadRow(2L);
            var newFirst = tblNewMaster.loadRow(2L);
            var newSecond = tblNewMaster.loadRow(3L);
            var first = tblDetails.loadRow(1L, true);
            tblDetails.loadRow(1L, false);
            var second = tblDetails.loadRow(2L, true);
            tblDetails.loadRow(2L, false);
            var third = tblDetails.loadRow(3L, true);
            var view = tblDetails.dataView();
            tblDetails.setUserRowFilter("Visible");
            var phases = new java.util.ArrayList<String>();
            tblDetails.addMasterChangingListener(change -> {
                assertSame(change.previousMaster(), tblDetails.master());
                phases.add("changing");
            });
            tblDetails.addMasterChangedListener(change -> {
                assertSame(change.newMaster(), tblDetails.master());
                assertEquals(change.newMaster() == null ? 3 : 1, view.rows().size());
                phases.add("changed");
            });

            tblOldMaster.setDetailsActive(true);
            tblOldMaster.details().add(tblDetails, colOldId, colParentId);
            assertEquals(List.of(first), view.rows());
            assertTrue(tblOldMaster.details().remove(tblDetails));
            assertFalse(tblOldMaster.details().remove(tblDetails));
            assertNull(tblDetails.master());
            assertEquals(List.of(first, second, third), view.rows());
            tblOldMaster.setCurrentRow(oldSecond);
            assertEquals(List.of(first, second, third), view.rows());

            tblNewMaster.setCurrentRow(newFirst);
            tblNewMaster.setDetailsActive(true);
            tblNewMaster.details().add(tblDetails, colNewId, colParentId);
            assertSame(tblNewMaster, tblDetails.master());
            assertEquals(List.of(second), view.rows());
            tblOldMaster.setCurrentRow(oldFirst);
            assertEquals(List.of(second), view.rows());
            tblNewMaster.setCurrentRow(newSecond);
            assertEquals(List.of(third), view.rows());
            assertEquals(List.of("changing", "changed", "changing", "changed", "changing", "changed"), phases);
        }
    }

    //  ● Detail deletion
    /** A normal master deletion leaves its detail rows in the underlying table. */
    @Test
    void leavesDescendantsAloneWhenDeletingTheMasterRow() {
        try (var tblOrders = new MemTable(); var tblLines = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colOrderId = new DataColumn<>("OrderId", Long.class);
            tblOrders.addColumn(colId);
            tblLines.addColumn(colOrderId);
            var order = tblOrders.loadRow(1L);
            var line = tblLines.loadRow(1L);
            tblOrders.details().add(tblLines, colId, colOrderId);
            tblOrders.setDetailsActive(true);

            assertTrue(tblOrders.deleteRow(order));
            assertEquals(List.of(line), tblLines.rows());
            assertFalse(tblLines.hasChanges());
            assertTrue(tblLines.dataView().rows().isEmpty());
        }
    }
    /** Explicit detail deletion reaches hidden descendants and preserves the master and other branches. */
    @Test
    void deletesOnlyTheRequestedRowsHiddenDescendants() {
        try (var tblOrders = new MemTable(); var tblLines = new MemTable(); var tblLots = new MemTable()) {
            var colOrderId = new DataColumn<>("Id", Long.class);
            var colLineId = new DataColumn<>("Id", Long.class);
            var colLineOrderId = new DataColumn<>("OrderId", Long.class);
            var colLotLineId = new DataColumn<>("LineId", Long.class);
            tblOrders.addColumn(colOrderId);
            tblLines.addColumn(colLineId);
            tblLines.addColumn(colLineOrderId);
            tblLots.addColumn(colLotLineId);
            var visibleOrder = tblOrders.loadRow(1L);
            var targetOrder = tblOrders.loadRow(2L);
            var visibleLine = tblLines.loadRow(11L, 1L);
            var hiddenLine = tblLines.loadRow(21L, 2L);
            var visibleLot = tblLots.loadRow(11L);
            var hiddenLot = tblLots.loadRow(21L);
            tblOrders.details().add(tblLines, colOrderId, colLineOrderId);
            tblLines.details().add(tblLots, colLineId, colLotLineId);
            tblOrders.setDetailsActive(true);
            tblOrders.setCurrentRow(visibleOrder);
            tblLines.setUserRowFilter("Id = 11");
            assertEquals(List.of(visibleLine), tblLines.dataView().rows());
            assertEquals(List.of(visibleLot), tblLots.dataView().rows());

            var orderOfDeletion = new java.util.ArrayList<String>();
            tblLots.addTableListener(event -> {
                if (event.kind() == tripous.data.DataTableEvent.Kind.RowRemoved) {
                    orderOfDeletion.add("lot");
                }
            });
            tblLines.addTableListener(event -> {
                if (event.kind() == tripous.data.DataTableEvent.Kind.RowRemoved) {
                    orderOfDeletion.add("line");
                }
            });
            assertEquals(List.of(hiddenLine), tblLines.getChildRows(targetOrder));
            assertEquals(List.of(hiddenLot), tblLots.getChildRows(hiddenLine));
            tblOrders.deleteDetailRows(targetOrder);
            assertEquals(List.of("lot", "line"), orderOfDeletion);
            assertEquals(List.of(visibleOrder, targetOrder), tblOrders.rows());
            assertFalse(tblOrders.hasChanges());
            assertEquals(List.of(visibleLine), tblLines.rows());
            assertEquals(List.of(visibleLot), tblLots.rows());
            assertEquals(List.of(hiddenLine), tblLines.deletedRows());
            assertEquals(List.of(hiddenLot), tblLots.deletedRows());
        }
    }

    //  ● Tree traversal and lookup
    /** Visits each branch before moving to the next registered sibling. */
    @Test
    void flattensTheTreeInMasterFirstDepthFirstOrder() {
        try (var tblRoot = new MemTable(); var tblFirst = new MemTable();
             var tblGrandchild = new MemTable(); var tblSecond = new MemTable()) {
            var colRoot = new DataColumn<>("Id", Long.class);
            var colFirst = new DataColumn<>("RootId", Long.class);
            var colGrandchild = new DataColumn<>("FirstId", Long.class);
            var colSecond = new DataColumn<>("RootId", Long.class);
            tblRoot.addColumn(colRoot);
            tblFirst.addColumn(colFirst);
            tblGrandchild.addColumn(colGrandchild);
            tblSecond.addColumn(colSecond);
            tblRoot.details().add(tblFirst, colRoot, colFirst);
            tblRoot.details().add(tblSecond, colRoot, colSecond);
            tblFirst.details().add(tblGrandchild, colFirst, colGrandchild);

            assertEquals(List.of(tblRoot, tblFirst, tblGrandchild, tblSecond), tblRoot.getTreeAsFlatList());
            assertEquals(List.of(tblFirst, tblGrandchild), tblFirst.getTreeAsFlatList());
            assertEquals(List.of(tblSecond), tblSecond.getTreeAsFlatList());

            assertEquals(0, tblRoot.level());
            assertFalse(tblRoot.isDetail());
            assertEquals(1, tblFirst.level());
            assertTrue(tblFirst.isDetail());
            assertEquals(2, tblGrandchild.level());
            assertTrue(tblRoot.details().remove(tblFirst));
            assertEquals(0, tblFirst.level());
            assertFalse(tblFirst.isDetail());
            assertEquals(1, tblGrandchild.level());
            assertTrue(tblGrandchild.isDetail());
        }
    }
    /** Resolves direct detail names case-insensitively and reports absent descendants. */
    @Test
    void findsDirectDetailsByNameIgnoringCase() {
        try (var tblRoot = new MemTable(); var tblDetail = new MemTable(); var tblGrandchild = new MemTable()) {
            tblRoot.setName("Orders");
            tblDetail.setName("OrderLines");
            tblGrandchild.setName("Lots");
            var colRoot = new DataColumn<>("Id", Long.class);
            var colDetail = new DataColumn<>("OrderId", Long.class);
            var colGrandchild = new DataColumn<>("LineId", Long.class);
            tblRoot.addColumn(colRoot);
            tblDetail.addColumn(colDetail);
            tblGrandchild.addColumn(colGrandchild);
            tblRoot.details().add(tblDetail, colRoot, colDetail);
            tblDetail.details().add(tblGrandchild, colDetail, colGrandchild);

            assertSame(tblDetail, tblRoot.details().find("ORDERLINES"));
            assertSame(tblDetail, tblRoot.details().get("orderlines"));
            assertTrue(tblRoot.details().contains("OrderLINES"));
            assertTrue(tblRoot.details().contains(tblDetail));
            assertEquals("OrderLines", tblDetail.name());
            assertFalse(tblRoot.details().contains(tblGrandchild));
            assertFalse(tblRoot.details().contains("LOTS"));
            assertNull(tblRoot.details().find("missing"));
            assertThrows(NoSuchElementException.class, () -> tblRoot.details().get("missing"));

            IRowProviderHost host = tblRoot;
            assertSame(tblRoot, host.findRowProvider("orders"));
            assertSame(tblDetail, host.getRowProvider("ORDERLINES"));
            assertTrue(host.rowProviderExists("OrderLines"));
            assertFalse(host.rowProviderExists("Lots"));
            assertNull(host.findRowProvider("LOTS"));
            assertThrows(NoSuchElementException.class, () -> host.getRowProvider("Lots"));
            assertEquals(List.of(tblDetail), host.rowProviders());
            assertThrows(UnsupportedOperationException.class, () -> host.rowProviders().clear());
            assertSame(tblGrandchild, tblDetail.getRowProvider("lots"));
        }
    }

    //  ● Tree schema
    /** Rejects duplicate names on attach and detects duplicates introduced by renaming. */
    @Test
    void checksTableNamesIgnoringCaseAcrossTheTree() {
        try (var tblRoot = new MemTable(); var tblChild = new MemTable(); var tblSibling = new MemTable()) {
            tblRoot.setName("Orders");
            tblChild.setName("Lines");
            tblSibling.setName("lINES");
            var colRoot = new DataColumn<>("Id", Long.class);
            var colChild = new DataColumn<>("Id", Long.class);
            var colSibling = new DataColumn<>("Id", Long.class);
            tblRoot.addColumn(colRoot);
            tblChild.addColumn(colChild);
            tblSibling.addColumn(colSibling);

            tblRoot.details().add(tblChild, colRoot, colChild);
            assertThrows(IllegalArgumentException.class,
                    () -> tblRoot.details().add(tblSibling, colRoot, colSibling));
            assertNull(tblSibling.master());
            assertEquals(List.of(tblChild), tblRoot.details().tables());
            tblRoot.checkTopTableErrors();

            tblChild.setName("oRDERS");
            assertTrue(tblRoot.getTopTableErrors().contains("Duplicate table name"));
            assertThrows(IllegalStateException.class, tblRoot::checkTopTableErrors);
        }
    }
    /** Validates every component of a compound relation on attach and during a schema check. */
    @Test
    void detectsIncompatibleCompoundRelationColumns() {
        try (var tblRoot = new MemTable(); var tblDetail = new MemTable()) {
            tblRoot.addColumn(new DataColumn<>("Id", Long.class));
            tblRoot.addColumn(new DataColumn<>("Tenant", Long.class));
            tblDetail.addColumn(new DataColumn<>("Id", Long.class));
            tblDetail.addColumn(new DataColumn<>("ParentId", Long.class));
            tblDetail.addColumn(new DataColumn<>("Tenant", String.class));
            tblDetail.setMasterFields(List.of("Id", "Tenant"));
            tblDetail.setDetailFields(List.of("ParentId", "Tenant"));

            tblRoot.setDetailsActive(true);
            assertThrows(IllegalArgumentException.class, () -> tblRoot.details().add(tblDetail));
            assertNull(tblDetail.master());

            tblDetail.removeColumn("Tenant");
            tblDetail.addColumn(new DataColumn<>("Tenant", Long.class));
            tblRoot.details().add(tblDetail);
            tblRoot.checkTopTableErrors();

            tblDetail.removeColumn("Tenant");
            tblDetail.addColumn(new DataColumn<>("Tenant", String.class));
            assertTrue(tblRoot.getTopTableErrors().contains("incompatible relation columns"));
            assertThrows(IllegalStateException.class, tblRoot::checkTopTableErrors);
        }
    }

    //  ● Whole-tree row removal
    /** Clears all levels and pending deletions while preserving the relation schemas. */
    @Test
    void clearsTheWholeTreeWithoutPendingDeletions() {
        try (var tblRoot = new MemTable(); var tblChild = new MemTable(); var tblLeaf = new MemTable()) {
            var colRoot = new DataColumn<>("Id", Long.class);
            var colChild = new DataColumn<>("ParentId", Long.class);
            var colLeaf = new DataColumn<>("ChildId", Long.class);
            tblRoot.addColumn(colRoot);
            tblChild.addColumn(colChild);
            tblLeaf.addColumn(colLeaf);
            tblRoot.loadRow(1L);
            tblChild.loadRow(1L);
            tblLeaf.loadRow(1L);
            var alreadyDeleted = tblLeaf.loadRow(1L);
            tblLeaf.deleteRow(alreadyDeleted);
            tblRoot.details().add(tblChild, colRoot, colChild);
            tblChild.details().add(tblLeaf, colChild, colLeaf);

            tblRoot.clearAll();

            for (MemTable table : tblRoot.getTreeAsFlatList()) {
                assertTrue(table.rows().isEmpty());
                assertTrue(table.deletedRows().isEmpty());
                assertNull(table.currentRow());
                assertEquals(1, table.columns().size());
            }
            assertSame(tblRoot, tblChild.master());
            assertSame(tblChild, tblLeaf.master());
            assertFalse(tblRoot.hasChangesAll());
        }
    }
    /** Deletes hidden descendants, supports rejection, and accepts deletions by default. */
    @Test
    void deletesTheWholeTreeWithOptionalAcceptance() {
        try (var tblRoot = new MemTable(); var tblChild = new MemTable(); var tblLeaf = new MemTable()) {
            var colRoot = new DataColumn<>("Id", Long.class);
            var colChild = new DataColumn<>("ParentId", Long.class);
            var colLeaf = new DataColumn<>("ChildId", Long.class);
            tblRoot.addColumn(colRoot);
            tblChild.addColumn(colChild);
            tblLeaf.addColumn(colLeaf);
            var root = tblRoot.loadRow(1L);
            var child = tblChild.loadRow(1L);
            var leaf = tblLeaf.loadRow(1L);
            tblRoot.details().add(tblChild, colRoot, colChild);
            tblChild.details().add(tblLeaf, colChild, colLeaf);
            tblRoot.setDetailsActive(true);
            tblChild.setUserRowFilter("FALSE");
            assertTrue(tblLeaf.dataView().rows().isEmpty());

            tblRoot.deleteAll(false);
            assertEquals(List.of(root), tblRoot.deletedRows());
            assertEquals(List.of(child), tblChild.deletedRows());
            assertEquals(List.of(leaf), tblLeaf.deletedRows());
            assertTrue(tblRoot.hasChangesAll());
            tblRoot.rejectChangesAll();
            assertEquals(List.of(root), tblRoot.rows());
            assertEquals(List.of(child), tblChild.rows());
            assertEquals(List.of(leaf), tblLeaf.rows());

            tblRoot.deleteAll();
            assertFalse(tblRoot.hasChangesAll());
            for (MemTable table : tblRoot.getTreeAsFlatList()) {
                assertTrue(table.rows().isEmpty());
                assertTrue(table.deletedRows().isEmpty());
            }
        }
    }

    //  ● Copying
    /** Copies an independent detail tree with the actual registered column mappings. */
    @Test
    void copiesRowsAndNestedDetailsByDefault() {
        try (var tblSource = new MemTable(); var tblLines = new MemTable();
             var tblLots = new MemTable(); var tblTarget = new MemTable()) {
            tblSource.setName("Orders");
            tblLines.setName("Lines");
            tblLots.setName("Lots");
            var colId = new DataColumn<>("Id", Long.class);
            var colLineId = new DataColumn<>("Id", Long.class);
            var colOrder = new DataColumn<>("OrderRef", Long.class);
            var colLot = new DataColumn<>("LineRef", Long.class);
            tblSource.addColumn(colId);
            tblLines.addColumn(colLineId);
            tblLines.addColumn(colOrder);
            tblLots.addColumn(colLot);
            tblSource.loadRow(1L);
            tblSource.loadRow(2L);
            var originalLine = tblLines.loadRow(10L, 1L);
            tblLines.loadRow(20L, 2L);
            tblLots.loadRow(10L);
            var deletedLot = tblLots.loadRow(20L);
            tblLots.deleteRow(deletedLot);
            tblSource.details().add(tblLines, colId, colOrder);
            tblLines.details().add(tblLots, colLineId, colLot);
            tblSource.setDetailsActive(true);

            tblSource.sqls().setSelectSql("SELECT Id FROM Orders");
            tblSource.sqls().displayLabels().put("Id", "Order ID");
            tblLots.sqls().setSelectByMasterIdSql("SELECT LineRef FROM Lots WHERE LineRef = :Id");

            tblTarget.copyFrom(tblSource);
            try (var copiedLines = tblTarget.details().get("Lines");
                 var copiedLots = copiedLines.details().get("Lots")) {
                assertEquals(List.of("Orders", "Lines", "Lots"),
                        tblTarget.getTreeAsFlatList().stream().map(MemTable::name).toList());
                assertEquals(tblSource.sqls().selectSql(), tblTarget.sqls().selectSql());
                assertEquals(tblLots.sqls().selectByMasterIdSql(), copiedLots.sqls().selectByMasterIdSql());
                assertEquals(Map.of("Id", "Order ID"), tblTarget.sqls().displayLabels());
                tblTarget.sqls().displayLabels().put("Id", "Copied order ID");
                assertEquals("Order ID", tblSource.sqls().displayLabels().get("Id"));
                assertNotSame(tblLines, copiedLines);
                assertNotSame(originalLine, copiedLines.rows().getFirst());
                assertNotSame(colOrder, copiedLines.findColumn("OrderRef"));
                assertEquals(List.of(Map.of("LineRef", 10L)), copiedLots.dataView().rows().stream()
                        .map(tripous.data.DataRow::toObject).toList());
                assertEquals(20L, copiedLots.deletedRows().getFirst().get("LineRef"));
                tblTarget.setCurrentRow(tblTarget.rows().getLast());
                assertEquals(20L, copiedLines.currentRow().get("Id"));
                assertEquals(10L, tblLines.currentRow().get("Id"));
            }
        }
    }
    /** Replaces only the target table and detaches its former details. */
    @Test
    void copiesOnlyTheTableWhenDetailsAreExcluded() {
        try (var tblSource = new MemTable(); var tblSourceDetail = new MemTable();
             var tblTarget = new MemTable(); var tblOldDetail = new MemTable()) {
            var colSource = new DataColumn<>("Id", Long.class);
            var colSourceDetail = new DataColumn<>("SourceId", Long.class);
            var colTarget = new DataColumn<>("OldId", Long.class);
            var colOldDetail = new DataColumn<>("OldParentId", Long.class);
            tblSource.addColumn(colSource);
            tblSourceDetail.addColumn(colSourceDetail);
            tblTarget.addColumn(colTarget);
            tblOldDetail.addColumn(colOldDetail);
            var sourceRow = tblSource.loadRow(1L);
            tblSourceDetail.loadRow(1L);
            tblTarget.loadRow(5L);
            var oldDetail = tblOldDetail.loadRow(5L);
            tblSource.details().add(tblSourceDetail, colSource, colSourceDetail);
            tblTarget.details().add(tblOldDetail, colTarget, colOldDetail);
            tblTarget.setUserRowFilter("FALSE");

            tblSource.setKeyFields(List.of("Id", "TenantId"));
            tblSource.setMasterFields(List.of("ParentId", "ParentTenantId"));
            tblSource.setDetailFields(List.of("SourceId", "TenantId"));
            tblSource.setMasterTableName("Parents");
            tblSource.sqls().setDeleteRowSql("DELETE FROM Source WHERE Id = :Id");

            tblTarget.copyFrom(tblSource, false);
            assertEquals(tblSource.keyFields(), tblTarget.keyFields());
            assertEquals(tblSource.masterFields(), tblTarget.masterFields());
            assertEquals(tblSource.detailFields(), tblTarget.detailFields());
            assertEquals("Parents", tblTarget.masterTableName());
            tblTarget.setKeyField("CopiedId");
            assertEquals(List.of("Id", "TenantId"), tblSource.keyFields());
            assertEquals(tblSource.sqls().deleteRowSql(), tblTarget.sqls().deleteRowSql());
            try (var tblCopy = tblSource.copy()) {
                assertEquals(tblSource.sqls().deleteRowSql(), tblCopy.sqls().deleteRowSql());
                assertTrue(tblCopy.details().tables().isEmpty());
            }

            assertEquals(tblSource.name(), tblTarget.name());
            assertEquals(tblSource.toObjectList(), tblTarget.toObjectList());
            assertNotSame(sourceRow, tblTarget.currentRow());
            assertEquals(1L, tblTarget.currentRow().get("Id"));
            assertTrue(tblTarget.details().tables().isEmpty());
            assertNull(tblOldDetail.master());
            assertEquals(List.of(oldDetail), tblOldDetail.rows());
            assertSame(tblSource, tblSourceDetail.master());
        }
    }

    //  ● New row selection
    /** Publishes row creation, insertion, and work-view selection in order. */
    @Test
    void selectsANewVisibleRowBeforeRowAdded() {
        List<Function<MemTable, DataRow>> insertions = List.of(
                MemTable::addNewRow,
                MemTable::addEmptyRow,
                tbl -> tbl.addRow(),
                tbl -> tbl.addRow("New"),
                tbl -> tbl.addRow(tbl.newRow()),
                tbl -> tbl.dataView().addRow(Map.of("Name", "New")));
        for (var insert : insertions) {
            try (var tbl = new MemTable()) {
                var colName = new DataColumn<>("Name", String.class);
                colName.setDefaultValue("New");
                tbl.addColumn(colName);
                var first = tbl.loadRow("Existing");
                var events = new ArrayList<String>();
                tbl.addTableListener(event -> {
                    events.add(event.kind().name());
                    switch (event.kind()) {
                        case NewRowAdding, RowAdding -> {
                            assertEquals(DataRowState.Detached, event.row().state());
                            assertNull(tbl.currentRow());
                        }
                        case RowAdded, NewRowAdded -> {
                            assertSame(event.row(), tbl.currentRow());
                            assertEquals(DataRowState.Added, event.row().state());
                        }
                        default -> throw new AssertionError(event.kind());
                    }
                });
                tbl.dataView().addPositionChangingListener(event -> {
                    assertSame(first, tbl.currentRow());
                    assertNull(event.row());
                    events.add("PositionChanging");
                    return true;
                });
                tbl.dataView().addPositionListener(event -> events.add("PositionChanged"));

                var added = insert.apply(tbl);

                assertEquals("New", added.get(colName));
                assertSame(added, tbl.currentRow());
                assertEquals(List.of("PositionChanging", "PositionChanged", "NewRowAdding", "RowAdding", "PositionChanged", "RowAdded", "NewRowAdded"), events);
            }
        }
    }
    /** Adds a hidden row without selecting it after creation clears the work view. */
    @Test
    void leavesSelectionEmptyWhenTheNewRowIsFilteredOut() {
        try (var tbl = new MemTable()) {
            var colName = new DataColumn<>("Name", String.class);
            colName.setDefaultValue("Hidden");
            tbl.addColumn(colName);
            var first = tbl.loadRow("Visible");
            tbl.setUserRowFilter("Name = 'Visible'");
            var events = new ArrayList<String>();
            tbl.addTableListener(event -> events.add(event.kind().name()));
            tbl.dataView().addPositionListener(event -> events.add("PositionChanged"));

            var added = tbl.addNewRow();

            assertEquals(List.of(first, added), tbl.rows());
            assertEquals(DataRowState.Added, added.state());
            assertEquals(List.of(first), tbl.dataView().rows());
            assertNull(tbl.currentRow());
            assertEquals(List.of("PositionChanged", "NewRowAdding", "RowAdding", "RowAdded", "NewRowAdded"), events);
        }
    }

    /** Clears invalid assignments and new drafts only when the pending editor allows it. */
    @Test
    void validatesPendingEditsBeforeClearingTheWorkSelection() {
        try (var tbl = new MemTable(); var tblOther = new MemTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var first = tbl.loadRow("Existing");
            var foreign = tblOther.loadRow();
            var deleted = tbl.loadRow("Deleted");
            tbl.deleteRow(deleted);
            var detached = tbl.newRow();
            tbl.setCurrentRow(first);
            for (var invalid : List.of(foreign, deleted, detached)) {
                tbl.setCurrentRow(invalid);
                assertNull(tbl.currentRow());
                tbl.setCurrentRow(first);
            }

            var events = new ArrayList<String>();
            var allowPost = new java.util.concurrent.atomic.AtomicBoolean();
            tbl.dataView().addPositionChangingListener(args -> {
                assertSame(first, args.previousRow());
                assertNull(args.row());
                events.add("PositionChanging");
                if (allowPost.get()) {
                    first.set(colName, "Posted");
                }
                return allowPost.get();
            });
            tbl.addCurrentRowChangedListener(args -> events.add("PositionChanged"));
            tbl.addTableListener(event -> {
                if (event.kind() == DataTableEvent.Kind.NewRowAdding) {
                    events.add("NewRowAdding");
                }
            });

            tbl.setCurrentRow(foreign);
            assertSame(first, tbl.currentRow());
            assertEquals(DataRowState.Detached, tbl.newRow().state());
            assertSame(first, tbl.currentRow());
            assertEquals(List.of("PositionChanging", "PositionChanging", "NewRowAdding"), events);

            events.clear();
            allowPost.set(true);
            assertEquals(DataRowState.Detached, tbl.newRow().state());
            assertNull(tbl.currentRow());
            assertEquals("Posted", first.get(colName));
            assertEquals(List.of("PositionChanging", "PositionChanged", "NewRowAdding"), events);
        }
    }

    //  ● Tree data loading
    /** Loads persisted rows separately from new rows and publishes only the final tree selection. */
    @Test
    void loadsNestedTreesWithoutInitializingOrSelectingEachRow() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable(); var tblLeaf = new MemTable()) {
            var colMaster = new DataColumn<>("Id", Long.class);
            var colDetail = new DataColumn<>("ParentId", Long.class);
            var colLeaf = new DataColumn<>("DetailId", Long.class);
            tblMaster.addColumn(colMaster);
            tblDetail.addColumn(colDetail);
            tblLeaf.addColumn(colLeaf);
            tblMaster.details().add(tblDetail, colMaster, colDetail);
            tblDetail.details().add(tblLeaf, colDetail, colLeaf);
            tblMaster.setDetailsActive(true);
            var events = new ArrayList<String>();
            tblMaster.addTableListener(event -> events.add(event.kind().name()));
            var initial = tblMaster.loadRow(1L);
            assertEquals(List.of("RowAdded"), events);
            tblMaster.deleteRow(initial);
            tblMaster.acceptChanges();
            events.clear();
            tblDetail.addTableListener(event -> events.add("detail " + event.kind().name()));
            tblLeaf.addTableListener(event -> events.add("leaf " + event.kind().name()));

            tblMaster.beginDataLoad();
            tblMaster.beginDataLoad();
            var active = tblMaster.loadRow(1L);
            tblMaster.loadRow(2L);
            var offBranch = tblDetail.addRow(2L);
            var detail = tblDetail.loadRow(1L);
            var leaf = tblLeaf.loadRow(1L);
            assertEquals(2L, offBranch.get(colDetail));
            assertNull(tblMaster.currentRow());
            assertTrue(tblLeaf.isLoadingData());
            assertThrows(IllegalStateException.class, tblDetail::endDataLoad);
            assertTrue(events.isEmpty());

            tblMaster.endDataLoad();
            assertTrue(tblLeaf.isLoadingData());
            assertTrue(events.isEmpty());
            tblMaster.endDataLoad();

            assertFalse(tblLeaf.isLoadingData());
            assertFalse(tblMaster.eventsDisabled());
            assertSame(active, tblMaster.currentRow());
            assertSame(detail, tblDetail.currentRow());
            assertSame(leaf, tblLeaf.currentRow());
            assertEquals(DataRowState.Unchanged, leaf.state());
            assertEquals(List.of("BatchModified", "detail BatchModified", "leaf BatchModified"), events);
            assertThrows(IllegalStateException.class, tblMaster::endDataLoad);
        }
    }

    /** Ends a detail's own load while keeping the ancestor's load and notifications suspended. */
    @Test
    void endsAnIndependentDetailLoadInsideTheMasterLoad() {
        try (var tblMaster = new MemTable("Orders"); var tblDetail = new MemTable("Lines")) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("OrderId", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblMaster.details().add(tblDetail, colId, colParent);
            var events = new ArrayList<DataTableEvent.Kind>();
            tblDetail.addTableListener(event -> events.add(event.kind()));

            tblMaster.beginDataLoad();
            var order = tblMaster.loadRow(10L);
            tblDetail.beginDataLoad();
            var first = tblDetail.loadRow(10L);
            tblDetail.endDataLoad();

            assertTrue(tblDetail.isLoadingData());
            assertTrue(tblDetail.eventsDisabled());
            assertNull(tblMaster.currentRow());
            assertNull(tblDetail.currentRow());
            assertTrue(events.isEmpty());
            assertThrows(IllegalStateException.class, tblDetail::endDataLoad);
            var second = tblDetail.loadRow(10L);

            tblMaster.endDataLoad();
            assertFalse(tblDetail.isLoadingData());
            assertFalse(tblDetail.eventsDisabled());
            assertSame(order, tblMaster.currentRow());
            assertSame(first, tblDetail.currentRow());
            assertEquals(List.of(first, second), tblDetail.dataView().rows());
            assertEquals(10L, first.get(colParent));
            assertEquals(10L, second.get(colParent));
            assertEquals(List.of(DataTableEvent.Kind.BatchModified), events);
        }
    }
    /** Preserves supplied keys and reconciles sorted and filtered branches after loading children first. */
    @Test
    void loadsDetailRowsBeforeTheirMastersWithFilterAndSort() {
        try (var tblOrders = new MemTable("Orders"); var tblLines = new MemTable("Lines");
             var tblLots = new MemTable("Lots")) {
            var colOrder = new DataColumn<>("Id", Long.class);
            var colLine = new DataColumn<>("Id", Long.class);
            var colOrderId = new DataColumn<>("OrderId", Long.class);
            var colLineId = new DataColumn<>("LineId", Long.class);
            tblOrders.addColumn(colOrder);
            tblLines.addColumn(colLine);
            tblLines.addColumn(colOrderId);
            tblLots.addColumn(colLineId);
            tblOrders.details().add(tblLines, colOrder, colOrderId);
            tblLines.details().add(tblLots, colLine, colLineId);
            tblOrders.setDetailsActive(true);
            tblOrders.dataView().sort((left, right) -> Long.compare(right.get(colOrder), left.get(colOrder)));
            tblLines.dataView().sort((left, right) -> Long.compare(right.get(colLine), left.get(colLine)));
            tblLines.setUserRowFilter("Id <> 23");

            tblOrders.beginDataLoad();
            var lot21 = tblLots.loadRow(21L);
            var lot22 = tblLots.loadRow(22L);
            var lot11 = tblLots.loadRow(11L);
            var line11 = tblLines.loadRow(11L, 1L);
            var line21 = tblLines.loadRow(21L, 2L);
            var line22 = tblLines.loadRow(22L, 2L);
            var filtered = tblLines.loadRow(23L, 2L);
            assertNull(tblOrders.currentRow());
            assertNull(tblLines.currentRow());
            var order1 = tblOrders.loadRow(1L);
            var order2 = tblOrders.loadRow(2L);
            tblOrders.endDataLoad();

            assertEquals(List.of(1L, 2L, 2L, 2L), tblLines.rows().stream().map(row -> row.get(colOrderId)).toList());
            assertEquals(List.of(21L, 22L, 11L), tblLots.rows().stream().map(row -> row.get(colLineId)).toList());
            assertTrue(tblLines.rows().contains(filtered));
            assertSame(order2, tblOrders.currentRow());
            assertEquals(List.of(line22, line21), tblLines.dataView().rows());
            assertSame(line22, tblLines.currentRow());
            assertEquals(List.of(lot22), tblLots.dataView().rows());
            assertSame(lot22, tblLots.currentRow());

            tblLines.setCurrentRow(line21);
            assertSame(lot21, tblLots.currentRow());
            tblOrders.setCurrentRow(order1);
            assertEquals(List.of(line11), tblLines.dataView().rows());
            assertSame(line11, tblLines.currentRow());
            assertSame(lot11, tblLots.currentRow());
        }
    }
    /** Allows temporary constraint violations until the outermost data load completes. */
    @Test
    void checksCorrectedDataOnlyAtTheOutermostLoadBoundary() {
        try (var tbl = new MemTable("Customers")) {
            var colId = new DataColumn<>("Id", Long.class);
            colId.setUnique(true);
            var colName = new DataColumn<>("Name", String.class, "Name", null, 4);
            tbl.addColumn(colId);
            tbl.addColumn(colName);
            tbl.loadRow(1L, "Dana");

            tbl.beginDataLoad();
            tbl.beginDataLoad();
            var incoming = tbl.addRow(1L, "Too long");
            assertThrows(ClassCastException.class, () -> tbl.loadRow("bad type", "Alex"));
            tbl.endDataLoad();
            assertTrue(tbl.isLoadingData());
            incoming.set(colId, 2L);
            incoming.set(colName, "Alex");
            tbl.endDataLoad();

            assertFalse(tbl.isLoadingData());
            assertEquals(2, tbl.rows().size());
            assertThrows(IllegalArgumentException.class, () -> incoming.set(colId, 1L));
            assertThrows(IllegalArgumentException.class, () -> incoming.set(colName, "Too long"));
        }
    }
    /** Releases load counters on failure while preserving independent notification suspension. */
    @Test
    void releasesTreeLoadAfterConstraintFailure() {
        try (var tblMaster = new MemTable("Customers"); var tblDetail = new MemTable("Contacts")) {
            var colId = new DataColumn<>("Id", Long.class);
            colId.setUnique(true);
            var colParent = new DataColumn<>("CustomerId", Long.class);
            var colName = new DataColumn<>("Name", String.class, "Name", null, 4);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblDetail.addColumn(colName);
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.loadRow(1L);
            var events = new ArrayList<String>();
            tblMaster.addTableListener(event -> events.add(event.kind().name()));

            tblMaster.setEventsDisabled(true);
            tblMaster.beginDataLoad();
            var duplicate = tblMaster.loadRow(1L);
            var detail = tblDetail.loadRow(1L, "Too long");
            var failure = assertThrows(IllegalArgumentException.class, tblMaster::endDataLoad);
            assertTrue(failure.getMessage().contains("Customers"));
            assertEquals(1, failure.getSuppressed().length);
            assertTrue(failure.getSuppressed()[0].getMessage().contains("Name"));
            assertFalse(tblMaster.isLoadingData());
            assertFalse(tblDetail.isLoadingData());
            assertTrue(tblMaster.eventsDisabled());
            assertTrue(tblDetail.eventsDisabled());
            assertTrue(events.isEmpty());

            tblMaster.beginDataLoad();
            tblMaster.deleteRow(duplicate);
            tblMaster.acceptChangesAll();
            detail.set(colName, "Dana");
            tblDetail.acceptChanges();
            tblMaster.endDataLoad();
            assertTrue(tblMaster.eventsDisabled());
            tblMaster.setEventsDisabled(false);
            assertFalse(tblMaster.eventsDisabled());
            assertFalse(tblDetail.eventsDisabled());
            assertEquals(List.of("BatchModified"), events);
        }
    }

    //  ● Batched row selection
    /** Prefers the last visible addition when a later row is hidden by the filter. */
    @Test
    void selectsLastVisibleAdditionWhenBatchEnds() {
        try (var tbl = new MemTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var first = tbl.loadRow("Existing");
            var view = tbl.dataView();
            tbl.setUserRowFilter("Name IS NULL OR Name <> 'Hidden'");
            var events = new ArrayList<String>();
            view.addPositionListener(event -> events.add("PositionChanged"));
            tbl.addTableListener(event -> events.add(event.kind().name()));

            tbl.beginBatch();
            var visible = tbl.addRow("Visible");
            var hidden = view.addRow(Map.of("Name", "Hidden"));
            assertNull(tbl.currentRow());
            assertTrue(events.isEmpty());
            tbl.endBatch();

            assertEquals(List.of(first, visible, hidden), tbl.rows());
            assertEquals(List.of(first, visible), view.rows());
            assertSame(visible, tbl.currentRow());
            assertEquals(List.of("PositionChanged", "BatchModified"), events);

            tbl.loadRow("Loaded");
            assertSame(visible, tbl.currentRow());
        }
    }

    //  ● Explicit current-row updates
    /** Selects the first visible sorted row and republishes an unchanged selection. */
    @Test
    void updatesCurrentRowFromTheWorkView() {
        try (var tbl = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            tbl.addColumn(colId);
            var hidden = tbl.loadRow(1L);
            var second = tbl.loadRow(2L);
            var first = tbl.loadRow(3L);
            var view = tbl.dataView();
            tbl.setUserRowFilter("Id <> 1");
            view.sort(java.util.Comparator.comparing((tripous.data.DataRow row) -> row.get(colId)).reversed());
            tbl.setCurrentRow(second);
            var positions = new ArrayList<Integer>();
            view.addPositionListener(change -> positions.add(change.position()));

            tbl.updateCurrentRow();
            tbl.updateCurrentRow();

            assertSame(first, tbl.currentRow());
            assertSame(hidden, tbl.defaultView().current());
            assertEquals(List.of(0, 0), positions);

            tbl.setUserRowFilter("FALSE");
            positions.clear();
            tbl.updateCurrentRow();
            assertNull(tbl.currentRow());
            assertEquals(List.of(-1), positions);
        }
    }
    /** Republishes an empty selection and clears detail views without deleting data. */
    @Test
    void clearsCurrentRowWithoutRemovingData() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("ParentId", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            var masterRow = tblMaster.loadRow(1L);
            var detailRow = tblDetail.loadRow(1L);
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setDetailsActive(true);
            var positions = new ArrayList<Integer>();
            tblMaster.dataView().addPositionListener(change -> positions.add(change.position()));

            tblMaster.setCurrentRowToNull();
            tblMaster.setCurrentRowToNull();

            assertNull(tblMaster.currentRow());
            assertEquals(List.of(-1, -1), positions);
            assertEquals(List.of(masterRow), tblMaster.dataView().rows());
            assertEquals(List.of(detailRow), tblDetail.rows());
            assertTrue(tblDetail.dataView().rows().isEmpty());
            assertSame(masterRow, tblMaster.defaultView().current());
        }
    }

    //  ● Key generation
    /** Produces the same uppercase UUID formats as the C# GenId overloads. */
    @Test
    void generatesIdsWithOptionalBraces() {
        String pattern = "[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12}";
        assertTrue(MemTable.genId().matches(pattern));
        assertTrue(MemTable.genId(false).matches(pattern));
        assertTrue(MemTable.genId(true).matches("[{]" + pattern + "[}]"));
    }
    /** Generates GUIDs for blank eligible keys and preserves caller-supplied values. */
    @Test
    void generatesUppercaseGuidsOnlyForEligibleStringKeys() {
        try (var tbl = new MemTable(); var tblShort = new MemTable()) {
            var colId = new DataColumn<>("Id", String.class);
            colId.setMaxLength(40);
            tbl.addColumn(colId);
            assertTrue(tbl.autoGenerateGuidKeys());
            var first = tbl.addNewRow().get(colId);
            var second = tbl.addRow("  ").get(colId);
            assertTrue(first.matches("[0-9A-F]{8}(-[0-9A-F]{4}){3}-[0-9A-F]{12}"));
            assertFalse(first.equals(second));
            assertEquals("manual", tbl.addRow("manual").get(colId));
            tbl.setAutoGenerateGuidKeys(false);
            assertNull(tbl.newRow().get(colId));
            tbl.setAutoGenerateGuidKeys(true);

            var colShortId = new DataColumn<>("Id", String.class);
            colShortId.setMaxLength(39);
            tblShort.addColumn(colShortId);
            tblShort.setAutoGenerateGuidKeys(true);
            assertNull(tblShort.newRow().get(colShortId));
            tbl.addColumn(new DataColumn<>("TenantId", Long.class));
            tbl.setKeyFields(List.of("Id", "TenantId"));
            assertNull(tbl.newRow().get(colId));
        }
    }
    /** Generates typed descending keys and copies a temporary master key to its new detail. */
    @Test
    void generatesTemporaryIntegerAndLongKeys() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable(); var tblLong = new MemTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colParent = new DataColumn<>("ParentId", Integer.class);
            var colLong = new DataColumn<>("Id", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblLong.addColumn(colLong);
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.initializeAutoInc();
            tblLong.initializeAutoInc();

            assertEquals(-1, tblMaster.addNewRow().get(colId));
            assertEquals(-1, tblDetail.addNewRow().get(colParent));
            assertEquals(-2, tblMaster.addNewRow().get(colId));
            assertEquals(42, tblMaster.addRow(42).get(colId));
            assertEquals(-3, tblMaster.addNewRow().get(colId));

            assertEquals(-1L, tblLong.addNewRow().get(colLong));
            assertEquals(-2L, tblLong.addNewRow().get(colLong));
        }
    }
    /** Skips occupied keys and rejects a missing configured key column. */
    @Test
    void skipsOriginalAndDeletedTemporaryKeys() {
        try (var tbl = new MemTable()) {
            assertThrows(IllegalStateException.class, tbl::initializeAutoInc);
            var colId = new DataColumn<>("Id", Long.class);
            colId.setUnique(true);
            tbl.addColumn(colId);
            var first = tbl.loadRow(-1L);
            var second = tbl.loadRow(-2L);
            first.set(colId, 10L);
            tbl.deleteRow(second);
            tbl.initializeAutoInc();

            assertEquals(-3L, tbl.addNewRow().get(colId));
            tbl.initializeAutoInc();
            assertEquals(-4L, tbl.addNewRow().get(colId));
        }
    }

    //  ● Relation activation
    /** Preserves user criteria through nested activation changes and refreshes from the first master. */
    @Test
    void togglesMasterRestrictionWithoutClearingUserCriteria() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("ParentId", Long.class);
            var colName = new DataColumn<>("Name", String.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblDetail.addColumn(colName);
            var first = tblMaster.loadRow(1L);
            var second = tblMaster.loadRow(2L);
            var firstDetail = tblDetail.loadRow(1L, "Zebra");
            var secondDetail = tblDetail.loadRow(2L, "Ant");
            tblDetail.loadRow(2L, "#Hidden");
            var view = tblDetail.dataView();
            tblDetail.setUserRowFilter("Name NOT LIKE '#%'");
            view.sort(java.util.Comparator.comparing(row -> row.get(colName)));
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setDetailsActive(true);
            assertTrue(tblMaster.detailsActive());
            assertEquals(List.of(firstDetail), view.rows());

            tblMaster.setDetailsActive(true);
            tblMaster.setDetailsActive(false);
            assertTrue(tblMaster.detailsActive());
            assertEquals(List.of(firstDetail), view.rows());
            tblMaster.setDetailsActive(false);
            assertFalse(tblMaster.detailsActive());
            assertSame(tblMaster, tblDetail.master());
            assertEquals(List.of(secondDetail, firstDetail), view.rows());
            tblMaster.setCurrentRow(second);
            assertEquals(List.of(secondDetail, firstDetail), view.rows());

            tblMaster.setDetailsActive(true);
            assertTrue(tblMaster.detailsActive());
            assertSame(second, tblMaster.currentRow());
            assertEquals(List.of(secondDetail), view.rows());
            tblMaster.refreshDetails();
            assertSame(first, tblMaster.currentRow());
            assertEquals(List.of(firstDetail), view.rows());
        }
    }

    //  ● Relation field types
    /** Accepts the Java string and signed integer types supported for relations. */
    @Test
    void acceptsSupportedRelationFieldTypes() {
        for (Class<?> type : List.of(String.class, Byte.class, Short.class, Integer.class, Long.class)) {
            try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
                var colMaster = new DataColumn<>("Id", type);
                var colDetail = new DataColumn<>("Id", type);
                tblMaster.addColumn(colMaster);
                tblDetail.addColumn(colDetail);
                tblMaster.details().add(tblDetail, colMaster, colDetail);
                tblMaster.checkTopTableErrors();
                assertSame(tblMaster, tblDetail.master());
            }
        }
    }
    /** Requires every compound component to use a supported type even when both sides agree. */
    @Test
    void checksEveryTypeInACompoundRelation() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            tblMaster.addColumn(new DataColumn<>("Id", Long.class));
            tblMaster.addColumn(new DataColumn<>("Region", String.class));
            tblMaster.addColumn(new DataColumn<>("Enabled", Boolean.class));
            tblDetail.addColumn(new DataColumn<>("Id", Long.class));
            tblDetail.addColumn(new DataColumn<>("Region", String.class));
            tblDetail.addColumn(new DataColumn<>("Enabled", Boolean.class));
            tblDetail.setMasterFields(List.of("Id", "Enabled"));
            tblDetail.setDetailFields(List.of("Id", "Enabled"));
            tblMaster.setDetailsActive(true);
            var failure = assertThrows(IllegalArgumentException.class, () -> tblMaster.details().add(tblDetail));
            assertTrue(failure.getMessage().contains("Enabled"));
            assertNull(tblDetail.master());
            assertTrue(tblMaster.details().tables().isEmpty());

            tblDetail.setMasterFields(List.of("Id", "Region"));
            tblDetail.setDetailFields(List.of("Id", "Region"));
            tblMaster.details().add(tblDetail);
            tblMaster.checkTopTableErrors();
            assertSame(tblMaster, tblDetail.master());
        }
    }

    //  ● Tree event suspension
    /** Edits, navigation and removals update the active branch without publishing intermediate changes. */
    @Test
    void keepsWorkViewsCurrentDuringSuspendedEdits() {
        try (var tblMaster = new MemTable("Orders"); var tblDetail = new MemTable("Lines")) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("OrderId", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setDetailsActive(true);
            var first = tblMaster.loadRow(1L);
            var second = tblMaster.loadRow(2L);
            var firstLine = tblDetail.loadRow(1L);
            var secondLine = tblDetail.loadRow(2L);
            var independent = tblMaster.defaultView();
            var events = new ArrayList<String>();
            tblMaster.dataView().addChangeListener(() -> events.add("master"));
            tblDetail.dataView().addChangeListener(() -> events.add("detail"));
            tblMaster.setEventsDisabled(true);
            try {
                first.set(colId, 3L);
                assertNull(tblDetail.currentRow());
                firstLine.set(colParent, 3L);
                assertSame(firstLine, tblDetail.currentRow());
                tblMaster.setCurrentRow(second);
                assertSame(secondLine, tblDetail.currentRow());
                assertSame(first, independent.current());
                second.remove();
                assertSame(first, tblMaster.currentRow());
                assertSame(firstLine, tblDetail.currentRow());
                assertEquals(List.of(first), tblMaster.dataView().rows());
                assertTrue(events.isEmpty());
            } finally {
                tblMaster.setEventsDisabled(false);
            }
            assertEquals(List.of("master", "detail"), events);
        }
    }
    /** A separately linked view receives only the final master selection. */
    @Test
    void defersIndependentDetailViewNotifications() {
        try (var tblMaster = new MemTable("Orders"); var tblDetail = new MemTable("Lines");
             var view = tblDetail.createDataView()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colParent = new DataColumn<>("OrderId", Long.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblMaster.loadRow(1L);
            var second = tblMaster.loadRow(2L);
            var firstLine = tblDetail.loadRow(1L);
            var secondLine = tblDetail.loadRow(2L);
            view.setMasterSource(tblMaster.dataView(), colId, colParent);
            var changes = new ArrayList<DataRow>();
            view.addChangeListener(() -> changes.add(view.current()));
            tblMaster.setEventsDisabled(true);
            try {
                tblMaster.setCurrentRow(second);
                assertSame(second, tblMaster.currentRow());
                assertSame(firstLine, view.current());
                assertTrue(changes.isEmpty());
            } finally {
                tblMaster.setEventsDisabled(false);
            }
            assertEquals(List.of(secondLine), changes);
        }
    }
    /** A filtered-out addition must not select an unrelated row when notifications resume. */
    @Test
    void preservesEmptyWorkSelectionAfterSuspendedHiddenAddition() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Name", String.class));
            var first = tbl.loadRow("Visible");
            tbl.setUserRowFilter("Name = 'Visible'");
            var changes = new ArrayList<DataRow>();
            tbl.addCurrentRowChangedListener(event -> changes.add(event.row()));
            tbl.setEventsDisabled(true);
            try {
                tbl.addNewRow();
                assertNull(tbl.currentRow());
                assertTrue(changes.isEmpty());
            } finally {
                tbl.setEventsDisabled(false);
            }
            assertNull(tbl.currentRow());
            assertEquals(1, changes.size());
            assertNull(changes.getFirst());
        }
    }
    /** Releases nested suspensions from the master without closing the child's own batch. */
    @Test
    void suspendsTheWholeTreeAcrossNestedLevels() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable(); var tblLeaf = new MemTable()) {
            var colMaster = new DataColumn<>("Id", Long.class);
            var colDetail = new DataColumn<>("ParentId", Long.class);
            var colLeaf = new DataColumn<>("DetailId", Long.class);
            tblMaster.addColumn(colMaster);
            tblDetail.addColumn(colDetail);
            tblLeaf.addColumn(colLeaf);
            tblMaster.loadRow(1L);
            var second = tblMaster.loadRow(2L);
            var firstDetail = tblDetail.loadRow(1L);
            tblDetail.loadRow(2L);
            tblLeaf.loadRow(1L);
            var secondLeaf = tblLeaf.loadRow(2L);
            tblMaster.details().add(tblDetail, colMaster, colDetail);
            tblDetail.details().add(tblLeaf, colDetail, colLeaf);
            tblMaster.setDetailsActive(true);
            var events = new ArrayList<String>();
            tblMaster.addTableListener(event -> {
                events.add("master:" + event.kind());
                assertEquals(List.of(secondLeaf), tblLeaf.dataView().rows());
            });
            tblDetail.addTableListener(event -> events.add("detail:" + event.kind()));
            tblLeaf.addTableListener(event -> events.add("leaf:" + event.kind()));
            var positions = new ArrayList<Integer>();
            tblDetail.dataView().addPositionListener(event -> positions.add(event.position()));
            tblDetail.beginBatch();
            tblMaster.setEventsDisabled(true);
            tblMaster.setEventsDisabled(true);
            tblMaster.setCurrentRow(second);
            assertFalse(tblDetail.trySetCurrentRow(firstDetail));
            assertSame(secondLeaf, tblLeaf.currentRow());
            tblMaster.loadRow(3L);
            tblDetail.loadRow(3L);
            tblLeaf.loadRow(3L);
            assertTrue(events.isEmpty());
            assertTrue(positions.isEmpty());

            tblMaster.setEventsDisabled(false);
            assertTrue(tblMaster.eventsDisabled());
            assertTrue(tblLeaf.eventsDisabled());
            assertTrue(events.isEmpty());
            tblMaster.setEventsDisabled(false);
            assertFalse(tblMaster.eventsDisabled());
            assertFalse(tblDetail.eventsDisabled());
            assertFalse(tblLeaf.eventsDisabled());
            assertTrue(tblDetail.isBatch());
            assertEquals(List.of("master:BatchModified", "leaf:BatchModified"), events);
            assertTrue(positions.isEmpty());

            tblDetail.endBatch();
            assertEquals(List.of("master:BatchModified", "leaf:BatchModified", "detail:BatchModified"), events);
            assertEquals(List.of(0), positions);
            assertEquals(List.of(secondLeaf), tblLeaf.dataView().rows());
        }
    }
    /** Transfers inherited levels on attach and detach while preserving the detail's own level. */
    @Test
    void transfersSuspensionWhenAttachingAndDetaching() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colMaster = new DataColumn<>("Id", Long.class);
            var colDetail = new DataColumn<>("ParentId", Long.class);
            tblMaster.addColumn(colMaster);
            tblDetail.addColumn(colDetail);
            tblMaster.loadRow(1L);
            tblDetail.loadRow(1L);
            var changes = new ArrayList<MemTable.MasterChangedArgs>();
            var events = new ArrayList<String>();
            tblDetail.addMasterChangedListener(changes::add);
            tblDetail.addTableListener(event -> events.add(event.kind().name()));

            tblMaster.setEventsDisabled(true);
            tblMaster.setEventsDisabled(true);
            tblMaster.details().add(tblDetail, colMaster, colDetail);
            tblDetail.loadRow(1L);
            assertTrue(tblDetail.eventsDisabled());
            assertTrue(changes.isEmpty());
            assertTrue(events.isEmpty());
            tblMaster.setEventsDisabled(false);
            assertTrue(tblDetail.eventsDisabled());
            tblMaster.setEventsDisabled(false);
            assertEquals(List.of(new MemTable.MasterChangedArgs(tblDetail, null, tblMaster)), changes);
            assertEquals(List.of("BatchModified"), events);

            changes.clear();
            events.clear();
            tblDetail.setEventsDisabled(true);
            tblMaster.setEventsDisabled(true);
            tblMaster.setEventsDisabled(true);
            assertTrue(tblMaster.details().remove(tblDetail));
            assertTrue(tblDetail.eventsDisabled());
            tblDetail.loadRow(2L);
            assertTrue(changes.isEmpty());
            tblDetail.setEventsDisabled(false);
            assertFalse(tblDetail.eventsDisabled());
            assertEquals(List.of(new MemTable.MasterChangedArgs(tblDetail, tblMaster, null)), changes);
            assertEquals(List.of("BatchModified"), events);
            tblMaster.setEventsDisabled(false);
            tblMaster.setEventsDisabled(false);
            assertFalse(tblDetail.isBatch());
        }
    }

    //  ● Current-row provider notifications
    /** Reports changes of row and explicit updates through the provider interface. */
    @Test
    void reportsCurrentRowThroughTheProvider() {
        try (var tbl = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            tbl.addColumn(colId);
            var first = tbl.loadRow(1L);
            var second = tbl.loadRow(2L);
            tripous.data.IRowProvider provider = tbl;
            var rows = new ArrayList<DataRow>();
            java.util.function.Consumer<tripous.data.DataView.PositionChangedArgs> listener =
                    change -> rows.add(change.row());
            provider.addCurrentRowChangedListener(listener);

            tbl.dataView().sort(java.util.Comparator.comparing((DataRow row) -> row.get(colId)).reversed());
            assertSame(first, provider.currentRow());
            assertTrue(rows.isEmpty());
            provider.updateCurrentRow();
            provider.updateCurrentRow();
            assertEquals(List.of(second, second), rows);

            provider.removeCurrentRowChangedListener(listener);
            tbl.setCurrentRow(first);
            assertEquals(List.of(second, second), rows);
        }
    }

    //  ● Column and relation helpers
    /** Returns columns in requested order and throws for an unknown name. */
    @Test
    void getsNamedColumnsInRequestedOrderIgnoringCase() {
        try (var tbl = new MemTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colId);
            tbl.addColumn(colName);

            assertEquals(List.of(colName, colId, colName), tbl.getColumns("NAME", "id", "nAmE"));
            assertThrows(NoSuchElementException.class, () -> tbl.getColumns("Name", "Missing"));
            assertThrows(IllegalArgumentException.class, tbl::getColumns);
        }
    }
    /** Rejects a missing master or an invalid column in an attached relation. */
    @Test
    void checksTheRegisteredRelationSchema() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colMaster = new DataColumn<>("Id", Long.class);
            var colDetail = new DataColumn<>("ParentId", Long.class);
            tblMaster.addColumn(colMaster);
            tblDetail.addColumn(colDetail);
            assertThrows(IllegalStateException.class, tblDetail::validateRelationSchema);

            tblMaster.details().add(tblDetail, colMaster, colDetail);
            tblDetail.validateRelationSchema();
            tblDetail.removeColumn(colDetail);
            tblDetail.addColumn(new DataColumn<>("ParentId", String.class));

            assertThrows(IllegalStateException.class, tblDetail::validateRelationSchema);
        }
    }

    //  ● Table names and contents
    /** Uses explicit names and allocates distinct names from a shared automatic sequence. */
    @Test
    void namesTablesExplicitlyOrAutomatically() {
        try (var named = new MemTable("Orders"); var first = new MemTable(); var second = new MemTable()) {
            assertEquals("Orders", named.name());
            assertTrue(first.name().matches("Table_[0-9]+"));
            assertTrue(second.name().matches("Table_[0-9]+"));
            assertFalse(first.name().equals(second.name()));
            String next = MemTable.nextTableName();
            assertTrue(next.matches("Table_[0-9]+"));
            assertFalse(next.equals(second.name()));
        }
    }
    /** Includes pending deletions in the table's emptiness check regardless of the work filter. */
    @Test
    void countsPendingDeletionsWhenCheckingWhetherTheTableIsEmpty() {
        try (var tbl = new MemTable("Orders")) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            assertTrue(tbl.isEmpty());
            var row = tbl.loadRow(1L);
            tbl.setUserRowFilter("FALSE");
            assertFalse(tbl.isEmpty());

            tbl.deleteRow(row);
            assertEquals(0, tbl.rowCount());
            assertFalse(tbl.isEmpty());
            tbl.rejectChanges();
            assertFalse(tbl.isEmpty());
            tbl.deleteRow(row);
            tbl.acceptChanges();
            assertTrue(tbl.isEmpty());
        }
    }
}
