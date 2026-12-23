/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the separation between tree registration and view activation. */
class DetailListTest {
    //  ● Test data
    /** Builds a table with a single integer key. */
    private static MemTable table(String name) {
        var tbl = new MemTable(name);
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.setDetailField("Id");
        return tbl;
    }

    //  ● Deferred validation
    /** Topology is available before columns exist, including when a branch is removed. */
    @Test
    void attachesAndDetachesWithoutColumns() {
        try (var tblRoot = new MemTable("Orders"); var tblLines = new MemTable("Lines");
                var tblLots = new MemTable("Lots"); var tblDuplicate = new MemTable("LOTS")) {
            tblRoot.details().add(tblLines);
            tblLines.details().add(tblLots);
            assertFalse(tblRoot.detailsActive());
            assertFalse(tblLines.detailsActive());
            assertFalse(tblLots.detailsActive());
            assertThrows(IllegalArgumentException.class, () -> tblLots.details().add(tblRoot));
            assertThrows(IllegalArgumentException.class, () -> tblRoot.details().add(tblDuplicate));
            assertThrows(IllegalArgumentException.class, () -> tblRoot.details().add(tblLots));
            assertTrue(tblRoot.details().remove(tblLines));
            assertNull(tblLines.master());
            assertSame(tblLines, tblLots.master());
            assertSame(tblLots, tblLines.details().get("lots"));
        }
    }
    /** A bad leaf prevents the entire activation and can be fixed without detaching it. */
    @Test
    void validatesSubtreeBeforeChangingFilters() {
        try (var tblRoot = table("Orders"); var tblLines = table("Lines"); var tblLots = new MemTable("Lots")) {
            tblRoot.details().add(tblLines);
            tblLines.details().add(tblLots);
            tblLines.setDetailField("OrderId");
            tblLots.setDetailField("LineId");
            tblLines.addColumn(new DataColumn<>("OrderId", Integer.class));
            tblRoot.loadRow(1);
            tblLines.loadRow(11, 1);
            tblLines.loadRow(12, 2);
            assertThrows(IllegalStateException.class, () -> tblRoot.setDetailsActive(true));
            tblLots.addColumn(new DataColumn<>("LineId", String.class));
            assertThrows(IllegalStateException.class, () -> tblRoot.setDetailsActive(true));
            assertFalse(tblRoot.detailsActive());
            assertFalse(tblLines.detailsActive());
            assertFalse(tblLots.detailsActive());
            assertEquals(2, tblLines.dataView().rows().size());
            tblLots.removeColumn("LineId");
            tblLots.addColumn(new DataColumn<>("LineId", Integer.class));
            var lot = tblLots.loadRow(11);
            tblLots.loadRow(12);
            tblRoot.setDetailsActive(true);
            assertEquals(1, tblLines.dataView().rows().size());
            assertEquals(List.of(lot), tblLots.dataView().rows());
            tblRoot.setDetailsActive(false);
            assertEquals(2, tblLots.dataView().rows().size());
        }
    }
    /** Invalid descendants of a new branch cannot change the active tree. */
    @Test
    void checksBranchBeforeActiveAttach() {
        try (var tblRoot = table("Orders"); var tblLines = table("Lines"); var tblLots = new MemTable("Lots")) {
            tblRoot.setDetailsActive(true);
            tblLines.details().add(tblLots);
            assertThrows(IllegalArgumentException.class, () -> tblRoot.details().add(tblLines));
            assertNull(tblLines.master());
            assertTrue(tblRoot.details().tables().isEmpty());
            assertFalse(tblLines.detailsActive());
            tblLots.addColumn(new DataColumn<>("Id", Integer.class));
            tblLots.setDetailField("Id");
            tblRoot.details().add(tblLines);
            assertTrue(tblLots.detailsActive());
            tblRoot.details().remove(tblLines);
            assertFalse(tblLines.detailsActive());
            assertFalse(tblLots.detailsActive());
            assertSame(tblLines, tblLots.master());
        }
    }

    //  ● Activation levels
    /** Only the first acquisition and last release propagate through the tree. */
    @Test
    void detailsActivePropagatesAndBalancesNestedActivation() {
        try (var tblRoot = table("Orders"); var tblLines = table("Lines"); var tblLots = table("Lots")) {
            tblRoot.details().add(tblLines);
            tblLines.details().add(tblLots);
            tblRoot.setDetailsActive(true);
            tblRoot.setDetailsActive(true);
            tblRoot.setDetailsActive(false);
            assertTrue(tblRoot.detailsActive());
            assertTrue(tblLines.detailsActive());
            assertTrue(tblLots.detailsActive());
            tblRoot.setDetailsActive(false);
            tblRoot.setDetailsActive(false);
            assertFalse(tblRoot.detailsActive());
            assertFalse(tblLines.detailsActive());
            assertFalse(tblLots.detailsActive());
        }
    }
    /** Independent activation survives attachment, parent deactivation and removal. */
    @Test
    void retainsIndependentBranchActivation() {
        try (var tblRoot = table("Orders"); var tblLines = table("Lines"); var tblLots = table("Lots")) {
            tblRoot.loadRow(1);
            var first = tblLines.loadRow(1);
            var second = tblLines.loadRow(2);
            var firstLot = tblLots.loadRow(1);
            var secondLot = tblLots.loadRow(2);
            tblLines.details().add(tblLots);
            tblLines.setDetailsActive(true);
            tblLines.setCurrentRow(second);
            tblRoot.setDetailsActive(true);
            tblRoot.details().add(tblLines);
            assertSame(first, tblLines.currentRow());
            assertEquals(List.of(firstLot), tblLots.dataView().rows());
            tblRoot.setDetailsActive(false);
            tblLines.setCurrentRow(second);
            assertEquals(List.of(secondLot), tblLots.dataView().rows());
            tblRoot.setDetailsActive(true);
            tblRoot.details().remove(tblLines);
            assertTrue(tblLines.detailsActive());
            tblLines.setDetailsActive(false);
            assertEquals(2, tblLots.dataView().rows().size());
        }
    }
    /** Copying an active tree must not count inherited levels twice. */
    @Test
    void balancesCopiedLevels() {
        try (var tblRoot = table("Orders"); var tblLines = table("Lines"); var tblLots = table("Lots");
                var tblCopy = new MemTable()) {
            tblRoot.details().add(tblLines);
            tblLines.details().add(tblLots);
            tblRoot.setDetailsActive(true);
            tblCopy.copyFrom(tblRoot);
            try (var tblCopyLines = tblCopy.details().get("Lines");
                    var tblCopyLots = tblCopyLines.details().get("Lots")) {
                assertTrue(tblCopyLots.detailsActive());
                tblCopy.setDetailsActive(false);
                assertFalse(tblCopyLines.detailsActive());
                assertFalse(tblCopyLots.detailsActive());
                assertTrue(tblLots.detailsActive());
            }
        }
    }
    /** A named mapping can be copied while its fields are still undeclared. */
    @Test
    void copiesIncompleteInactiveTree() {
        try (var tblRoot = new MemTable("Orders"); var tblDetail = new MemTable("Lines");
                var tblCopy = new MemTable()) {
            tblRoot.details().add(tblDetail);
            tblCopy.copyFrom(tblRoot);
            try (var tblChild = tblCopy.details().get("Lines")) {
                assertFalse(tblCopy.detailsActive());
                assertThrows(IllegalStateException.class, () -> tblCopy.setDetailsActive(true));
                tblCopy.addColumn(new DataColumn<>("Id", Integer.class));
                tblChild.addColumn(new DataColumn<>("Id", Integer.class));
                assertThrows(IllegalStateException.class, () -> tblCopy.setDetailsActive(true));
                tblChild.setDetailField("Id");
                tblCopy.setDetailsActive(true);
                assertTrue(tblChild.detailsActive());
            }
        }
    }
    /** Inactive filtering still allows key propagation and explicit child lookup. */
    @Test
    void usesKeysWithoutFiltering() {
        try (var tblRoot = table("Orders"); var tblDetail = table("Lines")) {
            tblRoot.details().add(tblDetail);
            var parent = tblRoot.loadRow(1);
            tblDetail.loadRow(2);
            var child = tblDetail.addNewRow();
            assertEquals(1, child.get("Id"));
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            assertEquals(2, tblDetail.dataView().rows().size());
        }
    }
}
