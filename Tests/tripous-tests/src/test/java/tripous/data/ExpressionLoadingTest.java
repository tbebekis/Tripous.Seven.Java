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

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the transition from initial input to calculated attached and baseline rows. */
class ExpressionLoadingTest {
    //  ● Helpers
    /** Defines a chain in reverse calculation order to exercise the dependency planner. */
    private static void define(DataTable tbl) {
        var colX = new DataColumn<>("X", Integer.class);
        colX.setDefaultValue(2);
        var colZ = new DataColumn<>("Z", Integer.class);
        var colY = new DataColumn<>("Y", Integer.class);
        tbl.addColumn(colX);
        tbl.addColumn(colZ);
        tbl.addColumn(colY);
        colZ.setExpression("Y + 1");
        colY.setExpression("12 / X");
    }
    /** Checks that computed values were included in both versions before publication. */
    private static void checkBaseline(DataRow row, Integer y) {
        assertEquals(DataRowState.Unchanged, row.state());
        assertEquals(y, row.get("Y"));
        assertEquals(y, row.getOriginal(row.findColumn("Y")));
        Integer z = y == null ? null : y + 1;
        assertEquals(z, row.get("Z"));
        assertEquals(z, row.getOriginal(row.findColumn("Z")));
    }

    //  ● Attachment
    /** The last detached edit in RowAdding is included in the calculation seen by RowAdded. */
    @Test
    void calculatesAfterInitializationBeforePublication() {
        try (var tbl = new DataTable()) {
            define(tbl);
            var row = tbl.newRow();
            row.set("Y", 700);
            row.set("Z", 800);
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> {
                events.add(event.kind());
                switch (event.kind()) {
                    case RowAdding -> {
                        assertEquals(DataRowState.Detached, row.state());
                        assertEquals(700, row.get("Y"));
                        row.set("X", 4);
                    }
                    case RowAdded -> {
                        assertEquals(DataRowState.Added, row.state());
                        assertEquals(3, row.get("Y"));
                        assertEquals(4, row.get("Z"));
                    }
                    default -> fail("Unexpected event: " + event.kind());
                }
            });
            tbl.addRow(row);
            assertEquals(List.of(DataTableEvent.Kind.RowAdding, DataTableEvent.Kind.RowAdded), events);
            assertThrows(ReadOnlyException.class, () -> row.set("Z", 9));
        }
    }
    /** Defaults, supplied placeholders and nulls are handled consistently. */
    @Test
    void handlesEmptyAndPositionalRows() {
        try (var tbl = new DataTable()) {
            define(tbl);
            assertEquals(7, tbl.addEmptyRow().get("Z"));
            assertEquals(5, tbl.addRow(3, 777, 888).get("Z"));
            assertNull(tbl.addRow(null, 777, 888).get("Z"));
            tbl.acceptChanges();
            checkBaseline(tbl.rows().getFirst(), 6);
            checkBaseline(tbl.rows().getLast(), null);
        }
    }
    /** A failed calculation never attaches a row or overwrites detached input. */
    @Test
    void canCorrectAndRetryAnAttachment() {
        try (var tbl = new DataTable()) {
            define(tbl);
            var row = tbl.newRow(0, 77, 88);
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> events.add(event.kind()));
            assertThrows(TripousRuntimeException.class, () -> tbl.addRow(row));
            assertEquals(DataRowState.Detached, row.state());
            assertEquals(77, row.get("Z"));
            assertEquals(88, row.get("Y"));
            assertEquals(0, tbl.rowCount());
            assertEquals(List.of(DataTableEvent.Kind.RowAdding), events);
            row.set("X", 6);
            tbl.addRow(row);
            assertEquals(3, row.get("Z"));
            assertEquals(0, row.insertionOrder());
        }
    }
    /** The master key and the generated negative detail key are available to expressions. */
    @Test
    void calculatesAfterMemTableKeys() {
        try (var tblMaster = new MemTable("Customer"); var tblDetail = new MemTable("Contact")) {
            var colMasterId = new DataColumn<>("Id", Integer.class);
            var colCustomerId = new DataColumn<>("CustomerId", Integer.class);
            var colResult = new DataColumn<>("Result", Integer.class);
            tblMaster.addColumn(colMasterId);
            tblDetail.addColumn(new DataColumn<>("Id", Integer.class));
            tblDetail.addColumn(colCustomerId);
            tblDetail.addColumn(colResult);
            tblDetail.initializeAutoInc();
            colResult.setExpression("CustomerId + Id");
            tblMaster.details().add(tblDetail, colMasterId, colCustomerId);
            tblMaster.addRow(42);
            var row = tblDetail.addNewRow();
            assertEquals(-1, row.get("Id"));
            assertEquals(41, row.get(colResult));
            assertSame(row, tblDetail.currentRow());
        }
    }

    //  ● Baseline loading
    /** An explicit baseline uses calculated values without modifying the caller's array. */
    @Test
    void loadsBaselineFromArray() {
        try (var tbl = new DataTable()) {
            define(tbl);
            Object[] values = {3, "ignored", 777};
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> {
                events.add(event.kind());
                if (event.kind() == DataTableEvent.Kind.RowAdded) {
                    checkBaseline(event.row(), 4);
                }
            });
            var row = tbl.loadRow(values);
            assertArrayEquals(new Object[]{3, "ignored", 777}, values);
            assertThrows(TripousRuntimeException.class, () -> tbl.loadRow(0, null, null));
            assertThrows(IllegalArgumentException.class, () -> tbl.loadRow(3));
            assertEquals(List.of(DataTableEvent.Kind.RowAdded), events);
            assertEquals(1, tbl.rowCount());
            row.set("X", 2);
            assertEquals(7, row.get("Z"));
            tbl.rejectChanges();
            checkBaseline(row, 4);
        }
    }
    /** Failed map batches neither append a prefix nor replace the prior rows or their state. */
    @Test
    void stagesObjectListsBeforePublishing() {
        try (var tbl = new DataTable()) {
            define(tbl);
            tbl.loadObjectList(List.of(Map.of("x", 4, "Y", "ignored"), Map.of("Z", 77)));
            checkBaseline(tbl.rows().getFirst(), 3);
            checkBaseline(tbl.rows().getLast(), null);
            var old = tbl.rows();
            old.getFirst().set("X", 2);
            var invalid = List.of(Map.of("X", 3), Map.of("X", 0));
            assertThrows(TripousRuntimeException.class, () -> tbl.loadObjectList(invalid));
            assertThrows(TripousRuntimeException.class, () -> tbl.assignRows(invalid));
            assertEquals(old, tbl.rows());
            assertEquals(DataRowState.Modified, old.getFirst().state());
            assertEquals(7, old.getFirst().get("Z"));
            tbl.assignRows(List.of(Map.of("X", 6, "Y", 555)));
            checkBaseline(tbl.rows().getFirst(), 2);
            assertFalse(tbl.hasChanges());
        }
    }
    /** Loading suspends notifications but never postpones expression evaluation. */
    @Test
    void computesDuringNestedLoading() {
        try (var tbl = new MemTable("Amounts")) {
            define(tbl);
            tbl.beginDataLoad();
            try {
                tbl.beginDataLoad();
                try {
                    checkBaseline(tbl.loadRow(2, 123, 456), 6);
                } finally {
                    tbl.endDataLoad();
                }
                checkBaseline(tbl.loadRow(4, null, null), 3);
            } finally {
                tbl.endDataLoad();
            }
            assertFalse(tbl.hasChanges());
            assertEquals(2, tbl.rowCount());
        }
    }

    //  ● JDBC
    /** An SQLite projection can omit computed fields or return unrelated values under their names. */
    @Test
    void loadsAndProtectsSqliteBaseline() throws SQLException {
        var info = new DbConnectionInfo();
        info.setConnectionString("Database=:memory:");
        var store = new SqlStore(info);
        try (var tbl = new MemTable("Amounts")) {
            define(tbl);
            assertEquals(1, store.selectTo(tbl, "select 3 as X, 'ignore' as Y, 500 as Z, 'first' as Note"));
            var old = tbl.rows().getFirst();
            checkBaseline(old, 4);
            assertEquals("first", old.get("Note"));
            assertThrows(TripousRuntimeException.class, () -> store.selectTo(tbl,
                    "select 4 as X, 1 as Extra union all select 0, 2"));
            assertEquals(List.of(old), tbl.rows());
            assertFalse(tbl.containsColumn("Extra"));
            assertFalse(tbl.isLoadingData());
            checkBaseline(old, 4);
            assertEquals(2, store.selectTo(tbl, "select 4 as X union all select 6"));
            checkBaseline(tbl.rows().getFirst(), 3);
            checkBaseline(tbl.rows().getLast(), 2);
            assertFalse(tbl.hasChanges());
        }
    }
}
