/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.MemTable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Tests master-detail selection through the dedicated work views. */
class MemTableTest {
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

            tblOrders.setCurrentRow(firstOrder);
            tblLines.setCurrentRow(firstLine);
            assertEquals(List.of(firstLot), tblLots.dataView().rows());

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
            view.filter(row -> row.get(colVisible));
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

            tblOldMaster.details().add(tblDetails, colOldId, colParentId);
            assertEquals(List.of(first), view.rows());
            assertTrue(tblOldMaster.details().remove(tblDetails));
            assertFalse(tblOldMaster.details().remove(tblDetails));
            assertNull(tblDetails.master());
            assertEquals(List.of(first, second, third), view.rows());
            tblOldMaster.setCurrentRow(oldSecond);
            assertEquals(List.of(first, second, third), view.rows());

            tblNewMaster.setCurrentRow(newFirst);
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
            tblOrders.setCurrentRow(visibleOrder);
            tblLines.dataView().filter(row -> row == visibleLine);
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
            tblChild.dataView().filter(row -> false);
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
}
