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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises explicitly required columns independently of JDBC metadata. */
class AllowDbNullTest {
    //  ● Fixtures
    /** Defines a required string column without a default. */
    private static DataColumn<String> requiredName() {
        var colName = new DataColumn<>("Name", String.class);
        colName.setAllowDbNull(false);
        return colName;
    }

    //  ● Row inputs
    /** Detached rows may be incomplete until the last opportunity to initialize them. */
    @Test
    void checksOnAttachmentAndAllowsRetry() {
        try (var tbl = new DataTable()) {
            var colName = requiredName();
            tbl.addColumn(colName);
            var row = tbl.newRow("Draft");
            row.set(colName, null);
            var error = assertThrows(NoNullAllowedException.class, () -> tbl.addRow(row));
            assertEquals("Name", error.data().get("column"));
            assertEquals(DataRowState.Detached, row.state());
            assertEquals(0, tbl.rowCount());
            tbl.addTableListener(event -> {
                if (event.kind() == DataTableEvent.Kind.RowAdding) {
                    event.row().set(colName, "Ready");
                }
            });
            tbl.addRow(row);
            assertEquals("Ready", row.get(colName));
        }
    }
    /** Rejected edits do not change another field, row state or the event stream. */
    @Test
    void rejectsSingleAndBulkEditsBeforePublishing() {
        try (var tbl = new DataTable()) {
            var colName = requiredName();
            tbl.addColumn(new DataColumn<>("Code", String.class));
            tbl.addColumn(colName);
            var row = tbl.loadRow("A", "Dana");
            var events = new ArrayList<DataTableEvent.Kind>();
            tbl.addTableListener(event -> events.add(event.kind()));
            assertThrows(NoNullAllowedException.class, () -> row.set(colName, null));
            var changes = new HashMap<String, Object>();
            changes.put("Name", null);
            changes.put("Code", "B");
            assertThrows(NoNullAllowedException.class, () -> row.fromObject(changes));
            assertEquals("A", row.get("Code"));
            assertEquals("Dana", row.get(colName));
            assertFalse(tbl.hasChanges());
            assertTrue(events.isEmpty());
            colName.setAllowDbNull(true);
            row.set(colName, null);
            assertNull(row.get(colName));
        }
    }
    /** Invalid array and map loads preserve the previous baseline and publish no prefix. */
    @Test
    void validatesBaselineInputs() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(requiredName());
            var old = tbl.loadRow("Old");
            assertThrows(NoNullAllowedException.class, () -> tbl.loadRow((Object) null));
            assertThrows(NoNullAllowedException.class, () ->
                    tbl.loadObjectList(List.of(Map.of("Name", "New"), Map.of())));
            assertThrows(NoNullAllowedException.class, () ->
                    tbl.assignRows(List.of(Collections.singletonMap("Name", null))));
            assertEquals(List.of(old), tbl.rows());
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Schema and row versions
    /** Tightening the constraint is atomic even when only a restorable version contains null. */
    @Test
    void checksCurrentOriginalAndDeletedValues() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            assertTrue(colName.allowDbNull());
            tbl.addColumn(colName);
            var row = tbl.loadRow((Object) null);
            assertThrows(NoNullAllowedException.class, () -> colName.setAllowDbNull(false));
            row.set(colName, "Fixed");
            assertThrows(NoNullAllowedException.class, () -> colName.setAllowDbNull(false));
            row.remove();
            assertThrows(NoNullAllowedException.class, () -> colName.setAllowDbNull(false));
            assertTrue(colName.allowDbNull());
            tbl.rejectChanges();
            row.set(colName, "Fixed");
            tbl.acceptChanges();
            colName.setAllowDbNull(false);
            assertFalse(colName.allowDbNull());
        }
    }
    /** A required column added to populated rows needs a usable initial value in both versions. */
    @Test
    void addsRequiredColumnWithDefaultOrLeavesSchemaIntact() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var row = tbl.loadRow(1);
            var deleted = tbl.loadRow(2);
            deleted.remove();
            var colName = requiredName();
            assertThrows(NoNullAllowedException.class, () -> tbl.addColumn(0, colName));
            assertNull(colName.table());
            assertEquals(1, tbl.columnCount());
            colName.setDefaultValue("New");
            tbl.addColumn(0, colName);
            assertEquals("New", row.get(colName));
            assertEquals("New", deleted.getOriginal(colName));
            tbl.rejectChanges();
            assertEquals("New", deleted.get(colName));
        }
    }
    /** Schema and data copies retain the constraint independently of the source. */
    @Test
    void copiesRequiredColumns() {
        try (var tbl = new MemTable("People"); var tblAssigned = new MemTable()) {
            var colName = requiredName();
            tbl.addColumn(colName);
            tbl.loadRow("Dana");
            tblAssigned.assignSchema(tbl);
            try (var tblClone = tbl.clone(); var tblCopy = tbl.copy()) {
                colName.setAllowDbNull(true);
                for (var tblTarget : List.of(tblAssigned, tblClone, tblCopy)) {
                    assertFalse(tblTarget.findColumn("Name").allowDbNull());
                    assertThrows(NoNullAllowedException.class, tblTarget::addNewRow);
                }
                assertEquals(1, tblCopy.rowCount());
                assertEquals("Dana", tblCopy.rows().getFirst().get("Name"));
            }
        }
    }

    //  ● Expressions
    /** Required results are checked after calculation and failed edits leave both inputs and results intact. */
    @Test
    void validatesComputedValuesAndExpressionChanges() {
        try (var tbl = new DataTable()) {
            var colX = new DataColumn<>("X", Integer.class);
            var colY = new DataColumn<>("Y", Integer.class);
            colY.setAllowDbNull(false);
            colY.setExpression("X + 1");
            tbl.addColumn(colX);
            tbl.addColumn(colY);
            assertThrows(NoNullAllowedException.class, tbl::addEmptyRow);
            var row = tbl.addRow(2, null);
            row.acceptChanges();
            assertThrows(NoNullAllowedException.class, () -> row.set(colX, null));
            assertThrows(NoNullAllowedException.class, () -> colY.setExpression(""));
            assertEquals("X + 1", colY.expression());
            assertEquals(2, row.get(colX));
            assertEquals(3, row.get(colY));
            assertFalse(tbl.hasChanges());
        }
    }

    //  ● Deferred constraints
    /** A constraint enabled during loading applies when the outer load ends. */
    @Test
    void enablesConstraintDuringLoad() {
        try (var tbl = new MemTable("People")) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            tbl.beginDataLoad();
            var row = tbl.addNewRow();
            colName.setAllowDbNull(false);
            row.set(colName, "Ready");
            tbl.endDataLoad();
            assertThrows(NoNullAllowedException.class, () -> row.set(colName, null));
        }
    }
    /** Temporary nulls can be corrected before the outermost load finishes. */
    @Test
    void defersNestedLoadAndChecksTheBaseline() {
        try (var tbl = new MemTable("People")) {
            var colName = requiredName();
            tbl.addColumn(colName);
            tbl.beginDataLoad();
            tbl.beginDataLoad();
            var row = tbl.addNewRow();
            tbl.endDataLoad();
            row.set(colName, "Valid");
            tbl.endDataLoad();
            tbl.beginDataLoad();
            var loaded = tbl.loadRow((Object) null);
            loaded.set(colName, "Corrected");
            assertThrows(NoNullAllowedException.class, tbl::endDataLoad);
            assertFalse(tbl.isLoadingData());
            assertFalse(tbl.eventsDisabled());
            loaded.acceptChanges();
            tbl.beginDataLoad();
            tbl.endDataLoad();
        }
    }
    /** Failure on a detail releases the entire loading tree and keeps an outer suspension. */
    @Test
    void releasesTreeAfterRequiredDetailFailure() {
        try (var tblMaster = new MemTable("People"); var tblDetail = new MemTable("Contacts")) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colParent = new DataColumn<>("ParentId", Integer.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblDetail.addColumn(requiredName());
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setEventsDisabled(true);
            try {
                tblMaster.beginDataLoad();
                tblMaster.loadRow(1);
                tblDetail.loadRow(1, null);
                var error = assertThrows(NoNullAllowedException.class, tblMaster::endDataLoad);
                assertEquals("Contacts", error.data().get("table"));
                assertFalse(tblMaster.isLoadingData());
                assertFalse(tblDetail.isLoadingData());
                assertTrue(tblDetail.eventsDisabled());
            } finally {
                tblMaster.setEventsDisabled(false);
            }
            assertFalse(tblDetail.eventsDisabled());
        }
    }
}
