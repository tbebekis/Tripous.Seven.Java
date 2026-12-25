/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.MemTable;
import tripous.data.TableDef;
import tripous.desktop.fx.GridBinder;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.tests.fx.GridLocatorCellTest.filter;

/** Exercises optional list filters without changing the source view or detail bindings. */
class GridFilterPanelTest extends FxTest {
    //  ● Fixture
    /** Shows a populated table so the actual header controls can receive keyboard input. */
    private static Stage show(TableView<DataRow> grid) {
        var stage = new Stage();
        stage.setScene(new Scene(grid, 620, 340));
        stage.show();
        grid.applyCss();
        grid.layout();
        return stage;
    }
    /** Supplies one string and one numeric column with a separate source restriction. */
    private static MemTable items() {
        var tbl = new MemTable("Items");
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.addColumn(new DataColumn<>("Qty", Integer.class));
        tbl.loadRow("Alpha", 2);
        tbl.loadRow("Alpine", 11);
        tbl.loadRow("Beta", 20);
        tbl.loadRow("Absent", 0);
        tbl.dataView().setRowFilter("Qty > 0");
        return tbl;
    }

    //  ● List bindings
    /** Predicates combine locally and preserve source identity, order and preexisting filters. */
    @Test
    void filtersOneProjection() throws Exception {
        onFx(() -> {
            var grid = new TableView<DataRow>();
            var other = new TableView<DataRow>();
            try (var tbl = items();
                 var binder = GridBinder.bindGrid(grid, tbl.dataView());
                 var second = GridBinder.bindGrid(other, tbl.dataView())) {
                assertFalse(binder.isFilterPanelVisible());
                var col = grid.getColumns().getFirst();
                String title = col.getText();
                binder.setFilterPanelVisible(true);
                var stage = show(grid);
                try {
                    var row = tbl.rows().get(1);
                    grid.getSelectionModel().select(row);
                    filter(grid, 0, "al%", KeyCode.ENTER);
                    filter(grid, 1, ">=10", KeyCode.ENTER);
                    assertEquals(List.of(row), grid.getItems());
                    assertSame(row, grid.getSelectionModel().getSelectedItem());
                    assertEquals(3, other.getItems().size());
                    assertEquals("Qty > 0", tbl.dataView().rowFilter());
                    assertFalse(second.isFilterPanelVisible());
                    assertEquals("al%", filter(grid, 0, "xx", KeyCode.ESCAPE).getText());
                    filter(grid, 1, ">bad", KeyCode.ENTER);
                    assertTrue(grid.getItems().isEmpty());
                    filter(grid, 1, "", KeyCode.DELETE);
                    assertEquals(2, grid.getItems().size());
                    filter(grid, 0, "eta", KeyCode.ENTER);
                    assertTrue(grid.getSelectionModel().isEmpty());
                    assertEquals("Beta", grid.getItems().getFirst().get("Name"));
                    var lbl = (Label) col.getGraphic().lookup(".label");
                    lbl.getContextMenu().getItems().getLast().fire();
                    assertEquals(3, grid.getItems().size());
                    filter(grid, 0, "Al*", KeyCode.ENTER);
                    binder.setFilterPanelVisible(false);
                    assertEquals(title, col.getText());
                    assertNull(col.getGraphic());
                    assertEquals(3, grid.getItems().size());
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Header text must not begin a cell edit. Writes and inserts re-evaluate the live predicates. */
    @Test
    void filtersEditableList() throws Exception {
        onFx(() -> {
            var grid = new TableView<DataRow>();
            try (var tbl = items(); var binder = GridBinder.bindEditableGrid(grid, tbl.dataView())) {
                binder.setFilterPanelVisible(true);
                var stage = show(grid);
                try {
                    var col = grid.getColumns().getFirst();
                    var edt = (TextField) col.getGraphic().lookup(".grid-column-filter");
                    grid.getFocusModel().focus(0, col);
                    edt.requestFocus();
                    edt.fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, "A", "", KeyCode.UNDEFINED,
                            false, false, false, false));
                    assertNull(grid.getEditingCell());
                    assertEquals("A", edt.getText());
                    filter(grid, 0, "Al*", KeyCode.ENTER);
                    grid.getSelectionModel().selectFirst();
                    var row = grid.getItems().getFirst();
                    var edtName = EditableGridTest.editor(grid, 0, TextField.class);
                    edtName.setText("Gamma");
                    assertTrue(binder.applyPendingEdits());
                    assertEquals("Gamma", row.get("Name"));
                    assertEquals(1, grid.getItems().size());
                    assertTrue(grid.getSelectionModel().isEmpty());
                    tbl.addRow("Albert", 5);
                    assertEquals(2, grid.getItems().size());
                    grid.getSortOrder().add(grid.getColumns().get(1));
                    assertEquals(5, grid.getItems().getFirst().get("Qty"));
                    col.setVisible(false);
                    assertEquals(4, grid.getItems().size());
                    assertEquals("", edt.getText());
                } finally {
                    stage.close();
                }
            }
            return null;
        });
    }
    /** Rejects a detail definition even when its rows come from an independent view. */
    @Test
    void excludesDetails() throws Exception {
        onFx(() -> {
            var master = new TableDef();
            master.setName("Orders");
            var detail = master.addDetail("Lines", "Id", "OrderId");
            var grid = new TableView<DataRow>();
            try (var tbl = items(); var binder = GridBinder.bindEditableGrid(grid, tbl.dataView(), detail)) {
                assertThrows(IllegalStateException.class, () -> binder.setFilterPanelVisible(true));
                assertFalse(binder.isFilterPanelVisible());
                assertNull(grid.getColumns().getFirst().getGraphic());
            }
            return null;
        });
    }
}
