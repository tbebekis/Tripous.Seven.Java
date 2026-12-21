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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises schema changes independently of automatic recalculation during row edits. */
class ExpressionSchemaTest {
    //  ● Column definitions
    /** Parsing is immediate, but an unattached column can refer to a future schema. */
    @Test
    void configuresDetachedColumns() {
        var col = new DataColumn<>("Amount", Integer.class);
        assertEquals("", col.expression());
        assertFalse(col.isComputed());
        assertThrows(TripousRuntimeException.class, () -> col.setExpression("X +"));
        assertFalse(col.readOnly());
        col.setExpression(" X + 1 ");
        assertEquals(" X + 1 ", col.expression());
        assertTrue(col.isComputed());
        assertTrue(col.readOnly());
        assertThrows(ReadOnlyException.class, () -> col.setReadOnly(false));
        assertThrows(IllegalArgumentException.class, () -> col.setUnique(true));
        assertThrows(TripousRuntimeException.class, () -> col.setExpression(")"));
        assertEquals(" X + 1 ", col.expression());
        col.setExpression("  ");
        assertEquals("", col.expression());
        assertTrue(col.readOnly());
        col.setReadOnly(false);
        col.setUnique(true);
        assertThrows(IllegalArgumentException.class, () -> col.setExpression("1"));
        assertFalse(col.isComputed());
        assertFalse(col.readOnly());
    }
    /** Logical Boolean results and integer results share storage but use distinct conversions. */
    @Test
    void keepsLogicalBooleanConversion() {
        try (var tbl = new DataTable()) {
            var col = new DataColumn<>("Result", Integer.class);
            tbl.addColumn(col);
            var row = tbl.loadRow(0);
            col.setExpression("-7", DataFieldType.Boolean);
            assertEquals(1, row.get(col));
            assertThrows(IllegalArgumentException.class, () -> col.setExpression("1", DataFieldType.Int64));
            assertEquals(1, row.get(col));
            col.setExpression("-7");
            assertEquals(-7, row.get(col));
            assertThrows(ReadOnlyException.class, () -> row.set(col, 1));
        }
    }

    //  ● Existing rows
    /** All versions use the new expression and retain the original change tracking state. */
    @Test
    void recalculatesCurrentOriginalAndDeletedVersions() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            var colZ = new DataColumn<>("Z", Integer.class);
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            tbl.addColumn(colZ);
            var modified = tbl.loadRow(2, 0, 0);
            var deleted = tbl.loadRow(7, 0, 0);
            var unchanged = tbl.loadRow(8, 0, 0);
            var added = tbl.addRow(10, 0, 0);
            modified.set(colX, 5);
            deleted.remove();
            colZ.setExpression("Y+1");
            colY.setExpression("X*2");
            assertEquals(11, modified.get(colZ));
            colY.setExpression("X*3");
            assertEquals(15, modified.get(colY));
            assertEquals(16, modified.get(colZ));
            assertEquals(6, modified.getOriginal(colY));
            assertEquals(7, modified.getOriginal(colZ));
            assertEquals(22, deleted.getOriginal(colZ));
            assertEquals(25, unchanged.get(colZ));
            assertEquals(31, added.get(colZ));
            assertEquals(DataRowState.Modified, modified.state());
            assertEquals(DataRowState.Deleted, deleted.state());
            assertEquals(DataRowState.Unchanged, unchanged.state());
            assertEquals(DataRowState.Added, added.state());
            tbl.rejectChanges();
            assertEquals(7, modified.get(colZ));
            assertEquals(22, deleted.get(colZ));
            assertFalse(tbl.hasChanges());
        }
    }
    /** Removing an expression uses the default and updates its consumers before notification. */
    @Test
    void clearsFormulaAndNotifiesOnce() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            colX.setDefaultValue(42);
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            var row = tbl.loadRow(1, 0);
            colY.setExpression("X+1");
            colX.setExpression("10");
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> {
                events.add(event.kind());
                assertFalse(colX.isComputed());
                assertEquals(43, row.get(colY));
            });
            colX.setExpression("10");
            colX.setExpression(null);
            colX.setExpression("");
            assertEquals(List.of(DataTableEvent.Kind.TableChanged), events);
            assertTrue(colX.readOnly());
            assertEquals(42, row.get(colX));
            assertEquals(43, row.getOriginal(colY));
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Atomicity
    /** A later failure leaves the earlier row, definition, listeners and graph untouched. */
    @Test
    void rejectsFailedReplacement() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            var colZ = new DataColumn<>("Z", Integer.class);
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            tbl.addColumn(colZ);
            var first = tbl.loadRow(2, 0, 0);
            var last = tbl.loadRow(0, 0, 0);
            last.set(colX, 4);
            colY.setExpression("X*3");
            colZ.setExpression("Y+1");
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(events::add);
            assertThrows(TripousRuntimeException.class, () -> colY.setExpression("10/X"));
            assertThrows(TripousRuntimeException.class, () -> colY.setExpression("Z+1"));
            assertThrows(TripousRuntimeException.class, () -> colY.setExpression("Y"));
            assertThrows(TripousRuntimeException.class, () -> colX.setExpression("Missing"));
            assertFalse(colX.readOnly());
            assertEquals("X*3", colY.expression());
            assertEquals(6, first.get(colY));
            assertEquals(7, first.getOriginal(colZ));
            assertEquals(13, last.get(colZ));
            assertEquals(1, last.getOriginal(colZ));
            assertTrue(events.isEmpty());
            assertThrows(IllegalStateException.class, () -> tbl.removeColumn(colX));
            colY.setExpression("X+2");
            assertEquals(5, first.get(colZ));
        }
    }
    /** A constraint violation in a dependent column prevents a partial schema change. */
    @Test
    void validatesDependentLengths() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            var colLabel = new DataColumn<>("Label", String.class);
            colLabel.setMaxLength(3);
            tbl.addColumn(colName);
            tbl.addColumn(colLabel);
            var row = tbl.loadRow("A", "");
            colLabel.setExpression("Name + '!'");
            assertThrows(IllegalArgumentException.class, () -> colName.setExpression("'ABC'"));
            assertFalse(colName.isComputed());
            assertFalse(colName.readOnly());
            assertEquals("A", row.get(colName));
            assertEquals("A!", row.get(colLabel));
        }
    }

    //  ● Schema layout
    /** Binding or evaluation failure restores ownership, registration and both row layouts. */
    @Test
    void rollsBackFailedInsertion() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            tbl.addColumn(colX);
            var row = tbl.loadRow(3);
            var deleted = tbl.loadRow(0);
            deleted.remove();
            var colY = new DataColumn<>("Y", Integer.class);
            colY.setExpression("Missing");
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> events.add(event.kind()));
            assertThrows(TripousRuntimeException.class, () -> tbl.addColumn(0, colY));
            assertNull(colY.table());
            colY.setExpression("12/X");
            assertThrows(TripousRuntimeException.class, () -> tbl.addColumn(0, colY));
            assertNull(colY.table());
            assertTrue(events.isEmpty());
            assertEquals(List.of(colX), tbl.columns());
            assertEquals(3, row.get(0));
            assertEquals(0, deleted.getOriginal(colX));
            colY.setName("NewY");
            colY.setExpression("X+2");
            tbl.addColumn(0, colY);
            assertEquals(List.of(DataTableEvent.Kind.ColumnAdded), events);
            assertEquals(5, row.get(0));
            assertEquals(3, row.get(1));
            assertEquals(2, deleted.getOriginal(colY));
            assertEquals(5, row.getOriginal(colY));
        }
    }
    /** Rejects removal of referenced sources and drops old dependencies on removal or clear. */
    @Test
    void maintainsSchemaDependencies() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            colY.setExpression("X+1");
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            tbl.addColumn(0, new DataColumn<>("Before", String.class));
            assertThrows(IllegalStateException.class, () -> tbl.removeColumn("x"));
            assertThrows(IllegalStateException.class, () -> tbl.removeColumn(1));
            assertTrue(tbl.removeColumn(colY));
            assertTrue(tbl.removeColumn(colX));
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            tbl.clear();
            assertNull(colY.table());
            tbl.addColumn(colX);
            assertTrue(tbl.removeColumn(colX));
        }
    }
}
