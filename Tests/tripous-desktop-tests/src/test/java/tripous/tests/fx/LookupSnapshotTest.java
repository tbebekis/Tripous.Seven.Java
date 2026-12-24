/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.DataTableEvent;
import tripous.data.LookupItem;
import tripous.data.MemTable;
import tripous.data.TableDef;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.ItemBinder;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises synchronous row changes during a lookup key write in both editors. */
class LookupSnapshotTest extends FxTest {
    private enum Change {
        Replace, Delete, Detach, Move
    }

    //  ● Fixture
    /** Chooses Italy and changes the row or position before the editor can assign snapshots. */
    private void checkSelection(boolean useGrid, Change change) throws Exception {
        onFx(() -> {
            var table = new TableDef();
            var field = table.addInteger("CountryId").setLookupSource("Countries");
            table.addString("Code").setSnapshotOf("Country.Code");
            var source = LookupSourceBindingTest.countries("Country");
            try (var tbl = new MemTable("Customers")) {
                var colKey = new DataColumn<>("CountryId", Integer.class);
                tbl.addColumn(colKey);
                tbl.addColumn(new DataColumn<>("Code", String.class));
                var row = change == Change.Detach ? tbl.addRow(10, "Old") : tbl.loadRow(10, "Old");
                var other = tbl.loadRow(10, "Other");
                if (change == Change.Move) {
                    tbl.dataView().setRowFilter("CountryId = 10");
                }
                tbl.addTableListener(event -> {
                    if (event.kind() == DataTableEvent.Kind.ColumnChanged && event.row() == row
                            && event.column() == colKey && Integer.valueOf(20).equals(event.newValue())) {
                        switch (change) {
                            case Replace -> row.set(colKey, 10);
                            case Delete, Detach -> tbl.deleteRow(row);
                            case Move -> assertSame(other, tbl.currentRow());
                        }
                    }
                });
                if (useGrid) {
                    var grid = new TableView<DataRow>();
                    var stage = new Stage();
                    try (var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), null, table,
                            List.of(), Locale.US, true, Map.of("Countries", source))) {
                        stage.setScene(new Scene(grid, 520, 300));
                        stage.show();
                        var cbo = EditableGridTest.editor(grid, 0, ComboBox.class);
                        cbo.getSelectionModel().selectLast();
                        assertTrue(binder.applyPendingEdits());
                    } finally {
                        stage.close();
                    }
                } else {
                    var cbo = new ComboBox<LookupItem>();
                    try (var binder = new ItemBinder(tbl.dataView())) {
                        binder.bindLookup(cbo, new DataColumn<>("CountryId", Integer.class), source, field);
                        cbo.getSelectionModel().selectLast();
                    }
                }
                assertEquals("Other", other.get("Code"));
                switch (change) {
                    case Replace -> assertEquals(10, row.get(colKey));
                    case Delete -> assertEquals(DataRowState.Deleted, row.state());
                    case Detach -> assertEquals(DataRowState.Detached, row.state());
                    case Move -> {
                        assertEquals(20, row.get(colKey));
                        assertSame(other, tbl.currentRow());
                    }
                }
                assertEquals(change == Change.Move ? "IT" : "Old", row.get("Code"));
            }
            return null;
        });
    }

    //  ● Lookup snapshots
    /** A nested key replacement takes precedence over the requested selection. */
    @Test
    void skipsReplacedKey() throws Exception {
        checkSelection(false, Change.Replace);
        checkSelection(true, Change.Replace);
    }
    /** Deleted baseline rows cannot receive snapshots. */
    @Test
    void skipsDeletedRow() throws Exception {
        checkSelection(false, Change.Delete);
        checkSelection(true, Change.Delete);
    }
    /** Removed new rows remain writable but must retain their original snapshots. */
    @Test
    void skipsDetachedRow() throws Exception {
        checkSelection(false, Change.Detach);
        checkSelection(true, Change.Detach);
    }
    /** Filtering out the edited row must preserve the write to that row. */
    @Test
    void followsEditedRow() throws Exception {
        checkSelection(false, Change.Move);
        checkSelection(true, Change.Move);
    }
}
