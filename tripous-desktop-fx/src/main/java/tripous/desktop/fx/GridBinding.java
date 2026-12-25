/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.util.Callback;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataView;

/** Synchronizes a grid's visible rows, selection, and sort with a data source. */
final class GridBinding extends Binding {
    private final TableView<DataRow> grid;
    private final DataView DS;
    private final GridEditController controller;
    private final boolean autoCreateColumns;
    private final GridBinder binder;
    private final Callback<TableView<DataRow>, Boolean> previousSortPolicy;
    private final Callback<TableView<DataRow>, Boolean> sortPolicy = this::sort;
    private final EventHandler<MouseEvent> mouseHandler = this::guardEdit;
    private final EventHandler<MouseEvent> gridPressed = this::focusBeforeSelection;
    private final ChangeListener<Scene> sceneListener = (sender, previous, current) -> changeScene(previous, current);
    private final Predicate<DataView.PositionChangedArgs> positionChangingListener = args -> postActiveEditor();
    private final Predicate<Comparator<DataRow>> sortChangingListener = order -> postActiveEditor();
    private final Runnable dataListener = this::refresh;
    private final ChangeListener<DataRow> selectionListener = (observable, previous, row) -> selectionChanged(row);
    private final Map<DataColumn<?>, TableColumn<DataRow, ?>> generatedColumns = new HashMap<>();
    private List<DataColumn<?>> schema;
    private boolean refreshing;
    private boolean closed;
    private boolean transferringFocus;
    private boolean blockedClick;

    //  ● Private methods
    /** Watches outside clicks only while the grid belongs to this scene. */
    private void changeScene(Scene previous, Scene current) {
        blockedClick = false;
        if (previous != null) {
            previous.removeEventFilter(MouseEvent.MOUSE_PRESSED, mouseHandler);
            previous.removeEventFilter(MouseEvent.MOUSE_RELEASED, mouseHandler);
            previous.removeEventFilter(MouseEvent.MOUSE_CLICKED, mouseHandler);
        }
        if (current != null) {
            current.addEventFilter(MouseEvent.MOUSE_PRESSED, mouseHandler);
            current.addEventFilter(MouseEvent.MOUSE_RELEASED, mouseHandler);
            current.addEventFilter(MouseEvent.MOUSE_CLICKED, mouseHandler);
        }
    }
    /** Identifies presses on a data cell, including presses on a child of its editor. */
    private TableCell<?, ?> targetCell(MouseEvent event) {
        if (event.getTarget() instanceof Node target) {
            for (Node node = target; node != null && node != grid; node = node.getParent()) {
                if (node instanceof TableCell<?, ?> cell && cell.getTableView() == grid
                        && cell.getIndex() >= 0 && cell.getIndex() < grid.getItems().size()) {
                    return cell;
                }
            }
        }
        return null;
    }
    /** Validates once before a click changes selection or activates another control. */
    private void guardEdit(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        if (event.getEventType() != MouseEvent.MOUSE_PRESSED) {
            if (blockedClick) {
                event.consume();
            }
            return;
        }
        blockedClick = false;
        var editing = grid.getEditingCell();
        if (editing == null) {
            return;
        }
        var cell = targetCell(event);
        if (cell != null && cell.getIndex() == editing.getRow()
                && cell.getTableColumn() == editing.getTableColumn()) {
            return;
        }
        transferringFocus = cell != null;
        try {
            if (!postActiveEditor()) {
                blockedClick = true;
                event.consume();
            }
        } finally {
            transferringFocus = false;
        }
    }
    /** Lets the previous control post before JavaFX changes the selected row. */
    private void focusBeforeSelection(MouseEvent event) {
        if (event.getButton() == MouseButton.PRIMARY && grid.getEditingCell() == null
                && !grid.isFocused() && targetCell(event) != null) {
            transferringFocus = true;
            try {
                grid.requestFocus();
            } finally {
                transferringFocus = false;
            }
        }
    }
    /** Posts the active in-place editor before the view changes. */
    boolean postActiveEditor() {
        if (grid.getEditingCell() == null) {
            return true;
        }
        for (Node node : grid.lookupAll(".table-cell")) {
            if (!(node instanceof TableCell<?, ?> active) || active.getTableView() != grid || !active.isEditing()) {
                continue;
            }
            if (active instanceof GridTextCell<?> cell) {
                return cell.postBeforeNavigation();
            }
            if (active instanceof GridLocatorCell cell) {
                return cell.postBeforeNavigation();
            }
            if (active instanceof GridLookupCell<?, ?> cell) {
                return cell.postBeforeNavigation();
            }
        }
        // A virtualized grid may still be waiting for its editing cell to materialize.
        return binder == null || grid.getEditingCell() == null;
    }
    /** Sends grid selection changes to the data source. */
    private void selectionChanged(DataRow row) {
        if (!refreshing && (row == null || DS.rows().contains(row))) {
            DS.select(row);
            if (DS.current() != row) {
                // Refreshing virtualized cells here would destroy the rejected draft.
                refreshing = true;
                try {
                    restoreSelection();
                } finally {
                    refreshing = false;
                }
            }
        }
    }
    /** Lets the data source sort its view instead of sorting the grid items in place. */
    private boolean sort(TableView<DataRow> table) {
        return refreshing || (binder == null ? DS.sort(table.getComparator()) : binder.sort());
    }
    /** Returns to the view's current row and keeps the original editor column on a veto. */
    private void restoreSelection() {
        DataRow row = DS.current();
        if (row == null) {
            grid.getSelectionModel().clearSelection();
        } else if (grid.getSelectionModel().getSelectedItem() != row) {
            int index = grid.getItems().indexOf(row);
            if (index < 0) {
                grid.getSelectionModel().clearSelection();
                grid.getFocusModel().focus(-1);
                return;
            }
            var cell = grid.getEditingCell() == null ? grid.getFocusModel().getFocusedCell() : grid.getEditingCell();
            int col = grid.getVisibleLeafIndex(cell.getTableColumn());
            GridEditController.select(grid, index, col);
        }
    }
    /** Updates the grid while suppressing intermediate selection and sort events. */
    void refresh() {
        if (closed || refreshing) {
            return;
        }
        if (transferringFocus) {
            // Keep the pressed cell in place until JavaFX finishes handling the click.
            Platform.runLater(this::refresh);
            return;
        }
        refreshing = true;
        try {
            if (binder != null) {
                binder.refreshColumns();
            } else if (autoCreateColumns) {
                refreshColumns();
            }
            var rows = binder == null ? DS.rows() : binder.visibleRows();
            if (!grid.getItems().equals(rows)) {
                grid.getItems().setAll(rows);
            }
            restoreSelection();
            grid.refresh();
        } finally {
            refreshing = false;
        }
    }
    /** Reuses generated columns that are still present in the table schema. */
    private void refreshColumns() {
        List<DataColumn<?>> currentSchema = DS.table().columns();
        if (currentSchema.equals(schema)) {
            return;
        }
        schema = currentSchema;
        generatedColumns.keySet().retainAll(schema);
        List<TableColumn<DataRow, ?>> columns = new ArrayList<>();
        for (DataColumn<?> col : schema) {
            columns.add(generatedColumns.computeIfAbsent(col, this::createColumn));
        }
        List<TableColumn<DataRow, ?>> sortOrder = List.copyOf(grid.getSortOrder());
        grid.getColumns().setAll(columns);
        List<TableColumn<DataRow, ?>> remainingSort = sortOrder.stream().filter(columns::contains).toList();
        if (!grid.getSortOrder().equals(remainingSort)) {
            grid.getSortOrder().setAll(remainingSort);
        }
        if (!sortOrder.equals(remainingSort)) {
            DS.sort(grid.getComparator());
        }
    }
    /** Creates a read-only grid column for one schema column. */
    private <T> TableColumn<DataRow, T> createColumn(DataColumn<T> col) {
        TableColumn<DataRow, T> gridColumn = new TableColumn<>(col.caption());
        gridColumn.setEditable(false);
        gridColumn.setCellValueFactory(cell -> {
            DataRow row = cell.getValue();
            return new ReadOnlyObjectWrapper<>(row.containsColumn(col) ? row.get(col) : null);
        });
        return gridColumn;
    }

    //  ● Construction
    /** Connects the grid and applies its initial view. */
    GridBinding(TableView<DataRow> grid, DataView ds, boolean autoCreateColumns) {
        this(grid, ds, autoCreateColumns, null);
    }
    /** Connects the grid using the desktop column projection. */
    GridBinding(TableView<DataRow> grid, DataView ds, GridBinder binder) {
        this(grid, ds, false, binder);
    }
    /** Shares selection, sorting and keyboard handling across all column strategies. */
    private GridBinding(TableView<DataRow> grid, DataView ds, boolean autoCreateColumns, GridBinder binder) {
        this.binder = binder;
        this.grid = Objects.requireNonNull(grid, "grid");
        this.DS = Objects.requireNonNull(ds, "data source");
        this.autoCreateColumns = autoCreateColumns;
        previousSortPolicy = grid.getSortPolicy();
        controller = new GridEditController(grid);
        grid.setItems(FXCollections.observableArrayList());
        refreshing = true;
        grid.setSortPolicy(sortPolicy);
        refreshing = false;
        if (binder == null && !autoCreateColumns && !grid.getSortOrder().isEmpty()) {
            DS.sort(grid.getComparator());
        }
        refresh();
        grid.getSelectionModel().selectedItemProperty().addListener(selectionListener);
        DS.addPositionChangingListener(positionChangingListener);
        DS.addSortChangingListener(sortChangingListener);
        DS.addChangeListener(dataListener);
        grid.addEventFilter(MouseEvent.MOUSE_PRESSED, gridPressed);
        grid.sceneProperty().addListener(sceneListener);
        changeScene(null, grid.getScene());
    }

    //  ● Lifecycle
    /** Releases the listeners and restores the previous sort policy. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            DS.removePositionChangingListener(positionChangingListener);
            DS.removeSortChangingListener(sortChangingListener);
            DS.removeChangeListener(dataListener);
            grid.removeEventFilter(MouseEvent.MOUSE_PRESSED, gridPressed);
            grid.sceneProperty().removeListener(sceneListener);
            changeScene(grid.getScene(), null);
            grid.getSelectionModel().selectedItemProperty().removeListener(selectionListener);
            controller.close();
            if (grid.getSortPolicy() == sortPolicy) {
                grid.setSortPolicy(previousSortPolicy);
            }
        }
    }
}
