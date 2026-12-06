/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.util.Callback;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataSource;

/** Synchronizes a grid's visible rows, selection, and sort with a data source. */
final class GridBinding extends Binding {
    private final TableView<DataRow> grid;
    private final DataSource DS;
    private final GridEditController controller;
    private final boolean autoCreateColumns;
    private final Callback<TableView<DataRow>, Boolean> previousSortPolicy;
    private final Callback<TableView<DataRow>, Boolean> sortPolicy = this::sort;
    private final Runnable dataListener = this::refresh;
    private final ChangeListener<DataRow> selectionListener = (observable, previous, row) -> selectionChanged(row);
    private final Map<DataColumn<?>, TableColumn<DataRow, ?>> generatedColumns = new HashMap<>();
    private List<DataColumn<?>> schema;
    private boolean refreshing;
    private boolean closed;

    //  ● Private methods
    /** Sends grid selection changes to the data source. */
    private void selectionChanged(DataRow row) {
        if (!refreshing && (row == null || DS.rows().contains(row))) {
            DS.select(row);
        }
    }
    /** Lets the data source sort its view instead of sorting the grid items in place. */
    private boolean sort(TableView<DataRow> table) {
        if (!refreshing) {
            DS.sort(table.getComparator());
        }
        return true;
    }
    /** Updates the grid while suppressing intermediate selection and sort events. */
    private void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        try {
            if (autoCreateColumns) {
                refreshColumns();
            }
            if (!grid.getItems().equals(DS.rows())) {
                grid.getItems().setAll(DS.rows());
            }
            DataRow row = DS.current();
            if (row == null) {
                grid.getSelectionModel().clearSelection();
            } else if (grid.getSelectionModel().getSelectedItem() != row) {
                int col = grid.getVisibleLeafIndex(grid.getFocusModel().getFocusedCell().getTableColumn());
                GridEditController.select(grid, grid.getItems().indexOf(row), col);
            }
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
    GridBinding(TableView<DataRow> grid, DataSource ds, boolean autoCreateColumns) {
        this.grid = Objects.requireNonNull(grid, "grid");
        this.DS = Objects.requireNonNull(ds, "data source");
        this.autoCreateColumns = autoCreateColumns;
        previousSortPolicy = grid.getSortPolicy();
        controller = new GridEditController(grid);
        grid.setItems(FXCollections.observableArrayList());
        refreshing = true;
        grid.setSortPolicy(sortPolicy);
        refreshing = false;
        if (!autoCreateColumns && !grid.getSortOrder().isEmpty()) {
            DS.sort(grid.getComparator());
        }
        refresh();
        grid.getSelectionModel().selectedItemProperty().addListener(selectionListener);
        DS.addChangeListener(dataListener);
    }

    //  ● Lifecycle
    /** Releases the listeners and restores the previous sort policy. */
    @Override
    public void close() {
        if (!closed) {
            closed = true;
            DS.removeChangeListener(dataListener);
            grid.getSelectionModel().selectedItemProperty().removeListener(selectionListener);
            controller.close();
            if (grid.getSortPolicy() == sortPolicy) {
                grid.setSortPolicy(previousSortPolicy);
            }
        }
    }
}
