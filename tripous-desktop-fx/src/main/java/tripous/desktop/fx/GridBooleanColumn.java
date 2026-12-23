/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.function.Consumer;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import tripous.data.DataColumn;
import tripous.data.DataRow;

/** Displays and toggles a boolean directly in the grid. */
final class GridBooleanColumn extends TableColumn<DataRow, Boolean> {
    private final DataColumn<Boolean> col;

    //  ● Construction
    /** Creates a column that shows a centered x for true values. */
    GridBooleanColumn(DataColumn<Boolean> col) {
        super(col.caption());
        this.col = col;
        setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().get(col)));
        setCellFactory(column -> new BooleanCell());
    }

    //  ● Value editing
    /** Toggles an editable cell and retains selection on the row if sorting moves it. */
    void toggle(int index) {
        toggle(this, index, row -> row.set(col, !Boolean.TRUE.equals(row.get(col))));
    }
    /** Keeps direct toggle behavior consistent for manual and generated columns. */
    static void toggle(TableColumn<DataRow, ?> column, int index, Consumer<DataRow> change) {
        TableView<DataRow> grid = column.getTableView();
        if (grid == null || !grid.isEditable() || !column.isEditable() || index < 0 || index >= grid.getItems().size()) {
            return;
        }
        DataRow row = grid.getItems().get(index);
        change.accept(row);
        int rowIndex = grid.getItems().indexOf(row);
        int columnIndex = grid.getVisibleLeafIndex(column);
        if (rowIndex >= 0 && columnIndex >= 0) {
            GridEditController.select(grid, rowIndex, columnIndex);
        }
    }

    /** Renders the boolean marker and handles direct mouse input. */
    private final class BooleanCell extends TableCell<DataRow, Boolean> {
        //  ● Mouse handling
        /** Toggles the clicked cell once on a primary click. */
        private void clicked(MouseEvent event) {
            if (!isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 1) {
                toggle(getIndex());
            }
        }

        //  ● Construction
        /** Configures the marker cell for direct interaction without an editor. */
        BooleanCell() {
            setAlignment(Pos.CENTER);
            setEditable(false);
            addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
        }

        //  ● Display
        /** Shows a lowercase x for true and leaves the other values blank. */
        @Override
        protected void updateItem(Boolean value, boolean empty) {
            super.updateItem(value, empty);
            setText(!empty && Boolean.TRUE.equals(value) ? "x" : null);
        }
    }
}
