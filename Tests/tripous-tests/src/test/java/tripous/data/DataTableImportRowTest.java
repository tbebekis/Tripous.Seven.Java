/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Tests independent row imports across schemas, change states and work views. */
class DataTableImportRowTest {
    //  ● Row versions
    /** Ignores a missing or detached source, including a rejected addition. */
    @Test
    void ignoresMissingAndDetachedRows() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var row = tbl.addRow(1);
            row.remove();
            tbl.addChangeListener(() -> fail("An ignored import must not publish changes"));
            tbl.importRow(null);
            tbl.importRow(tbl.newRow(2));
            tbl.importRow(row);
            assertFalse(tbl.hasChanges());
            assertEquals(0, tbl.rowCount());
        }
    }
    /** The destination controls insertion order and owns both versions independently. */
    @Test
    void preservesStatesAndRejectsInDestinationOrder() {
        try (var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Name", String.class));
            var unchanged = tblSource.loadRow("Same");
            var modified = tblSource.loadRow("Before");
            modified.set("Name", "After");
            var deleted = tblSource.loadRow("Original");
            deleted.set("Name", "Last");
            deleted.remove();
            var added = tblSource.addRow("New");
            try (var tbl = tblSource.clone()) {
                tbl.loadRow("Existing");
                tbl.importRow(modified);
                tbl.importRow(deleted);
                tbl.importRow(added);
                tbl.importRow(unchanged);
                assertEquals(List.of(DataRowState.Unchanged, DataRowState.Modified, DataRowState.Added,
                        DataRowState.Unchanged), tbl.rows().stream().map(DataRow::state).toList());
                var col = tbl.findColumn("Name");
                var copy = tbl.rows().get(1);
                var removed = tbl.deletedRows().getFirst();
                assertSame(tbl, copy.table());
                assertNotSame(modified, copy);
                assertEquals("After", copy.get(col));
                assertEquals("Before", copy.getOriginal(col));
                assertEquals(DataRowState.Deleted, removed.state());
                assertEquals("Last", removed.get(col));
                assertEquals("Original", removed.getOriginal(col));
                assertThrows(IllegalStateException.class, () -> tbl.rows().get(2).getOriginal(col));
                copy.set("Name", "Independent");
                assertEquals("After", modified.get("Name"));
                tbl.rejectChanges();
                assertEquals(List.of("Existing", "Before", "Original", "Same"),
                        tbl.rows().stream().map(row -> row.get("Name")).toList());
                assertSame(removed, tbl.rows().get(2));
                assertFalse(tbl.hasChanges());
                assertEquals(DataRowState.Deleted, deleted.state());
                assertEquals(DataRowState.Modified, modified.state());
                assertEquals(DataRowState.Added, added.state());
            }
        }
    }
    /** Accepting the imported deletion and modification leaves the source intact. */
    @Test
    void acceptsIndependentChanges() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Value", Integer.class));
            var row = tbl.loadRow(1);
            row.set("Value", 2);
            tbl.importRow(row);
            var copy = tbl.rows().getLast();
            assertNotSame(row, copy);
            row.remove();
            tbl.importRow(row);
            assertEquals(2, tbl.deletedRows().size());
            tbl.acceptChanges();
            assertEquals(List.of(copy), tbl.rows());
            assertEquals(2, copy.getOriginal(tbl.findColumn("Value")));
            assertTrue(tbl.deletedRows().isEmpty());
        }
    }

    //  ● Schema mapping
    /** Maps names regardless of case, including read-only fields, explicit nulls and absent defaults. */
    @Test
    void mapsDestinationColumns() {
        try (var tblSource = new DataTable(); var tbl = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Id", Integer.class));
            tblSource.addColumn(new DataColumn<>("Ignored", Long.class));
            tblSource.addColumn(new DataColumn<>("Label", String.class));
            var row = tblSource.loadRow(8, 3L, null);
            row.set("Id", 9);
            var colKey = new DataColumn<>("ID", Long.class);
            colKey.setReadOnly(true);
            tbl.addColumn(new DataColumn<>("label", String.class, "Title", "Fallback", 20));
            tbl.addColumn(new DataColumn<>("Other", String.class, "Other", "Default", 10));
            tbl.addColumn(colKey);
            tbl.importRow(row);
            var copy = tbl.rows().getFirst();
            assertNull(copy.get("Label"));
            assertEquals("Default", copy.get("Other"));
            assertEquals("Default", copy.getOriginal(tbl.findColumn("Other")));
            assertEquals(9L, copy.get(colKey));
            assertEquals(8L, copy.getOriginal(colKey));
            assertThrows(ReadOnlyException.class, () -> copy.set(colKey, 10L));
        }
    }
    /** Clones binary values for both stored versions. */
    @Test
    void isolatesBinaryData() {
        try (var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Image", byte[].class));
            var original = new byte[]{1};
            var current = new byte[]{2};
            var row = tblSource.loadRow(original);
            row.set("Image", current);
            try (var tbl = tblSource.clone()) {
                tbl.importRow(row);
                original[0] = 3;
                current[0] = 4;
                var copy = tbl.rows().getFirst();
                assertArrayEquals(new byte[]{2}, (byte[]) copy.get("Image"));
                assertArrayEquals(new byte[]{1}, (byte[]) copy.getOriginal(tbl.findColumn("Image")));
            }
        }
    }
    /** Evaluates target formulas using both destination versions even when the source has other formulas. */
    @Test
    void recalculatesBothVersions() {
        try (var tblSource = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("X", Integer.class));
            tblSource.addColumn(new DataColumn<>("Total", Integer.class));
            tblSource.findColumn("Total").setExpression("X * 2");
            var row = tblSource.loadRow(2, null);
            row.set("X", 4);
            try (var tbl = tblSource.clone()) {
                var colTotal = tbl.findColumn("Total");
                colTotal.setExpression("X * 3");
                tbl.importRow(row);
                row.remove();
                tbl.importRow(row);
                for (var copy : List.of(tbl.rows().getFirst(), tbl.deletedRows().getFirst())) {
                    assertEquals(12, copy.get(colTotal));
                    assertEquals(6, copy.getOriginal(colTotal));
                }
                tbl.rejectChanges();
                assertEquals(6, tbl.rows().getLast().get(colTotal));
                assertEquals(8, row.get("Total"));
            }
        }
    }

    //  ● Constraints
    /** Rejects a duplicate current or original key before storing either version. */
    @Test
    void protectsCurrentAndBaselineKeys() {
        try (var tblSource = new DataTable(); var tbl = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Id", Integer.class));
            var colId = new DataColumn<>("Id", Integer.class);
            colId.setUnique(true);
            tbl.addColumn(colId);
            var existing = tbl.loadRow(1);
            existing.set(colId, 2);
            var duplicate = tblSource.loadRow(1);
            duplicate.set("Id", 3);
            var conflict = tblSource.loadRow(4);
            conflict.set("Id", 2);
            assertThrows(IllegalArgumentException.class, () -> tbl.importRow(duplicate));
            assertThrows(IllegalArgumentException.class, () -> tbl.importRow(conflict));
            duplicate.remove();
            assertThrows(IllegalArgumentException.class, () -> tbl.importRow(duplicate));
            assertEquals(List.of(existing), tbl.rows());
            assertTrue(tbl.deletedRows().isEmpty());
            conflict.remove();
            tbl.importRow(conflict);
            tbl.rejectChanges();
            assertEquals(List.of(1, 4), tbl.rows().stream().map(row -> row.get(colId)).toList());
        }
    }
    /** Failed type, length, null and range checks leave the destination untouched. */
    @Test
    void rejectsInvalidVersions() {
        try (var tblSource = new DataTable(); var tbl = new DataTable()) {
            tblSource.addColumn(new DataColumn<>("Name", String.class));
            tblSource.addColumn(new DataColumn<>("Id", Object.class));
            var colName = new DataColumn<>("Name", String.class, "Name", null, 3);
            colName.setAllowDbNull(false);
            tbl.addColumn(colName);
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var invalid = tblSource.loadRow(null, 1);
            invalid.set("Name", "Ok");
            var tooLong = tblSource.loadRow("Long", 2);
            tooLong.set("Name", "Ok");
            tbl.addChangeListener(() -> fail("An invalid row must not be published"));
            assertThrows(NoNullAllowedException.class, () -> tbl.importRow(invalid));
            assertThrows(IllegalArgumentException.class, () -> tbl.importRow(tooLong));
            assertThrows(ArithmeticException.class, () -> tbl.importRow(tblSource.addRow("Ok", 2147483648L)));
            assertThrows(ClassCastException.class, () -> tbl.importRow(tblSource.addRow("Ok", "bad")));
            assertEquals(0, tbl.rowCount());
        }
    }

    //  ● Work views
    /** A cloned item table accepts an added row without regenerating a key or replaying defaults. */
    @Test
    void importsOneDefaultRow() {
        try (var tblSource = new MemTable("Item")) {
            tblSource.addColumn(new DataColumn<>("Id", Long.class));
            tblSource.addColumn(new DataColumn<>("Name", String.class));
            tblSource.initializeAutoInc();
            tblSource.addNewRow();
            var source = tblSource.addNewRow();
            source.set("Name", "Default");
            try (var tbl = tblSource.clone()) {
                var events = new ArrayList<DataTableEvent.Kind>();
                tbl.addTableListener(event -> events.add(event.kind()));
                tbl.importRow(source);
                assertEquals(List.of(DataTableEvent.Kind.RowAdding, DataTableEvent.Kind.RowAdded,
                        DataTableEvent.Kind.NewRowAdded), events);
                var packet = new JsonDataTable(tbl);
                assertEquals(1, packet.rows().size());
                assertEquals(4, packet.rows().getFirst().state());
                assertArrayEquals(new Object[]{source.get("Id"), "Default"}, packet.rows().getFirst().data());
                assertSame(tbl.rows().getFirst(), tbl.currentRow());
            }
        }
    }
    /** Imports preserve the source master key even when another parent is selected. */
    @Test
    void preservesHiddenDetailAndSelection() {
        try (var tblMaster = new MemTable("Master"); var tblDetail = new MemTable("Detail")) {
            tblMaster.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(new DataColumn<>("ParentId", Integer.class));
            tblDetail.setDetailField("ParentId");
            tblMaster.details().add(tblDetail);
            tblMaster.setDetailsActive(true);
            var first = tblMaster.addRow(1);
            var second = tblMaster.addRow(2);
            tblMaster.setCurrentRow(first);
            var visible = tblDetail.addRow(10, 1);
            try (var tblSource = new DataTable()) {
                tblSource.assignSchema(tblDetail);
                tblDetail.importRow(tblSource.loadRow(20, 2));
                assertSame(visible, tblDetail.currentRow());
                tblMaster.setCurrentRow(second);
                assertEquals(20, tblDetail.currentRow().get("Id"));
                tblDetail.importRow(tblSource.loadRow(21, 2));
                assertEquals(21, tblDetail.currentRow().get("Id"));
            }
        }
    }
    /** Data load scope owns deferred checks and reconciles the view on completion. */
    @Test
    void respectsDataLoad() {
        try (var tbl = new MemTable("Item")) {
            var colId = new DataColumn<>("Id", Integer.class);
            colId.setAllowDbNull(false);
            tbl.addColumn(colId);
            try (var tblSource = new DataTable()) {
                tblSource.addColumn(new DataColumn<>("Id", Integer.class));
                var source = tblSource.loadRow((Object) null);
                tbl.beginDataLoad();
                try {
                    tbl.importRow(source);
                    assertTrue(tbl.isLoadingData());
                    assertNull(tbl.currentRow());
                    tbl.rows().getFirst().set("Id", 3);
                    tbl.rows().getFirst().acceptChanges();
                } finally {
                    tbl.endDataLoad();
                }
                assertEquals(3, tbl.currentRow().get("Id"));
            }
        }
    }
}
