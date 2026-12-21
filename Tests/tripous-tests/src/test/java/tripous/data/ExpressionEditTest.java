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
import tripous.data.DataTableEvent.ColumnChange;
import tripous.data.DataTableEvent.Kind;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises recalculation as part of ordinary edits to attached rows. */
class ExpressionEditTest {
    //  ● Helpers
    /** Adds a named integer column to the fixture. */
    private static DataColumn<Integer> add(DataTable tbl, String name) {
        var col = new DataColumn<>(name, Integer.class);
        tbl.addColumn(col);
        return col;
    }
    /** Checks that the two phases describe the same complete, immutable proposal. */
    private static void checkEvents(List<DataTableEvent> events, List<ColumnChange> changes) {
        assertEquals(List.of(Kind.ColumnChanging, Kind.ColumnChanged), events.stream().map(DataTableEvent::kind).toList());
        for (var event : events) {
            assertNull(event.column());
            assertNull(event.oldValue());
            assertNull(event.newValue());
            assertEquals(changes, event.columnChanges());
            assertThrows(UnsupportedOperationException.class, event.columnChanges()::clear);
        }
    }

    //  ● Single edits
    /** The diamond graph must never divide by a transient zero or expose an intermediate value. */
    @Test
    void publishesOneCoherentEdit() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var colRatio = new DataColumn<>("Ratio", BigDecimal.class);
            tbl.addColumn(colRatio);
            var row = tbl.loadRow(3, 3, 4, null);
            colRatio.setExpression("1.0 / (B - A)");
            colB.setExpression("X+1");
            colA.setExpression("X");
            var events = new ArrayList<DataTableEvent>();
            var refreshes = new ArrayList<Integer>();
            tbl.addChangeListener(() -> refreshes.add(row.get(colB)));
            tbl.addTableListener(event -> {
                events.add(event);
                assertSame(row, event.row());
                int x = event.kind() == Kind.ColumnChanging ? 3 : 4;
                assertEquals(x, row.get(colX));
                assertEquals(x, row.get(colA));
                assertEquals(x + 1, row.get(colB));
                assertEquals(new BigDecimal("1.0"), row.get(colRatio));
                assertEquals(x == 3 ? DataRowState.Unchanged : DataRowState.Modified, row.state());
            });
            row.set(colX, 4);
            row.set("x", 4);
            checkEvents(events, List.of(new ColumnChange(colX, 3, 4), new ColumnChange(colA, 3, 4),
                    new ColumnChange(colB, 4, 5)));
            assertEquals(List.of(5), refreshes);
            assertEquals(4, row.getOriginal(colB));
        }
    }
    /** Preserves single-cell details when the calculated result has not changed. */
    @Test
    void omitsUnchangedResults() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colFlag = add(tbl, "Positive");
            var row = tbl.addRow(1, 0);
            colFlag.setExpression("X>0");
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(events::add);
            row.set(0, 2);
            assertEquals(2, events.size());
            for (var event : events) {
                assertSame(colX, event.column());
                assertEquals(1, event.oldValue());
                assertEquals(2, event.newValue());
                assertEquals(List.of(new ColumnChange(colX, 1, 2)), event.columnChanges());
            }
            assertEquals(DataRowState.Added, row.state());
            assertThrows(ReadOnlyException.class, () -> row.set(colFlag, 1));
        }
    }
    /** Computed null values are propagated and can later be restored from a baseline. */
    @Test
    void handlesNullsAndChangeTracking() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var colZ = add(tbl, "Z");
            var row = tbl.loadRow(3, 0, 0);
            colY.setExpression("X*2");
            colZ.setExpression("ISNULL(Y, -1)");
            row.set("X", null);
            assertNull(row.get(colY));
            assertEquals(-1, row.get(colZ));
            tbl.rejectChanges();
            assertEquals(6, row.get(colZ));
            row.set(colX, 5);
            row.acceptChanges();
            row.set(colX, 7);
            assertEquals(10, row.getOriginal(colZ));
            assertEquals(14, row.get(colZ));
            tbl.rejectChanges();
            assertEquals(10, row.get(colY));
        }
    }

    //  ● Bulk edits
    /** Stages all direct inputs before computing even when an intermediate edit would divide by zero. */
    @Test
    void combinesBulkInputsAndExclusions() {
        try (var tbl = new DataTable()) {
            var colA = add(tbl, "A");
            var colB = add(tbl, "B");
            var colResult = add(tbl, "Result");
            var row = tbl.loadRow(1, 2, 0);
            var source = tbl.loadRow(3, 7, 0);
            colResult.setExpression("12 / (B-A)");
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(events::add);
            row.fromObject(Map.of("a", 2, "B", 5));
            checkEvents(events, List.of(new ColumnChange(colA, 1, 2), new ColumnChange(colB, 2, 5),
                    new ColumnChange(colResult, 12, 4)));
            events.clear();
            assertThrows(ReadOnlyException.class, () -> row.copyFromRow(source));
            assertTrue(events.isEmpty());
            row.copyFromRow(source, Set.of("result"));
            checkEvents(events, List.of(new ColumnChange(colA, 2, 3), new ColumnChange(colB, 5, 7),
                    new ColumnChange(colResult, 4, 3)));
            assertEquals(12, row.getOriginal(colResult));
        }
    }
    /** Initialization remains silent on a detached row. */
    @Test
    void defersDetachedCalculations() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            colY.setExpression("10 / X");
            var row = tbl.newRow();
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(events::add);
            row.set(colX, 0);
            row.fromObject(Map.of("X", 2, "Y", 9));
            assertEquals(9, row.get(colY));
            assertEquals(DataRowState.Detached, row.state());
            assertTrue(events.isEmpty());
        }
    }

    //  ● Failure handling
    /** Calculation or constraint failure sends no events and leaves both versions intact. */
    @Test
    void rejectsFailedProposalsBeforeNotification() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var colZ = add(tbl, "Z");
            var colLabel = new DataColumn<>("Label", String.class);
            colLabel.setMaxLength(2);
            tbl.addColumn(colLabel);
            var row = tbl.loadRow(2, 0, 0, null);
            colY.setExpression("X-1");
            colZ.setExpression("10/Y");
            colLabel.setExpression("'X' + X");
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(events::add);
            assertThrows(TripousRuntimeException.class, () -> row.set(colX, 1));
            assertThrows(TripousRuntimeException.class, () -> row.fromObject(Map.of("X", 1)));
            assertThrows(IllegalArgumentException.class, () -> row.set(colX, 12));
            assertTrue(events.isEmpty());
            assertEquals(Map.of("X", 2, "Y", 1, "Z", 10, "Label", "X2"), row.toObject());
            assertEquals(10, row.getOriginal(colZ));
            assertEquals(DataRowState.Unchanged, row.state());
        }
    }
    /** Listeners may veto an edit or make an input read-only before publication. */
    @Test
    void respectsChangingListeners() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var row = tbl.loadRow(1, 0);
            colY.setExpression("X+1");
            var events = new ArrayList<DataTableEvent>();
            tbl.addTableListener(event -> {
                events.add(event);
                if (events.size() == 1) {
                    throw new IllegalArgumentException("Veto");
                }
                colX.setReadOnly(true);
            });
            assertThrows(IllegalArgumentException.class, () -> row.set(colX, 3));
            assertThrows(ReadOnlyException.class, () -> row.fromObject(Map.of("X", 4)));
            assertEquals(List.of(Kind.ColumnChanging, Kind.ColumnChanging),
                    events.stream().map(DataTableEvent::kind).toList());
            assertEquals(1, row.get(colX));
            assertEquals(2, row.get(colY));
            assertEquals(DataRowState.Unchanged, row.state());
        }
    }
    /** A listener may claim a proposed unique value for another row. */
    @Test
    void rechecksUniqueConstraintsAfterChanging() {
        try (var tbl = new DataTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            colId.setUnique(true);
            tbl.addColumn(colId);
            var colY = add(tbl, "Y");
            var first = tbl.loadRow(1, 0);
            var second = tbl.loadRow(2, 0);
            colY.setExpression("Id*2");
            tbl.addTableListener(event -> {
                if (event.kind() == Kind.ColumnChanging && event.row() == first) {
                    second.set(colId, 3);
                }
            });
            assertThrows(IllegalArgumentException.class, () -> first.set(colId, 3));
            assertEquals(1, first.get(colId));
            assertEquals(2, first.get(colY));
            assertEquals(DataRowState.Unchanged, first.state());
            assertEquals(6, second.get(colY));
        }
    }
    /** Equal old results do not make a proposal valid after a listener replaces a formula. */
    @Test
    void rejectsStaleCalculationPlan() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var row = tbl.loadRow(0, 0);
            colY.setExpression("X*2");
            tbl.addTableListener(event -> {
                if (event.kind() == Kind.ColumnChanging) {
                    colY.setExpression("X*3");
                }
            });
            assertThrows(ConcurrentModificationException.class, () -> row.set(colX, 5));
            assertEquals(0, row.get(colX));
            assertEquals(0, row.get(colY));
            assertEquals(DataRowState.Unchanged, row.state());
            row.set(colX, 5);
            assertEquals(15, row.get(colY));
        }
    }
    /** A nested edit survives rejection of the stale outer proposal. */
    @Test
    void preservesNestedEdits() {
        try (var tbl = new DataTable()) {
            var colX = add(tbl, "X");
            var colY = add(tbl, "Y");
            var colSum = add(tbl, "Total");
            var row = tbl.loadRow(1, 2, 0);
            colSum.setExpression("X+Y");
            tbl.addTableListener(event -> {
                if (event.kind() == Kind.ColumnChanging && event.columnChanges().getFirst().column() == colX) {
                    row.set(colY, 8);
                }
            });
            assertThrows(ConcurrentModificationException.class, () -> row.set(colX, 5));
            assertEquals(1, row.get(colX));
            assertEquals(8, row.get(colY));
            assertEquals(9, row.get(colSum));
        }
    }
}
