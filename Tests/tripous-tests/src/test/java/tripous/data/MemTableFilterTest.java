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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises work-view expressions and relation lookup independently of the visible branch. */
class MemTableFilterTest {
    //  ● Private methods
    /** Checks visibility and three-level deletion against adjacent keys and an optional second zone. */
    private static void checkBranch(Locale locale, boolean composite, long key, long neighbor) {
        try (var tblMaster = new MemTable("Master"); var tblDetail = new MemTable("Detail");
             var tblNotes = new MemTable("Notes")) {
            tblMaster.setLocale(locale);
            tblMaster.addColumn(new DataColumn<>("Id", Long.class));
            tblMaster.addColumn(new DataColumn<>("Zone", Integer.class));
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("MasterId", Long.class));
            tblDetail.addColumn(new DataColumn<>("Zone", Integer.class));
            tblNotes.addColumn(new DataColumn<>("DetailId", Integer.class));
            if (composite) {
                tblDetail.setMasterFields(List.of("Id", "Zone"));
                tblDetail.setDetailFields(List.of("MasterId", "Zone"));
            } else {
                tblDetail.setDetailField("MasterId");
            }
            tblNotes.setDetailField("DetailId");
            tblMaster.details().add(tblDetail);
            tblDetail.details().add(tblNotes);
            var parent = tblMaster.loadRow(key, 1);
            var other = tblMaster.loadRow(neighbor, 1);
            var child = tblDetail.loadRow(11, key, 1);
            var sibling = tblDetail.loadRow(22, neighbor, 1);
            var note = tblNotes.loadRow(11);
            var siblingNote = tblNotes.loadRow(22);
            if (composite) {
                tblMaster.loadRow(key, 2);
                tblDetail.loadRow(33, key, 2);
                tblNotes.loadRow(33);
            }
            tblMaster.setDetailsActive(true);
            tblMaster.setCurrentRow(other);
            assertEquals(List.of(sibling), tblDetail.dataView().rows());
            assertEquals(List.of(siblingNote), tblNotes.dataView().rows());
            tblMaster.setCurrentRow(parent);
            assertEquals("[MasterId] = " + key + (composite ? " AND [Zone] = 1" : ""), tblDetail.detailRowFilter());
            assertEquals(List.of(child), tblDetail.dataView().rows());
            assertEquals(List.of(note), tblNotes.dataView().rows());
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            assertEquals(List.of(sibling), tblDetail.getChildRows(other));
            tblMaster.setCurrentRow(other);
            tblDetail.setUserRowFilter("Id <> 11");
            tblNotes.setUserRowFilter("DetailId <> 11");
            tblMaster.deleteDetailRows(parent);
            assertEquals(List.of(child), tblDetail.deletedRows());
            assertEquals(List.of(note), tblNotes.deletedRows());
            assertEquals(DataRowState.Deleted, child.state());
            assertEquals(DataRowState.Deleted, note.state());
            assertSame(sibling, tblDetail.currentRow());
            assertSame(siblingNote, tblNotes.currentRow());
            for (var tbl : List.of(tblMaster, tblDetail, tblNotes)) {
                assertEquals(composite ? 3 : 2, tbl.rowCount() + tbl.deletedRows().size());
                tbl.rows().forEach(row -> assertEquals(DataRowState.Unchanged, row.state()));
            }
            tblMaster.rejectChangesAll();
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            assertEquals(List.of(note), tblNotes.getChildRows(child));
            tblDetail.setUserRowFilter("");
            tblNotes.setUserRowFilter("");
            tblMaster.setCurrentRow(parent);
            assertSame(child, tblDetail.currentRow());
            assertSame(note, tblNotes.currentRow());
            tblMaster.deleteDetailRows(parent);
            assertSame(parent, tblMaster.currentRow());
            assertNull(tblDetail.currentRow());
            assertNull(tblNotes.currentRow());
            assertEquals(List.of(child), tblDetail.deletedRows());
            assertEquals(List.of(note), tblNotes.deletedRows());
            tblMaster.setCurrentRow(other);
            assertSame(sibling, tblDetail.currentRow());
            assertSame(siblingNote, tblNotes.currentRow());
        }
    }

    //  ● Work-view criteria
    /** Trim only the combined expression, keeping the original values and grouping each OR. */
    @Test
    void combinesIndependentFilters() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.addColumn(new DataColumn<>("ParentId", Integer.class));
            var first = tbl.loadRow(1, 10);
            var second = tbl.loadRow(2, 10);
            var third = tbl.loadRow(3, 20);
            var ds = tbl.dataView();
            tbl.setCurrentRow(second);
            var changes = new ArrayList<DataRow>();
            tbl.addCurrentRowChangedListener(args -> changes.add(args.row()));
            tbl.setDetailRowFilter(" ParentId = 10 ");
            assertSame(second, tbl.currentRow());
            assertTrue(changes.isEmpty());
            tbl.setUserRowFilter(" Id = 1 OR Id = 3  ");
            assertEquals("(ParentId = 10) AND (Id = 1 OR Id = 3)", ds.rowFilter());
            assertEquals(" ParentId = 10 ", tbl.detailRowFilter());
            assertEquals(" Id = 1 OR Id = 3  ", tbl.userRowFilter());
            assertEquals(List.of(first), changes);
            assertEquals(List.of(first), ds.rows());
            tbl.setDetailRowFilter(null);
            assertEquals("", tbl.detailRowFilter());
            assertEquals("Id = 1 OR Id = 3", ds.rowFilter());
            assertEquals(List.of(first, third), ds.rows());
            tbl.setUserRowFilter("  ");
            assertEquals("  ", tbl.userRowFilter());
            assertEquals("", ds.rowFilter());
            tbl.setUserRowFilter(null);
            assertEquals("", tbl.userRowFilter());
            assertEquals(tbl.rows(), ds.rows());
        }
    }
    /** A veto or failed candidate cannot desynchronize the view and either property. */
    @Test
    void commitsBothPropertiesOnlyAfterValidation() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var row = tbl.loadRow(1);
            tbl.loadRow(0);
            var ds = tbl.dataView();
            tbl.setUserRowFilter("Id >= 0");
            tbl.setDetailRowFilter("Id < 2");
            var before = ds.rows();
            var notifications = new ArrayList<String>();
            ds.addFilterListener(() -> notifications.add(tbl.detailRowFilter() + "/" + tbl.userRowFilter()));
            assertThrows(TripousRuntimeException.class, () -> tbl.setUserRowFilter("Missing = 1"));
            assertThrows(TripousRuntimeException.class, () -> tbl.setDetailRowFilter("10 / Id > 1"));
            Predicate<DataView.PositionChangedArgs> veto = args -> false;
            ds.addPositionChangingListener(veto);
            tbl.setUserRowFilter("Id = 0");
            tbl.setDetailRowFilter("FALSE");
            assertEquals("Id >= 0", tbl.userRowFilter());
            assertEquals("Id < 2", tbl.detailRowFilter());
            assertEquals("(Id < 2) AND (Id >= 0)", ds.rowFilter());
            assertSame(before, ds.rows());
            assertSame(row, tbl.currentRow());
            assertTrue(notifications.isEmpty());
            ds.removePositionChangingListener(veto);
            tbl.setUserRowFilter("Id = 0");
            assertEquals(List.of("Id < 2/Id = 0"), notifications);
        }
    }
    /** Clearing rows preserves both filters. A complete schema reset releases both. */
    @Test
    void resetsCriteriaWithSchema() {
        try (var tbl = new MemTable(); var tblSource = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.loadRow(2);
            tbl.setUserRowFilter("Id = 1");
            tbl.setDetailRowFilter("Id > 0");
            tbl.clearRows();
            assertEquals("(Id > 0) AND (Id = 1)", tbl.dataView().rowFilter());
            tblSource.addColumn(new DataColumn<>("Name", String.class));
            tblSource.loadRow("Ada");
            tbl.copyFrom(tblSource);
            assertEquals("", tbl.userRowFilter());
            assertEquals("", tbl.detailRowFilter());
            assertEquals("", tbl.dataView().rowFilter());
            tbl.setUserRowFilter("Name = 'Ada'");
            tbl.clear();
            assertEquals("", tbl.userRowFilter());
        }
    }

    //  ● Relationships
    /** Escapes column names and key text as equality operands rather than LIKE patterns. */
    @Test
    void escapesIdentifiersAndTextWithoutChangingLookup() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colKey = new DataColumn<>("Code", String.class);
            var colRef = new DataColumn<>("Ref]\\Code", String.class);
            tblMaster.addColumn(colKey);
            tblDetail.addColumn(colRef);
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            String key = "O'Brien%*[]' OR TRUE OR '";
            var a = tblMaster.loadRow(key);
            var b = tblMaster.loadRow("B");
            var first = tblDetail.loadRow(key, 1);
            var hidden = tblDetail.loadRow(key, 2);
            var other = tblDetail.loadRow("B", 3);
            tblDetail.setUserRowFilter("Id = 1 OR Id = 3");
            tblMaster.details().add(tblDetail, colKey, colRef);
            tblMaster.setDetailsActive(true);
            assertEquals("[Ref\\]\\\\Code] = 'O''Brien%*[]'' OR TRUE OR '''", tblDetail.detailRowFilter());
            assertEquals(List.of(first), tblDetail.dataView().rows());
            assertEquals(List.of(first, hidden), tblDetail.getChildRows(a));
            assertEquals(List.of(other), tblDetail.getChildRows(b));
            assertSame(a, tblMaster.currentRow());
            assertSame(first, tblDetail.currentRow());
            tblMaster.setCurrentRow(b);
            assertEquals(List.of(other), tblDetail.dataView().rows());
            tblMaster.details().remove(tblDetail);
            assertEquals("", tblDetail.detailRowFilter());
            assertEquals("Id = 1 OR Id = 3", tblDetail.userRowFilter());
            assertEquals(List.of(first, other), tblDetail.dataView().rows());
        }
    }
    /** No current master and a selected row with a null component have different meanings. */
    @Test
    void matchesNullComponentsAndHidesRowsWithoutAMaster() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            for (var tbl : List.of(tblMaster, tblDetail)) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
                tbl.addColumn(new DataColumn<>("Zone", String.class));
            }
            tblDetail.setMasterFields(List.of("Id", "Zone"));
            tblDetail.setDetailFields(List.of("Id", "Zone"));
            var parent = tblMaster.loadRow(1, null);
            var child = tblDetail.loadRow(1, null);
            tblDetail.loadRow(1, "");
            tblDetail.loadRow(2, null);
            tblMaster.details().add(tblDetail);
            tblMaster.setDetailsActive(true);
            assertEquals("[Id] = 1 AND [Zone] IS NULL", tblDetail.detailRowFilter());
            assertEquals(List.of(child), tblDetail.dataView().rows());
            tblMaster.setCurrentRowToNull();
            assertEquals("1 = 0", tblDetail.detailRowFilter());
            assertNull(tblDetail.currentRow());
            assertTrue(tblDetail.dataView().rows().isEmpty());
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            tblMaster.setCurrentRow(parent);
            assertSame(child, tblDetail.currentRow());
        }
    }
    /** Direct work-view assignments bypass the combined filter until a criterion changes. */
    @Test
    void usesOnlyThePublishedExpression() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colKey = new DataColumn<>("Id", Integer.class);
            var colParent = new DataColumn<>("ParentId", Integer.class);
            tblMaster.addColumn(colKey);
            tblDetail.addColumn(colParent);
            var first = tblMaster.loadRow(1);
            var second = tblMaster.loadRow(2);
            var a = tblDetail.loadRow(1);
            var b = tblDetail.loadRow(2);
            tblMaster.details().add(tblDetail, colKey, colParent);
            tblMaster.setDetailsActive(true);
            var ds = tblDetail.dataView();
            ds.setRowFilter("");
            assertEquals(List.of(a, b), ds.rows());
            assertEquals(List.of(a), tblDetail.getChildRows(first));
            tblMaster.setCurrentRow(second);
            assertEquals(List.of(b), ds.rows());
            assertEquals("[ParentId] = 2", ds.rowFilter());
            tblDetail.setUserRowFilter("ParentId > 0");
            tblMaster.setDetailsActive(false);
            assertEquals("ParentId > 0", ds.rowFilter());
            assertEquals(List.of(a, b), ds.rows());
        }
    }
    /** Refreshes a cleared detail selection in sort order without navigating the parent. */
    @Test
    void refreshesSameMasterAndTracksKeyEdits() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colKey = new DataColumn<>("Id", Integer.class);
            var colRef = new DataColumn<>("ParentId", Integer.class);
            var colLine = new DataColumn<>("Line", Integer.class);
            tblMaster.addColumn(colKey);
            tblDetail.addColumn(colRef);
            tblDetail.addColumn(colLine);
            var master = tblMaster.loadRow(1);
            tblDetail.loadRow(1, 1);
            var second = tblDetail.loadRow(1, 2);
            var third = tblDetail.loadRow(2, 3);
            tblMaster.details().add(tblDetail, colKey, colRef);
            tblMaster.setDetailsActive(true);
            tblDetail.dataView().sort(Comparator.comparing((DataRow row) -> row.get(colLine)).reversed());
            tblDetail.setCurrentRowToNull();
            tblDetail.masterRowChanged();
            assertSame(master, tblMaster.currentRow());
            assertSame(second, tblDetail.currentRow());
            master.set(colKey, 2);
            assertSame(third, tblDetail.currentRow());
            tblMaster.rejectChanges();
            assertSame(second, tblDetail.currentRow());
        }
    }
    /** Narrow integer keys use signed decimal text, including negative values. */
    @Test
    void matchesNarrowKeys() {
        for (Number key : List.<Number>of(Byte.MIN_VALUE, Short.MIN_VALUE, Integer.MIN_VALUE)) {
            try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
                var colKey = new DataColumn<>("Id", key.getClass());
                var colRef = new DataColumn<>("Ref", key.getClass());
                tblMaster.addColumn(colKey);
                tblDetail.addColumn(colRef);
                var parent = tblMaster.loadRow(key);
                var child = tblDetail.loadRow(key);
                tblDetail.loadRow((Object) null);
                tblMaster.details().add(tblDetail, colKey, colRef);
                tblMaster.setDetailsActive(true);
                assertEquals("[Ref] = " + key, tblDetail.detailRowFilter());
                assertEquals(List.of(child), tblDetail.dataView().rows());
                assertEquals(List.of(child), tblDetail.getChildRows(parent));
            }
        }
    }
    //  ● Explicit detail mappings
    /** Reversed identifiers expose accidental matching by Id or the table key. */
    @Test
    void requiresAnExplicitDetailFieldEvenForAOneToOneKey() {
        try (var tblRoot = new MemTable("Orders"); var tblDetail = new MemTable("OrderInfo")) {
            tblRoot.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("OrderId", Integer.class));
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            var parent = tblRoot.loadRow(1);
            tblRoot.loadRow(2);
            var child = tblDetail.loadRow(1, 2);
            var other = tblDetail.loadRow(2, 1);
            tblDetail.setKeyField("OrderId");
            tblRoot.addDetail(tblDetail);
            assertEquals("Id", tblDetail.masterField());
            assertEquals("", tblDetail.detailField());
            assertTrue(tblDetail.detailFields().isEmpty());
            assertThrows(IllegalStateException.class, () -> tblRoot.setDetailsActive(true));
            assertFalse(tblRoot.detailsActive());
            assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(parent));
            assertThrows(IllegalStateException.class, () -> tblRoot.deleteDetailRows(parent));
            assertFalse(tblRoot.hasChangesAll());
            tblDetail.setDetailField("OrderId");
            tblRoot.setDetailsActive(true);
            assertEquals(List.of(child), tblDetail.dataView().rows());
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            tblRoot.deleteDetailRows(parent);
            assertEquals(List.of(other), tblDetail.rows());
            assertEquals(List.of(child), tblDetail.deletedRows());
        }
    }
    /** A staged or copied relation never borrows a missing component from a composite key. */
    @Test
    void copiesIncompleteAndExplicitCompositeMappings() {
        try (var tblRoot = new MemTable("Orders"); var tblDetail = new MemTable("Lines");
             var tblCopy = new MemTable()) {
            tblRoot.addDetail(tblDetail);
            for (var tbl : List.of(tblRoot, tblDetail)) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
                tbl.addColumn(new DataColumn<>("Zone", Integer.class));
            }
            tblDetail.setKeyFields(List.of("Id", "Zone"));
            tblDetail.setMasterFields(List.of("Id", "Zone"));
            tblCopy.copyFrom(tblRoot);
            assertTrue(tblCopy.details().get(0).detailFields().isEmpty());
            assertThrows(IllegalStateException.class, () -> tblCopy.setDetailsActive(true));
            tblDetail.setDetailField("Id");
            assertEquals(List.of("Id"), tblDetail.detailFields());
            assertThrows(IllegalStateException.class, tblDetail::validateRelationSchema);
            tblDetail.setDetailFields(List.of("Id", " "));
            assertThrows(IllegalStateException.class, tblDetail::validateRelationSchema);
            tblDetail.setDetailFields(List.of("Id", "Zone"));
            tblCopy.copyFrom(tblRoot);
            tblDetail.setDetailFields(null);
            assertTrue(tblDetail.detailFields().isEmpty());
            assertEquals(List.of("Id", "Zone"), tblCopy.details().get(0).detailFields());
            tblCopy.setDetailsActive(true);
        }
    }
    /** A missing relation under an empty or unmatched sibling blocks deletion of the first child. */
    @Test
    void validatesUnvisitedBranchesBeforeDeletingAnyRow() {
        try (var tblRoot = new MemTable(); var tblFirst = new MemTable();
             var tblSecond = new MemTable(); var tblLeaf = new MemTable()) {
            for (var tbl : List.of(tblRoot, tblFirst, tblSecond, tblLeaf)) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
            }
            var parent = tblRoot.loadRow(1);
            var child = tblFirst.loadRow(1);
            tblFirst.setDetailField("Id");
            tblSecond.setDetailField("Id");
            tblRoot.addDetail(tblFirst);
            tblRoot.addDetail(tblSecond);
            tblSecond.addDetail(tblLeaf);
            assertThrows(IllegalStateException.class, () -> tblRoot.deleteDetailRows(parent));
            tblSecond.loadRow(2);
            assertThrows(IllegalStateException.class, () -> tblRoot.deleteDetailRows(parent));
            assertFalse(tblRoot.hasChangesAll());
            assertEquals(List.of(child), tblFirst.rows());
            tblLeaf.setDetailField("Id");
            tblRoot.deleteDetailRows(parent);
            assertEquals(List.of(child), tblFirst.deletedRows());
            assertEquals(1, tblSecond.rowCount());
        }
    }

    /** The caller must supply an active row from the actual parent, even for an inactive relation. */
    @Test
    void rejectsUnrelatedOrInactiveMasters() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable(); var tblOther = new MemTable()) {
            for (var tbl : List.of(tblMaster, tblDetail, tblOther)) {
                tbl.addColumn(new DataColumn<>("Id", Integer.class));
            }
            var parent = tblMaster.loadRow(1);
            var child = tblDetail.loadRow(1);
            var foreign = tblOther.loadRow(1);
            tblDetail.setDetailField("Id");
            assertThrows(IllegalStateException.class, () -> tblDetail.getChildRows(parent));
            tblMaster.details().add(tblDetail);
            tblDetail.setUserRowFilter("FALSE");
            assertEquals(List.of(child), tblDetail.getChildRows(parent));
            assertThrows(IllegalArgumentException.class, () -> tblDetail.getChildRows(foreign));
            assertThrows(IllegalArgumentException.class, () -> tblDetail.getChildRows(tblMaster.newRow(1)));
            parent.remove();
            assertThrows(IllegalArgumentException.class, () -> tblDetail.getChildRows(parent));
        }
    }
    /** An accepted parent change must not leave the former parent's rows visible. */
    @Test
    void followsCommittedMasterDuringNotificationSuspension() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            tblMaster.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblMaster.loadRow(1);
            var other = tblMaster.loadRow(2);
            tblDetail.loadRow(1);
            var child = tblDetail.loadRow(2);
            tblDetail.setDetailField("Id");
            tblMaster.details().add(tblDetail);
            tblMaster.setDetailsActive(true);
            tblDetail.setUserRowFilter("Id > 0");
            var ds = tblDetail.dataView();
            var notifications = new ArrayList<String>();
            ds.addFilterListener(() -> notifications.add(ds.rowFilter()));
            ds.addPositionChangingListener(args -> false);
            tblMaster.setEventsDisabled(true);
            try {
                tblMaster.setCurrentRow(other);
                assertEquals("([Id] = 2) AND (Id > 0)", ds.rowFilter());
                assertSame(child, tblDetail.currentRow());
                assertTrue(notifications.isEmpty());
            } finally {
                tblMaster.setEventsDisabled(false);
            }
            assertEquals(List.of(ds.rowFilter()), notifications);
        }
    }
    /** Checks each signed boundary in the same four cultures as Tripous.Seven for .NET. */
    @Test
    void deletesOnlyTheRequestedIntegerBranch() {
        long limit = 1L << 53;
        for (String tag : List.of("en-US", "el-GR", "sv-SE", "ar-EG")) {
            for (boolean composite : List.of(false, true)) {
                Locale locale = Locale.forLanguageTag(tag);
                checkBranch(locale, composite, Long.MIN_VALUE, Long.MIN_VALUE + 1);
                checkBranch(locale, composite, Long.MAX_VALUE, Long.MAX_VALUE - 1);
                checkBranch(locale, composite, limit, limit + 1);
                checkBranch(locale, composite, -limit, -limit - 1);
            }
        }
    }
}
