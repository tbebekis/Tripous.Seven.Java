/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.DataTable;
import tripous.data.DataTableEvent;
import tripous.data.DataTableEvent.ColumnChange;
import tripous.data.DataTableEvent.Kind;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    //  ● Row lookup and column removal
    /** Resolves all column selectors while keeping typed lookup results. */
    @Test
    void searchesRowsAndLooksUpValuesByNamePositionAndReference() {
        var tbl = new DataTable();
        var colId = new DataColumn<>("Id", Long.class);
        var colName = new DataColumn<>("Name", String.class);
        var otherName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colId);
        tbl.addColumn(colName);
        var first = tbl.loadRow(1L, "Dana");
        var second = tbl.loadRow(2L, "Dana");
        var third = tbl.loadRow(3L, null);
        assertSame(first, tbl.findRow("NAME", "Dana"));
        assertSame(first, tbl.findRow(1, "Dana"));
        assertSame(first, tbl.findRow(colName, "Dana"));
        assertEquals(List.of(first, second), tbl.selectRows("NAME", "Dana"));
        assertEquals(List.of(first, second), tbl.selectRows(1, "Dana"));
        assertEquals(List.of(first, second), tbl.selectRows(colName, "Dana"));
        String name = tbl.lookup(colId, 2L, colName);
        assertEquals("Dana", name);
        assertEquals("Dana", tbl.lookup(0, 2L, "NAME"));
        assertEquals("Dana", tbl.lookup("ID", 2L, 1));
        assertNull(tbl.lookup(colId, 2L, otherName));
        assertNull(tbl.findRow(-1, "Dana"));
        assertTrue(tbl.selectRows(otherName, "Dana").isEmpty());
        assertTrue(third.isNull("NAME"));
        assertTrue(third.isNull(1));
        assertTrue(third.isNull(colName));
        second.set(colName, " ");
        assertTrue(second.isNullOrEmpty("NAME"));
        assertTrue(second.isNullOrEmpty(1));
        assertTrue(second.isNullOrEmpty(colName));
        assertFalse(second.isNull(colName));
    }
    /** Resolves removal by reference and position and leaves invalid selectors alone. */
    @Test
    void removesColumnsByPositionAndReference() {
        var tbl = new DataTable();
        var colId = new DataColumn<>("Id", Long.class);
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colId);
        tbl.addColumn(colName);
        var row = tbl.loadRow(1L, "Dana");
        assertFalse(tbl.removeColumn(new DataColumn<>("Name", String.class)));
        assertFalse(tbl.removeColumn(2));
        assertTrue(tbl.removeColumn(colId));
        assertEquals("Dana", row.get(0));
        assertTrue(tbl.removeColumn(0));
        assertTrue(tbl.columns().isEmpty());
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

    //  ● Table events
    /** Creates and attaches rows in order and lets listeners initialize a detached row. */
    @Test
    void publishesCreationAndInsertionInOrder() {
        var tbl = new DataTable();
        var colName = new DataColumn<>("Name", String.class);
        colName.setDefaultValue("Default");
        tbl.addColumn(colName);
        var events = new ArrayList<Kind>();
        tbl.addTableListener(event -> {
            events.add(event.kind());
            switch (event.kind()) {
                case RowCreated -> {
                    assertEquals(DataRowState.Detached, event.row().state());
                    assertFalse(tbl.rows().contains(event.row()));
                    if ("Default".equals(event.row().get(colName))) {
                        event.row().set(colName, "Initialized");
                    }
                }
                case RowAdding -> {
                    assertEquals(DataRowState.Detached, event.row().state());
                    assertFalse(tbl.rows().contains(event.row()));
                }
                case RowAdded -> {
                    assertEquals(DataRowState.Added, event.row().state());
                    assertTrue(tbl.rows().contains(event.row()));
                }
                default -> throw new AssertionError(event.kind());
            }
        });

        assertEquals("Initialized", tbl.addRow().get(colName));
        assertEquals(List.of(Kind.RowCreated, Kind.RowAdding, Kind.RowAdded), events);
        events.clear();
        try (var DS = tbl.CreateDataView()) {
            var values = new ArrayList<String>();
            DS.addDataListener(event -> {
                if (event.kind() == Kind.RowCreated) {
                    values.add(event.row().get(colName));
                }
            });
            assertEquals("From source", DS.addRow(Map.of("Name", "From source")).get(colName));
            assertEquals(List.of("From source"), values);
        }
        assertEquals(List.of(Kind.RowCreated, Kind.RowAdding, Kind.RowAdded), events);
        var detached = tbl.newRow("Explicit");
        events.clear();
        assertSame(detached, tbl.addRow(detached));
        assertEquals(List.of(Kind.RowAdding, Kind.RowAdded), events);
        events.clear();
        assertEquals("Positional", tbl.addRow("Positional").get(colName));
        assertEquals(List.of(Kind.RowCreated, Kind.RowAdding, Kind.RowAdded), events);
    }
    /** Observes table state before and after updates, removal, and a bulk row clear. */
    @Test
    void observesBeforeAndAfterChanges() {
        var tbl = new DataTable();
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colName);
        var first = tbl.loadRow("Before");
        var second = tbl.loadRow("Second");
        var events = new ArrayList<Kind>();
        tbl.addTableListener(event -> {
            events.add(event.kind());
            switch (event.kind()) {
                case NameChanging -> assertEquals("", tbl.name());
                case NameChanged -> assertEquals("Customers", tbl.name());
                case RowModifying -> {
                    assertSame(colName, event.column());
                    assertEquals("Before", event.oldValue());
                    assertEquals("After", event.newValue());
                    assertEquals("Before", first.get(colName));
                    assertEquals(DataRowState.Unchanged, first.state());
                }
                case RowModified -> {
                    assertEquals("After", first.get(colName));
                    assertEquals(DataRowState.Modified, first.state());
                }
                case RowRemoving -> assertTrue(tbl.rows().contains(first));
                case RowRemoved -> assertFalse(tbl.rows().contains(first));
                case RowsClearing -> assertEquals(List.of(second), tbl.rows());
                case RowsCleared -> assertTrue(tbl.rows().isEmpty());
                default -> throw new AssertionError(event.kind());
            }
        });

        tbl.setName("Customers");
        first.set(colName, "After");
        tbl.deleteRow(first);
        tbl.clearRows();
        assertEquals(List.of(Kind.NameChanging, Kind.NameChanged, Kind.RowModifying, Kind.RowModified,
                Kind.RowRemoving, Kind.RowRemoved, Kind.RowsClearing, Kind.RowsCleared), events);
        assertEquals(List.of(first, second), tbl.deletedRows());
    }
    /** Publishes one event per phase, with the same full list of changed fields. */
    @Test
    void publishesBulkEditDetailsAfterValidatingAllFields() {
        var tbl = new DataTable();
        var colId = new DataColumn<>("Id", Long.class);
        colId.setUnique(true);
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colId);
        tbl.addColumn(colName);
        var row = tbl.loadRow(1L, "Dana");
        tbl.loadRow(2L, "Alex");
        var events = new ArrayList<DataTableEvent>();
        var refreshes = new ArrayList<String>();
        tbl.addChangeListener(() -> refreshes.add(row.get(colName)));
        tbl.addTableListener(event -> {
            events.add(event);
            assertSame(row, event.row());
            if (event.kind() == Kind.RowModifying) {
                assertEquals(1L, row.get(colId));
                assertEquals("Dana", row.get(colName));
                assertEquals(DataRowState.Unchanged, row.state());
            } else {
                assertEquals(3L, row.get(colId));
                assertEquals("Kate", row.get(colName));
                assertEquals(DataRowState.Modified, row.state());
            }
        });

        assertThrows(IllegalArgumentException.class, () -> row.fromObject(Map.of("ID", 2L, "Name", "Kate")));
        assertTrue(events.isEmpty());
        assertTrue(refreshes.isEmpty());
        assertEquals("Dana", row.get(colName));

        row.fromObject(Map.of("ID", 3L, "Name", "Kate"));
        row.fromObject(Map.of("ID", 3L, "Name", "Kate"));
        assertEquals(List.of("Kate"), refreshes);
        assertEquals(List.of(Kind.RowModifying, Kind.RowModified), events.stream().map(DataTableEvent::kind).toList());
        var expected = List.of(new ColumnChange(colId, 1L, 3L), new ColumnChange(colName, "Dana", "Kate"));
        assertEquals(expected, events.getFirst().columnChanges());
        assertEquals(expected, events.getLast().columnChanges());
        assertThrows(UnsupportedOperationException.class, () -> events.getLast().columnChanges().clear());
    }
    /** Defers detailed notifications until a batch completes. */
    @Test
    void coalescesLifecycleNotificationsInABatch() {
        var tbl = new DataTable();
        var colName = new DataColumn<>("Name", String.class);
        tbl.addColumn(colName);
        var events = new ArrayList<Kind>();
        tbl.addTableListener(event -> events.add(event.kind()));
        tbl.beginBatch();
        tbl.setName("Customers");
        tbl.addRow("Dana").set(colName, "Updated");
        tbl.clearRows();
        assertTrue(events.isEmpty());
        tbl.endBatch();
        assertEquals(List.of(Kind.BatchModified), events);
    }

    //  ● Data views
    /** Independent views share data while keeping separate current rows, filters, and sort orders. */
    @Test
    void createsIndependentViewsAlongsideTheDefaultView() {
        try (var tbl = new DataTable(); var independent = tbl.CreateDataView()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var first = tbl.loadRow("Alex");
            var second = tbl.loadRow("Dana");
            var defaultView = tbl.DefaultView();
            assertSame(defaultView, tbl.DefaultView());
            assertSame(tbl, independent.table());

            independent.select(second);
            independent.sort(Comparator.comparing(row -> row.get(colName), Comparator.reverseOrder()));
            assertEquals(List.of(second, first), independent.rows());
            assertSame(second, independent.current());
            assertEquals(0, independent.position());
            assertEquals(List.of(first, second), defaultView.rows());
            assertSame(first, defaultView.current());

            independent.filter(row -> row == second);
            second.set(colName, "Updated");
            assertEquals(List.of(second), independent.rows());
            assertEquals("Updated", defaultView.rows().getLast().get(colName));
        }
    }
    /** Navigates by positions in the sorted and filtered view. */
    @Test
    void navigatesByVisiblePosition() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var first = tbl.loadRow("Alex");
            var second = tbl.loadRow("Dana");
            tbl.loadRow("Maria");
            var view = tbl.DefaultView();
            view.filter(row -> !"Maria".equals(row.get(colName)));
            view.sort(Comparator.comparing(row -> row.get(colName), Comparator.reverseOrder()));

            view.moveTo(0);
            assertSame(second, view.current());
            assertFalse(view.canFirst());
            assertFalse(view.canPrevious());
            assertTrue(view.canNext());
            assertTrue(view.canLast());
            view.moveTo(1);
            assertSame(first, view.current());
            assertTrue(view.canFirst());
            assertTrue(view.canPrevious());
            assertFalse(view.canNext());
            assertFalse(view.canLast());
            assertFalse(view.canMoveTo(2));
            view.moveTo(2);
            view.moveTo(-1);
            assertSame(first, view.current());

            view.select(null);
            assertTrue(view.canNext());
            view.next();
            assertSame(second, view.current());
            view.filter(row -> false);
            assertFalse(view.canMoveTo(0));
            assertFalse(view.canFirst());
            assertFalse(view.canPrevious());
            assertFalse(view.canNext());
            assertFalse(view.canLast());
            assertEquals(-1, view.position());
        }
    }
    /** Publishes specific view notifications after rebuilding the visible rows. */
    @Test
    void reportsExplicitSortAndFilterOperations() {
        try (var tbl = new DataTable()) {
            var colName = new DataColumn<>("Name", String.class);
            tbl.addColumn(colName);
            var first = tbl.loadRow("Dana");
            var second = tbl.loadRow("Alex");
            var view = tbl.DefaultView();
            var sorts = new ArrayList<List<DataRow>>();
            var filters = new ArrayList<List<DataRow>>();
            Runnable sorted = () -> sorts.add(List.copyOf(view.rows()));
            Runnable filtered = () -> filters.add(List.copyOf(view.rows()));
            view.addSortListener(sorted);
            view.addFilterListener(filtered);

            view.sort(Comparator.comparing(row -> row.get(colName)));
            view.filter(row -> row == first);
            view.filter(null);
            view.sort(null);
            view.next();
            second.set(colName, "Kate");
            assertEquals(List.of(List.of(second, first), List.of(first, second)), sorts);
            assertEquals(List.of(List.of(first), List.of(second, first)), filters);

            view.removeSortListener(sorted);
            view.removeFilterListener(filtered);
            view.sort(null);
            view.filter(null);
            assertEquals(2, sorts.size());
            assertEquals(2, filters.size());
        }
    }
    /** Closing the table invalidates both kinds of view. */
    @Test
    void closesEveryView() {
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.loadRow("Alex");
        var defaultView = tbl.DefaultView();
        try (var independent = tbl.CreateDataView()) {
            tbl.close();
            tbl.close();
            assertThrows(IllegalStateException.class, tbl::DefaultView);
            assertThrows(IllegalStateException.class, tbl::CreateDataView);
            assertThrows(IllegalStateException.class, defaultView::current);
            assertThrows(IllegalStateException.class, independent::rows);
            assertThrows(IllegalStateException.class, independent::first);
            assertThrows(IllegalStateException.class, () -> independent.addRow(Map.of("Name", "Dana")));
        }
    }
    /** Closing a master empties its live detail and publishes the new position. */
    @Test
    void refreshesDetailsImmediatelyWhenTheirMasterCloses() {
        try (var tblCustomers = new DataTable(); var tblContacts = new DataTable()) {
            var colId = new DataColumn<>("Id", Long.class);
            var colCustomerId = new DataColumn<>("CustomerId", Long.class);
            tblCustomers.addColumn(colId);
            tblContacts.addColumn(colCustomerId);
            tblCustomers.loadRow(1L);
            var contact = tblContacts.loadRow(1L);

            var dsCustomers = tblCustomers.DefaultView();
            var dsContacts = tblContacts.DefaultView();
            dsContacts.setMasterSource(dsCustomers, colId, colCustomerId);
            var positions = new ArrayList<Integer>();
            dsContacts.addChangeListener(() -> assertTrue(dsContacts.rows().isEmpty()));
            dsContacts.addPositionListener(event -> positions.add(event.position()));

            tblCustomers.close();

            assertTrue(dsContacts.rows().isEmpty());
            assertEquals(-1, dsContacts.position());
            assertEquals(List.of(-1), positions);
            assertEquals(List.of(contact), tblContacts.rows());
            assertThrows(IllegalStateException.class, () -> dsContacts.addRow(Map.of()));
        }
    }
}
