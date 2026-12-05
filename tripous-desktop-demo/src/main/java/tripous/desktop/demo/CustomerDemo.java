/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.demo;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import javafx.application.Application;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataSource;
import tripous.data.DataTable;

/** Demonstrates filtering, editing, and sorting customers through a shared data source. */
public class CustomerDemo extends Application {
    private static final DataColumn<Long> colId = new DataColumn<>("Id", Long.class);
    private static final DataColumn<String> colName = new DataColumn<>("Name", String.class);

    private final TableView<DataRow> grid = new TableView<>();
    private final TextField edtId = new TextField();
    private final TextField edtName = new TextField();
    private DataSource DS;
    private boolean refreshing;

    //  ● Startup
    /** Creates and shows the customer form with sample data. */
    @Override
    public void start(Stage stage) {
        DataTable tblCustomers = new DataTable();
        tblCustomers.addColumn(colId);
        tblCustomers.addColumn(colName);
        tblCustomers.loadObjectList(List.of(
            Map.of("Id", 1L, "Name", "Dana"),
            Map.of("Id", 2L, "Name", "Alex"),
            Map.of("Id", 3L, "Name", "Maria")
        ));
        DS = new DataSource(tblCustomers);

        configureGrid();
        edtId.setEditable(false);
        edtName.setOnAction(event -> {
            DataRow row = DS.current();
            if (row != null) {
                row.set(colName, edtName.getText());
            }
        });
        DS.addChangeListener(this::refresh);
        refresh();

        TextField edtFilter = new TextField();
        Label lblFilter = new Label("Filter by name");
        lblFilter.setLabelFor(edtFilter);
        edtFilter.textProperty().addListener((observable, previous, text) -> filterCustomers(text));
        Label lblId = new Label("ID");
        lblId.setLabelFor(edtId);
        Label lblName = new Label("Name (Enter to apply)");
        lblName.setLabelFor(edtName);
        VBox content = new VBox(8, lblFilter, edtFilter, grid, lblId, edtId, lblName, edtName);
        content.setPadding(new Insets(16));
        stage.setTitle("Tripous.Seven — Customers");
        stage.setScene(new Scene(content, 440, 390));
        stage.show();
    }

    //  ● Filtering
    /** Filters customers by a case-insensitive substring of their name. */
    private void filterCustomers(String text) {
        String query = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        DS.filter(query.isEmpty() ? null : row -> {
            String name = row.get(colName);
            return name != null && name.toLowerCase(Locale.ROOT).contains(query);
        });
    }

    //  ● Grid binding
    /** Connects grid columns, sorting, editing, and selection to the data source. */
    private void configureGrid() {
        TableColumn<DataRow, Number> colGridId = new TableColumn<>("ID");
        colGridId.setCellValueFactory(cell -> new SimpleLongProperty(cell.getValue().get(colId)));
        colGridId.setEditable(false);

        TableColumn<DataRow, String> colGridName = new TableColumn<>("Name");
        colGridName.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().get(colName)));
        colGridName.setCellFactory(TextFieldTableCell.forTableColumn());
        colGridName.setOnEditCommit(event -> event.getRowValue().set(colName, event.getNewValue()));
        colGridName.setPrefWidth(280);

        grid.getColumns().add(colGridId);
        grid.getColumns().add(colGridName);
        grid.setEditable(true);
        grid.setSortPolicy(table -> {
            DS.sort(table.getComparator());
            return true;
        });
        grid.getSelectionModel().selectedItemProperty().addListener((observable, previous, row) -> {
            if (!refreshing) {
                DS.select(row);
            }
        });
    }
    /** Synchronizes the grid and fields with the data source. */
    private void refresh() {
        refreshing = true;
        try {
            if (!grid.getItems().equals(DS.rows())) {
                grid.getItems().setAll(DS.rows());
            }
            DataRow row = DS.current();
            grid.getSelectionModel().select(row);
            edtId.setText(row == null ? "" : row.get(colId).toString());
            edtName.setText(row == null ? "" : row.get(colName));
            edtName.setDisable(row == null);
            grid.refresh();
        } finally {
            refreshing = false;
        }
    }

    //  ● Shutdown
    /** Releases the data source when the application stops. */
    @Override
    public void stop() {
        if (DS != null) {
            DS.close();
        }
    }
}
