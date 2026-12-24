/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.List;
import java.util.Locale;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import tripous.data.DataRow;
import tripous.data.MemTable;

/** Inspects work rows without sharing selection or sort order with their editing view. */
final class ItemDataFactBox extends BorderPane implements AutoCloseable {
    private final ListView<String> lboTables = new ListView<>();
    private final TableView<DataRow> grid = new TableView<>();
    private final ObservableList<DataRow> rows = FXCollections.observableArrayList();
    private final Runnable changed = this::refreshRows;
    private List<MemTable> tables = List.of();
    private MemTable tblSelected;
    private String selectedName;

    //  ● View subscription
    /** Copies view membership only. The grid never writes a position back to the work view. */
    private void refreshRows() {
        var selected = grid.getSelectionModel().getSelectedItem();
        rows.setAll(tblSelected.dataView().rows());
        if (selected != null && rows.contains(selected)) {
            grid.getSelectionModel().select(selected);
        }
        grid.refresh();
    }
    /** Observes only the selected table while the inspector is displayed. */
    private void selectTable(int index) {
        if (tblSelected != null) {
            tblSelected.dataView().removeChangeListener(changed);
            tblSelected = null;
        }
        grid.getSortOrder().clear();
        grid.getColumns().clear();
        rows.clear();
        if (index >= 0) {
            tblSelected = tables.get(index);
            selectedName = tblSelected.name();
            var locale = Locale.getDefault(Locale.Category.FORMAT);
            for (var col : tblSelected.columns()) {
                var column = new GridDisplayColumn(col, GridColumnDef.from(col), col.name(), col.caption(), locale);
                column.setVisible(true);
                grid.getColumns().add(column);
            }
            tblSelected.dataView().addChangeListener(changed);
            refreshRows();
        }
    }

    //  ● Construction
    /** Creates a read-only table with an independent, sortable projection. */
    ItemDataFactBox() {
        lboTables.setPrefHeight(120);
        lboTables.getSelectionModel().selectedIndexProperty().addListener((o, old, index) -> selectTable(index.intValue()));
        var sorted = new SortedList<>(rows);
        sorted.comparatorProperty().bind(grid.comparatorProperty());
        grid.setItems(sorted);
        setTop(lboTables);
        setCenter(grid);
    }

    //  ● Lifetime
    /** Preserves the chosen table and grid sort across ordinary page refreshes. */
    void refresh(List<MemTable> value) {
        if (!tables.equals(value)) {
            lboTables.getSelectionModel().clearSelection();
            tables = List.copyOf(value);
            lboTables.getItems().setAll(tables.stream().map(MemTable::name).toList());
            if (!tables.isEmpty()) {
                lboTables.getSelectionModel().select(Math.max(0, lboTables.getItems().indexOf(selectedName)));
            }
        } else if (tblSelected != null) {
            refreshRows();
        }
    }
    /** Releases all borrowed rows and subscriptions without closing any work view. */
    @Override
    public void close() {
        refresh(List.of());
    }
}
