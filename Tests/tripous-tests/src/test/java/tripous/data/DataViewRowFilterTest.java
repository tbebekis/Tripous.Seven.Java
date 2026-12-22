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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Covers persistent expressions, selection, notifications and schema lifetimes. */
class DataViewRowFilterTest {
    //  ● Filtering and selection
    /** Preserves exact input, treats blank strings as unrestricted, and ignores repeated assignments. */
    @Test
    void preservesTextAndAvoidsDuplicateNotifications() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var first = tbl.loadRow(1);
            var second = tbl.loadRow(2);
            var ds = tbl.defaultView();
            var filters = new ArrayList<String>();
            ds.addFilterListener(() -> filters.add(ds.rowFilter()));
            assertEquals("", ds.rowFilter());
            ds.setRowFilter(null);
            ds.setRowFilter(" Id > 1 ");
            ds.setRowFilter(" Id > 1 ");
            assertEquals(List.of(second), ds.rows());
            ds.setRowFilter(" id > 1 ");
            ds.setRowFilter("  ");
            assertEquals(List.of(first, second), ds.rows());
            ds.setRowFilter(null);
            ds.setRowFilter("");
            assertEquals(List.of(" Id > 1 ", " id > 1 ", "  ", ""), filters);
            assertEquals("", ds.rowFilter());
        }
    }
    /** Sort order decides the fallback, while a visible selection survives a filter change. */
    @Test
    void retainsOrReplacesSelectionInDisplayOrder() {
        try (var tbl = new MemTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            var first = tbl.loadRow(1);
            var second = tbl.loadRow(2);
            var third = tbl.loadRow(3);
            var ds = tbl.dataView();
            ds.sort(Comparator.comparing((DataRow row) -> row.get(colId)).reversed());
            ds.select(second);
            ds.setRowFilter("Id >= 2");
            assertSame(second, ds.current());
            ds.setRowFilter("Id <> 2");
            assertSame(third, tbl.currentRow());
            assertEquals(List.of(third, first), ds.rows());
            ds.setRowFilter("Id > 3");
            assertNull(tbl.currentRow());
            ds.setRowFilter("");
            assertSame(third, tbl.currentRow());
            assertEquals(List.of(first, second, third), tbl.defaultView().rows());
        }
    }
    /** Rejects an invalid proposal before publishing any partial rows or selection changes. */
    @Test
    void leavesPreviousExpressionActiveOnFailure() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            var row = tbl.loadRow(1, "Alice");
            tbl.loadRow(0, "Bob");
            var ds = tbl.defaultView();
            ds.setRowFilter("Id > 0");
            var previous = ds.rows();
            var events = new AtomicInteger();
            ds.addFilterListener(events::incrementAndGet);
            ds.addChangeListener(events::incrementAndGet);
            ds.addPositionListener(args -> events.incrementAndGet());
            for (String text : List.of("Id >", "Missing = 1", "Name LIKE 'a%b'", "1 / Id > 0")) {
                assertThrows(TripousRuntimeException.class, () -> ds.setRowFilter(text), text);
                assertEquals("Id > 0", ds.rowFilter());
                assertSame(previous, ds.rows());
                assertSame(row, ds.current());
                assertEquals(0, events.get());
            }
            row.set("Id", -1);
            assertTrue(ds.rows().isEmpty());
        }
    }
    /** A veto leaves the former selection intact and a posted edit must be reevaluated before publication. */
    @Test
    void handlesVetoAndEditsDuringPositionChange() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var first = tbl.loadRow(1);
            var second = tbl.loadRow(2);
            var ds = tbl.defaultView();
            ds.setRowFilter("Id > 0");
            var events = new AtomicInteger();
            ds.addFilterListener(events::incrementAndGet);
            Predicate<DataView.PositionChangedArgs> veto = args -> false;
            ds.addPositionChangingListener(veto);
            ds.setRowFilter("Id = 2");
            assertSame(first, ds.current());
            assertEquals("Id > 0", ds.rowFilter());
            assertEquals(0, events.get());
            ds.removePositionChangingListener(veto);
            ds.addPositionChangingListener(args -> {
                assertSame(second, args.row());
                second.set("Id", 0);
                return true;
            });
            assertThrows(TripousRuntimeException.class, () -> ds.setRowFilter("10 / Id < 8"));
            assertEquals("Id > 0", ds.rowFilter());
            assertEquals(List.of(first), ds.rows());
            assertSame(first, ds.current());
            assertEquals(0, events.get());
        }
    }
    /** Multiple work-view assignments publish the final expression once after the outer batch. */
    @Test
    void coalescesWorkViewNotifications() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.loadRow(1);
            var second = tbl.loadRow(2);
            var ds = tbl.dataView();
            var filters = new ArrayList<String>();
            ds.addFilterListener(() -> filters.add(ds.rowFilter()));
            tbl.beginBatch();
            tbl.beginBatch();
            ds.setRowFilter("FALSE");
            ds.setRowFilter("Id = 2");
            assertSame(second, ds.current());
            tbl.endBatch();
            assertTrue(filters.isEmpty());
            tbl.endBatch();
            assertEquals(List.of("Id = 2"), filters);
        }
    }

    //  ● Schema management
    /** An independent view protects even references in an unreachable branch until it closes. */
    @Test
    void protectsColumnsAcrossAllOpenViews() {
        try (var tbl = new DataTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colTotal = new DataColumn<>("Total", Integer.class);
            tbl.addColumn(colId);
            tbl.addColumn(colTotal);
            colTotal.setExpression("Id * 2");
            var ds = tbl.createDataView();
            ds.setRowFilter("TRUE OR Total > 4");
            assertThrows(IllegalStateException.class, () -> tbl.removeColumn(colTotal));
            assertEquals(6, tbl.loadRow(3, null).get(colTotal));
            ds.close();
            assertThrows(IllegalStateException.class, ds::rowFilter);
            assertThrows(IllegalStateException.class, () -> ds.setRowFilter("TRUE"));
            assertTrue(tbl.removeColumn(colTotal));
            tbl.defaultView().setRowFilter("Id > 1");
            assertThrows(IllegalStateException.class, () -> tbl.removeColumn("id"));
            tbl.defaultView().setRowFilter(null);
            assertTrue(tbl.removeColumn("Id"));
        }
    }
    /** Clearing data preserves the filter while replacing the schema clears every binding. */
    @Test
    void resetsOnlyOnSchemaReplacement() {
        try (var tbl = new MemTable(); var tblOther = new DataTable(); var ds = tbl.createDataView()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.loadRow(1);
            var work = tbl.dataView();
            work.setRowFilter("Id = 1");
            ds.setRowFilter("Id = 2");
            tbl.clearRows();
            var second = tbl.loadRow(2);
            assertTrue(work.rows().isEmpty());
            assertEquals(List.of(second), ds.rows());
            tblOther.addColumn(new DataColumn<>("Name", String.class));
            tblOther.loadRow("Ada");
            tbl.assign(tblOther);
            for (var view : List.of(work, ds)) {
                assertEquals("", view.rowFilter());
                assertEquals(1, view.count());
                view.setRowFilter("Name = 'Ada'");
            }
            tbl.clear();
            assertEquals("", work.rowFilter());
            assertEquals("", ds.rowFilter());
            ds.setRowFilter("FALSE");
            tbl.clear();
            assertEquals("", ds.rowFilter());
        }
    }

    //  ● Literal search
    /** Escaping is single-pass and neither quotes nor expression fragments change the condition. */
    @Test
    void escapesLiteralLikeValues() {
        assertEquals("", DataView.escapeLikeValue(null));
        assertEquals("O''Brien[%][*][[][]]_", DataView.escapeLikeValue("O'Brien%*[]_"));
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Name", String.class));
            var ds = tbl.defaultView();
            for (String value : List.of("'", "%", "*", "[", "]", "[]", "O'Brien%*[]_", "' OR TRUE OR '")) {
                tbl.clearRows();
                tbl.addRow("unrelated");
                var match = tbl.addRow("prefix" + value + "suffix");
                ds.setRowFilter("Name LIKE '%" + DataView.escapeLikeValue(value) + "%'");
                assertEquals(List.of(match), ds.rows(), value);
            }
        }
    }
}
