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

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies one-time selection on tables and views without changing their state. */
class SelectRowsTest {
    //  ● Source and order
    /** Selection reads current values in source order and ignores deleted rows. */
    @Test
    void distinguishesTableAndViewOrder() {
        try (var tbl = new DataTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            tbl.addColumn(colId);
            var first = tbl.loadRow(30);
            var edited = tbl.loadRow(10);
            tbl.loadRow(77).remove();
            var hidden = tbl.loadRow(40);
            var last = tbl.loadRow(20);
            edited.set(colId, 15);
            var added = tbl.addRow(25);
            var ds = tbl.defaultView();
            ds.setRowFilter("Id <> 40");
            ds.sort(Comparator.comparing((DataRow row) -> row.get(colId)).reversed());
            ds.select(edited);
            var visible = ds.rows();
            tbl.addChangeListener(() -> fail("Table changed"));
            tbl.addTableListener(event -> fail("Table event"));
            ds.addChangeListener(() -> fail("View changed"));
            ds.addFilterListener(() -> fail("Filter changed"));
            ds.addSortListener(() -> fail("Sort changed"));
            ds.addPositionListener(args -> fail("Position changed"));
            ds.addPositionChangingListener(args -> fail("Position changing"));
            Predicate<DataRow> predicate = row -> row.get(colId) >= 20;
            assertEquals(List.of(first, hidden, last, added), tbl.selectRows(predicate));
            assertEquals(tbl.selectRows(predicate), tbl.selectRows("id >= 20"));
            assertEquals(List.of(first, added, last), ds.selectRows(predicate));
            assertEquals(ds.selectRows(predicate), ds.selectRows("Id >= 20"));
            assertEquals(List.of(edited), tbl.selectRows("Id IN (10,15)"));
            assertTrue(ds.selectRows("Id = 40").isEmpty());
            assertEquals(List.of(hidden), tbl.selectRows("Id", 40));
            assertSame(edited, ds.current());
            assertEquals(3, ds.position());
            assertSame(visible, ds.rows());
            assertEquals(DataRowState.Modified, edited.state());
            assertEquals(DataRowState.Added, added.state());
        }
    }
    /** The result freezes membership and order but keeps references to editable rows. */
    @Test
    void returnsUnmodifiableSnapshots() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var first = tbl.loadRow(1);
            var ds = tbl.defaultView();
            var results = List.of(tbl.selectRows("Id = 1"), ds.selectRows("Id = 1"),
                    tbl.selectRows(row -> true), ds.selectRows(row -> true),
                    tbl.selectRows(""), ds.selectRows((String) null));
            first.set("Id", 2);
            tbl.addRow(1);
            ds.setRowFilter("Id <> 2");
            for (var result : results) {
                assertThrows(UnsupportedOperationException.class, result::clear);
                assertEquals(1, result.size());
                assertSame(first, result.getFirst());
                assertEquals(2, result.getFirst().get("Id"));
            }
        }
    }
    /** A view applies the current master and user filter before either one-time condition. */
    @Test
    void respectsDetailVisibility() {
        try (var tblMaster = new MemTable(); var tblDetail = new MemTable()) {
            var colId = new DataColumn<>("Id", Integer.class);
            var colParent = new DataColumn<>("ParentId", Integer.class);
            tblMaster.addColumn(colId);
            tblDetail.addColumn(colParent);
            tblDetail.addColumn(new DataColumn<>("Name", String.class));
            var a = tblMaster.loadRow(1);
            var b = tblMaster.loadRow(2);
            var visible = tblDetail.loadRow(1, "Alpha");
            var hidden = tblDetail.loadRow(1, "Amber");
            var other = tblDetail.loadRow(2, "Ada");
            tblMaster.details().add(tblDetail, colId, colParent);
            tblMaster.setDetailsActive(true);
            tblMaster.setCurrentRow(a);
            var ds = tblDetail.dataView();
            tblDetail.setUserRowFilter("Name <> 'Amber'");
            var visited = new ArrayList<DataRow>();
            assertEquals(List.of(visible), ds.selectRows(visited::add));
            assertEquals(List.of(visible), visited);
            assertEquals(List.of(visible), ds.selectRows("Name LIKE 'A%'"));
            assertEquals(List.of(visible, hidden, other), tblDetail.selectRows("Name LIKE 'A%'"));
            assertEquals(List.of(visible, hidden), tblDetail.getChildRows(a));
            assertSame(a, tblMaster.currentRow());
            assertSame(visible, tblDetail.currentRow());
            tblMaster.setCurrentRow(b);
            assertEquals(List.of(other), ds.selectRows("Name LIKE 'A%'"));
            assertTrue(ds.selectRows(row -> row == visible).isEmpty());
        }
    }

    //  ● Expressions
    /** Direct integer conditions retain the Tripous nonzero convention and exclude unknown. */
    @Test
    void acceptsIntegralConditions() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Flag", Integer.class));
            tbl.addColumn(new DataColumn<>("LongFlag", Long.class));
            var negative = tbl.loadRow(-1, Long.MIN_VALUE);
            tbl.loadRow(0, 0L);
            var positive = tbl.loadRow(2, 2L);
            var missing = tbl.loadRow(null, null);
            var ds = tbl.defaultView();
            for (var expression : List.of("Flag", "LongFlag", "Flag <> 0", "Flag IS NOT NULL AND Flag <> 0")) {
                assertEquals(List.of(negative, positive), tbl.selectRows(expression));
                assertEquals(List.of(negative, positive), ds.selectRows(expression));
            }
            assertEquals(List.of(missing), ds.selectRows("Flag IS NULL"));
            assertTrue(tbl.selectRows("NULL").isEmpty());
            assertTrue(ds.selectRows("FALSE").isEmpty());
            assertEquals(tbl.rows(), tbl.selectRows("-2"));
        }
    }
    /** Uses current computed results, date literals and table comparison settings. */
    @Test
    void sharesExpressionSemantics() {
        try (var tbl = new MemTable()) {
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.addColumn(new DataColumn<>("Day", LocalDate.class));
            tbl.addColumn(new DataColumn<>("X", Integer.class));
            var colTotal = new DataColumn<>("Total", Integer.class);
            colTotal.setExpression("X * 2");
            tbl.addColumn(colTotal);
            var row = tbl.loadRow("Istanbul", LocalDate.of(2026, 12, 22), 5, null);
            String filter = "Name LIKE 'i%' AND Total BETWEEN 10 AND 20 AND Day IN (#2026-12-22#)";
            var ds = tbl.dataView();
            assertEquals(List.of(row), ds.selectRows(filter));
            tbl.setCaseSensitive(true);
            assertTrue(tbl.selectRows(filter).isEmpty());
            tbl.setCaseSensitive(false);
            tbl.setLocale(Locale.forLanguageTag("tr-TR"));
            assertTrue(ds.selectRows(filter).isEmpty());
            row.set("Name", "İstanbul");
            assertEquals(List.of(row), tbl.selectRows(filter));
            row.set("X", 11);
            assertTrue(ds.selectRows(filter).isEmpty());
            tbl.rejectChanges();
            assertEquals(List.of(row), ds.selectRows("Total = 10"));
        }
    }

    //  ● Validation
    /** Blank expressions include the complete source and null predicates are invalid. */
    @Test
    void handlesMissingConditions() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var first = tbl.loadRow(1);
            tbl.loadRow(2);
            var ds = tbl.defaultView();
            ds.setRowFilter("Id = 1");
            for (String expression : new String[]{null, "", " \t\n "}) {
                assertEquals(tbl.rows(), tbl.selectRows(expression));
                assertEquals(List.of(first), ds.selectRows(expression));
            }
            Predicate<DataRow> missing = null;
            assertThrows(NullPointerException.class, () -> tbl.selectRows(missing));
            assertThrows(NullPointerException.class, () -> ds.selectRows(missing));
        }
    }
    /** Validates syntax and all referenced columns before visiting any row. */
    @Test
    void validatesEmptySourcesAndClosedViews() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            var ds = tbl.createDataView();
            assertTrue(tbl.selectRows("Id > 1").isEmpty());
            assertTrue(ds.selectRows(row -> fail()).isEmpty());
            for (String text : List.of("Id >", "TRUE OR Missing = 1", "Id IN (Id)", "Id = #2026-02-29#")) {
                assertThrows(TripousRuntimeException.class, () -> tbl.selectRows(text));
                assertThrows(TripousRuntimeException.class, () -> ds.selectRows(text));
            }
            ds.setRowFilter("FALSE");
            tbl.loadRow(0);
            assertTrue(ds.selectRows("1 / Id > 0").isEmpty());
            assertThrows(TripousRuntimeException.class, () -> ds.selectRows("Missing = 1"));
            ds.close();
            assertThrows(IllegalStateException.class, () -> ds.selectRows(""));
            assertThrows(IllegalStateException.class, () -> ds.selectRows(row -> true));
        }
    }
    /** Neither expression errors nor predicate failures change the current selection. */
    @Test
    void propagatesFailuresWithoutPublishingChanges() {
        try (var tbl = new DataTable()) {
            tbl.addColumn(new DataColumn<>("Id", Integer.class));
            tbl.loadRow(1);
            var current = tbl.loadRow(0);
            var ds = tbl.defaultView();
            ds.select(current);
            ds.addChangeListener(() -> fail("View changed"));
            var error = new IllegalArgumentException("Application predicate");
            Predicate<DataRow> broken = row -> { throw error; };
            assertSame(error, assertThrows(IllegalArgumentException.class, () -> ds.selectRows(broken)));
            assertSame(error, assertThrows(IllegalArgumentException.class, () -> tbl.selectRows(broken)));
            for (String expression : List.of("1 / Id > 0", "'text'", "1.5")) {
                assertThrows(TripousRuntimeException.class, () -> tbl.selectRows(expression));
                assertThrows(TripousRuntimeException.class, () -> ds.selectRows(expression));
            }
            assertSame(current, ds.current());
            assertEquals(tbl.rows(), ds.rows());
        }
    }
}
