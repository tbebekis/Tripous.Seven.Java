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

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRowState;
import tripous.data.DataTable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests table schema, loading, and row change tracking through the public API. */
class DataTableTest {
    //  ● Column lookup
    /** Column lookup ignores case while preserving the original name and instance. */
    @Test
    void findsColumnsByNamePositionAndReference() {
        var tbl = new DataTable();
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colName);

        assertSame(colName, tbl.findColumn("NAME"));
        assertSame(colName, tbl.findColumn(0));
        assertEquals(0, tbl.indexOfColumn(colName));
        assertThrows(IllegalArgumentException.class, () -> tbl.addColumn(new DataColumn<>("name", String.class)));
        assertEquals("Name", tbl.columns().getFirst().name());
    }

    //  ● Change tracking
    /** Rejecting changes restores original values and the original row order. */
    @Test
    void rejectsEditsDeletionsAndAdditionsTogether() {
        var tbl = new DataTable();
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colName);
        var dana = tbl.loadRow("Dana");
        var alex = tbl.loadRow("Alex");
        alex.set(colName, "Updated");
        tbl.deleteRow(dana);
        var added = tbl.addRow("New");

        assertTrue(tbl.hasChanges());
        tbl.rejectChanges();

        assertEquals(List.of(dana, alex), tbl.rows());
        assertEquals("Alex", alex.get(colName));
        assertEquals(DataRowState.Detached, added.state());
        assertFalse(tbl.hasChanges());
    }

    //  ● Row loading
    /** An invalid replacement preserves the previous table contents. */
    @Test
    void rejectsDuplicateKeysDuringRowReplacement() {
        var tbl = new DataTable();
        var colId = new DataColumn<>("Id", Long.class);
        colId.setUnique(true);
        tbl.addColumn(colId);
        var existing = tbl.loadRow(1L);

        assertThrows(IllegalArgumentException.class,
                () -> tbl.AssignRows(List.of(Map.of("ID", 2L), Map.of("id", 2L))));
        assertEquals(List.of(existing), tbl.rows());
        assertFalse(tbl.hasChanges());
    }
}
