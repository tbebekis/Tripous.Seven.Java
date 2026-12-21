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

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises read-only columns at the row attachment boundary. */
class ReadOnlyColumnTest {
    //  ● Row edits
    /** Detached values can be initialized before the first protected assignment. */
    @Test
    void protectsEvenSameValueAssignmentsAfterAttachment() {
        try (var tbl = new DataTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            assertFalse(colId.readOnly());
            colId.setDefaultValue(1);
            colId.setReadOnly(true);
            tbl.addColumn(colId);
            var row = tbl.newRow();
            assertEquals(1, row.get(colId));
            row.set(colId, 2);
            row.fromObject(Map.of("ID", 3));
            tbl.addRow(row);
            assertEquals(4, tbl.addRow(4).get(colId));
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> events.add(event.kind()));
            var error = assertThrows(ReadOnlyException.class, () -> row.set(colId, 5));
            assertInstanceOf(TripousRuntimeException.class, error);
            assertTrue(error.getMessage().contains("Id"));
            assertThrows(ReadOnlyException.class, () -> row.set("id", 3));
            assertThrows(ReadOnlyException.class, () -> row.set(0, null));
            assertTrue(events.isEmpty());
            assertEquals(3, row.get(colId));
            assertEquals(DataRowState.Added, row.state());
        }
    }
    /** Bulk edits validate all included columns before changing any cell. */
    @Test
    void respectsExclusionsWithoutPartialWrites() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Name", String.class));
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            var row = tbl.loadRow("One", 1);
            var source = tbl.newRow("Two", 2);
            colId.setReadOnly(true);
            assertThrows(ReadOnlyException.class, () -> row.fromObject(Map.of("Name", "Other", "Id", 1)));
            assertThrows(ReadOnlyException.class, () -> row.copyFromRow(source));
            assertEquals("One", row.get("Name"));
            assertEquals(DataRowState.Unchanged, row.state());
            row.copyFromRow(source, Set.of("ID"));
            assertEquals("Two", row.get("Name"));
            assertEquals(1, row.get(colId));
            assertThrows(ReadOnlyException.class, () -> row.set(colId, 2));
            assertEquals(DataRowState.Modified, row.state());
        }
    }
    /** A pre-change handler may protect a column during a single or bulk edit. */
    @Test
    void rechecksProtectionAfterColumnChanging() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.addColumn(colName);
            var row = tbl.loadRow(1, "One");
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> {
                events.add(event.kind());
                if (event.kind() == DataTableEvent.Kind.ColumnChanging) {
                    colName.setReadOnly(true);
                }
            });
            assertThrows(ReadOnlyException.class, () -> row.set("Name", "Two"));
            colName.setReadOnly(false);
            assertThrows(ReadOnlyException.class, () -> row.fromObject(Map.of("Id", 2, "Name", "Two")));
            assertEquals(List.of(DataTableEvent.Kind.ColumnChanging, DataTableEvent.Kind.ColumnChanging), events);
            assertEquals(1, row.get("Id"));
            assertEquals("One", row.get(colName));
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Lifecycle
    /** Locking a modified field preserves its baseline and does not prevent deletion or rejection. */
    @Test
    void preservesRollbackAndCopies() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var row = tbl.loadRow("Original");
            row.set(colName, "Edit");
            colName.setReadOnly(true);
            try (var tblCopy = tbl.copy(); var tblSchema = tbl.clone()) {
                assertTrue(tblSchema.findColumn("Name").readOnly());
                assertTrue(tblCopy.findColumn("Name").readOnly());
                assertThrows(ReadOnlyException.class, () -> tblCopy.rows().getFirst().set("Name", "Other"));
                tblCopy.findColumn("Name").setReadOnly(false);
                assertTrue(colName.readOnly());
            }
            tbl.rejectChanges();
            assertEquals("Original", row.get(colName));
            assertTrue(row.remove());
            assertThrows(IllegalStateException.class, () -> row.set(colName, "Deleted"));
            tbl.rejectChanges();
            assertEquals("Original", row.get(colName));
            colName.setReadOnly(false);
            row.set(colName, "New");
            colName.setReadOnly(true);
            tbl.acceptChanges();
            assertEquals("New", row.getOriginal(colName));
        }
    }
    /** Loading establishes protected values without granting permission for normal edits. */
    @Test
    void permitsLoadingButNotEditsDuringLoad() throws SQLException {
        try (var tbl = new MemTable("Countries")) {
            var colName = new DataColumn<>("Name", String.class);
            colName.setReadOnly(true);
            tbl.addColumn(colName);
            tbl.beginDataLoad();
            try {
                var row = tbl.loadRow("One");
                assertThrows(ReadOnlyException.class, () -> row.set(colName, "Other"));
            } finally {
                tbl.endDataLoad();
            }
            tbl.assignRows(List.of(Map.of("Name", "Two")));
            assertEquals("Two", tbl.rows().getFirst().get(colName));
            var info = new DbConnectionInfo();
            info.setConnectionString("Database=:memory:");
            new SqlStore(info).selectTo(tbl, "select 'Three' as Name");
            var loaded = tbl.rows().getFirst();
            assertEquals("Three", loaded.get(colName));
            assertFalse(tbl.hasChanges());
            assertThrows(ReadOnlyException.class, () -> loaded.set(colName, "Four"));
        }
    }
    /** MemTable supplies master keys to detached detail rows before protection takes effect. */
    @Test
    void initializesDetailKeys() {
        try (var tblMaster = new MemTable("Customer"); var tblDetail = new MemTable("Contact")) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colCustomerId = new DataColumn<>("CustomerId", Integer.class);
            colCustomerId.setReadOnly(true);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(colCustomerId);
            tblMaster.details().add(tblDetail, colId, colCustomerId);
            tblMaster.addRow(42);
            var row = tblDetail.addNewRow();
            assertEquals(42, row.get(colCustomerId));
            assertThrows(ReadOnlyException.class, () -> row.set(colCustomerId, 43));
        }
    }
}
