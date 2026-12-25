/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;

import javafx.event.EventHandler;
import javafx.scene.TraversalDirection;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import tripous.data.DataRow;

/** Handles keyboard navigation and entry into cell editing. */
final class GridEditController {
    private final TableView<DataRow> grid;
    private final boolean previousCellSelection;
    private final EventHandler<KeyEvent> pressedHandler = this::keyPressed;
    private final EventHandler<KeyEvent> typedHandler = this::keyTyped;

    //  ● Keyboard handling
    /** Leaves typing and navigation in header editors to the filter panel. */
    private static boolean isFilterEditor(KeyEvent event) {
        return event.getTarget() instanceof TextField edt && edt.getStyleClass().contains("grid-column-filter");
    }
    /** Moves the focused cell or starts editing when the grid has no active editor. */
    private void keyPressed(KeyEvent event) {
        if (isFilterEditor(event) || grid.getEditingCell() != null || event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
            return;
        }
        TablePosition<DataRow, ?> cell = grid.getFocusModel().getFocusedCell();
        int row = cell.getRow();
        int col = grid.getVisibleLeafIndex(cell.getTableColumn());
        int direction = event.isShiftDown() ? -1 : 1;
        switch (event.getCode()) {
            case TAB -> {
                if (!moveTab(grid, row, col, direction)) {
                    grid.requestFocusTraversal(direction > 0 ? TraversalDirection.NEXT : TraversalDirection.PREVIOUS);
                }
            }
            case HOME -> select(grid, row, 0);
            case END -> select(grid, row, grid.getVisibleLeafColumns().size() - 1);
            case LEFT -> select(grid, row, col < 0 ? 0 : col - 1);
            case RIGHT -> select(grid, row, col < 0 ? 0 : col + 1);
            case UP -> select(grid, row < 0 || col < 0 ? row : row - 1, col);
            case DOWN -> select(grid, row < 0 || col < 0 ? row : row + 1, col);
            case ENTER, F2 -> startEdit();
            case SPACE -> {
                if (cell.getTableColumn() instanceof GridBooleanColumn booleanColumn) {
                    booleanColumn.toggle(row);
                } else if (cell.getTableColumn() instanceof GridDisplayColumn column && column.isToggle()) {
                    column.toggle(row);
                } else {
                    return;
                }
            }
            default -> { return; }
        }
        event.consume();
    }
    /** Opens the editor for printable input and consumes the initiating character. */
    private void keyTyped(KeyEvent event) {
        if (!isFilterEditor(event) && grid.getEditingCell() == null && !event.isControlDown() && !event.isMetaDown()
                && event.getCharacter().codePoints().anyMatch(value -> !Character.isISOControl(value))) {
            startEdit();
            event.consume();
        }
    }
    /** Opens the focused cell only when both the grid and the column allow editing. */
    private void startEdit() {
        TablePosition<DataRow, ?> cell = grid.getFocusModel().getFocusedCell();
        TableColumn<DataRow, ?> col = cell.getTableColumn();
        if (cell.getRow() >= 0 && col != null && !(col instanceof GridBooleanColumn)
                && !(col instanceof GridDisplayColumn column && column.isToggle())
                && grid.isEditable() && col.isEditable()) {
            grid.edit(cell.getRow(), col);
        }
    }

    //  ● Tab navigation
    /** Moves to the same destination used by a host checking for a grid boundary. */
    private static boolean moveTab(TableView<DataRow> grid, int row, int col, int direction) {
        var next = tabDestination(grid, row, col, direction);
        if (next == null) {
            return false;
        }
        select(grid, next.getRow(), grid.getVisibleLeafIndex(next.getTableColumn()));
        return true;
    }
    /** Leaves active editors and internal cell navigation in charge of their own Tab presses. */
    static <T> boolean handlesTab(TableView<T> grid, boolean reverse) {
        if (grid.getEditingCell() != null) {
            return true;
        }
        var focus = grid.getFocusModel();
        if (focus == null) {
            return false;
        }
        TablePosition<T, ?> cell = focus.getFocusedCell();
        return tabDestination(grid, cell.getRow(), grid.getVisibleLeafIndex(cell.getTableColumn()), reverse ? -1 : 1) != null;
    }
    /** Searches visible columns from the actual origin, crossing at most one row boundary. */
    private static <T> TablePosition<T, ?> tabDestination(TableView<T> grid, int row, int col, int direction) {
        var columns = grid.getVisibleLeafColumns();
        int count = grid.getItems().size();
        if (!grid.isEditable() || count == 0 || columns.isEmpty()) {
            return null;
        }
        if (row < 0 || col < 0) {
            row = direction > 0 ? 0 : count - 1;
            col = direction > 0 ? -1 : columns.size();
        }
        for (int step = 0; step < columns.size(); step++) {
            col += direction;
            if (col < 0 || col >= columns.size()) {
                row += direction;
                if (row < 0 || row >= count) {
                    return null;
                }
                col = direction > 0 ? 0 : columns.size() - 1;
            }
            if (columns.get(col).isEditable()) {
                return new TablePosition<>(grid, row, columns.get(col));
            }
        }
        return null;
    }

    //  ● Construction
    /** Enables cell selection and installs keyboard handlers for the grid. */
    GridEditController(TableView<DataRow> grid) {
        this.grid = grid;
        previousCellSelection = grid.getSelectionModel().isCellSelectionEnabled();
        grid.getSelectionModel().setCellSelectionEnabled(true);
        grid.addEventFilter(KeyEvent.KEY_PRESSED, pressedHandler);
        grid.addEventFilter(KeyEvent.KEY_TYPED, typedHandler);
    }

    //  ● Cell selection
    /** Selects a visible cell, clamping movement to the grid boundaries. */
    static void select(TableView<DataRow> grid, int row, int col) {
        List<TableColumn<DataRow, ?>> columns = grid.getVisibleLeafColumns();
        if (grid.getItems().isEmpty() || columns.isEmpty()) {
            return;
        }
        int rowIndex = Math.clamp(row, 0, grid.getItems().size() - 1);
        TableColumn<DataRow, ?> column = columns.get(Math.clamp(col, 0, columns.size() - 1));
        grid.getSelectionModel().clearAndSelect(rowIndex, column);
        grid.scrollTo(rowIndex);
        grid.scrollToColumn(column);
    }
    /** JavaFX can move focus after the data view has already vetoed a row selection. */
    static boolean restoreVetoedFocus(TableCell<DataRow, ?> cell, DataRow row) {
        var grid = cell.getTableView();
        if (row == null || grid == null || grid.getEditingCell() == null || !cell.isEditing()
                || grid.getSelectionModel().getSelectedItem() != row || cell.getTableRow() == null
                || cell.getTableRow().getItem() != row || grid.getEditingCell().getTableColumn() != cell.getTableColumn()) {
            return false;
        }
        var focus = grid.getFocusModel();
        if (focus.getFocusedIndex() == cell.getIndex()) {
            return false;
        }
        focus.focus(cell.getIndex(), cell.getTableColumn());
        return true;
    }
    /** Finishes an edit and resumes navigation from the same row after sorting. */
    static void finishEdit(TableCell<DataRow, ?> cell, int direction, Runnable finish) {
        TableView<DataRow> grid = cell.getTableView();
        TableColumn<DataRow, ?> col = cell.getTableColumn();
        DataRow row = grid.getItems().get(cell.getIndex());
        finish.run();
        resume(grid, col, row, direction);
    }
    /** Resumes navigation only after the editor has accepted its draft. */
    static void resume(TableView<DataRow> grid, TableColumn<DataRow, ?> col, DataRow row, int direction) {
        int index = grid.getItems().indexOf(row);
        int columnIndex = grid.getVisibleLeafIndex(col);
        grid.requestFocus();
        if (index >= 0 && columnIndex >= 0) {
            if (direction == 0 || !moveTab(grid, index, columnIndex, direction)) {
                select(grid, index, columnIndex);
            }
        }
    }

    //  ● Lifecycle
    /** Removes keyboard handlers and restores the original selection mode. */
    void close() {
        grid.removeEventFilter(KeyEvent.KEY_PRESSED, pressedHandler);
        grid.removeEventFilter(KeyEvent.KEY_TYPED, typedHandler);
        grid.getSelectionModel().setCellSelectionEnabled(previousCellSelection);
    }
}
