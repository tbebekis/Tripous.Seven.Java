/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop.common;

import java.io.IOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.TripousDesktopException;

/** Displays Mini ERP metrics and six read-only views in a workspace tab. */
public final class AppDashboardForm extends AppForm {
    /** Opening tag supplied by the local or remote host. */
    @FunctionalInterface
    public interface Source {
        /** Loads a fresh set of dashboard tables and transfers ownership to the form. */
        CompletionStage<List<DataTable>> load();
    }

    @FXML private javafx.scene.control.ToolBar pnlToolBar;
    @FXML private GridPane pnlMetrics;
    @FXML private TabPane tabDashboard;
    private Button btnRefresh;
    private List<DataTable> tables = List.of();
    private List<GridBinder> binders = List.of();

    //  ● Dashboard content
    /** Requires exactly one named result with the expected columns, even for an empty grid. */
    private static DataTable requireTable(List<DataTable> tables, String name, String... columns) {
        DataTable tblResult = null;
        for (var tbl : tables) {
            if (tbl != null && name.equals(tbl.name())) {
                if (tblResult != null) {
                    throw new TripousDesktopException("Duplicate dashboard table: " + name);
                }
                tblResult = tbl;
            }
        }
        if (tblResult == null) {
            throw new TripousDesktopException("Missing dashboard table: " + name);
        }
        for (String column : columns) {
            if (!tblResult.containsColumn(column)) {
                throw new TripousDesktopException("Missing dashboard column: " + name + "." + column);
            }
        }
        return tblResult;
    }
    /** Builds one card per metric, with a separate amount for each currency in source order. */
    private static List<VBox> createMetrics(DataTable tblMetrics) {
        var cards = new LinkedHashMap<String, VBox>();
        var format = NumberFormat.getNumberInstance();
        format.setMinimumFractionDigits(2);
        format.setMaximumFractionDigits(2);
        for (var row : tblMetrics.rows()) {
            if (!(row.get("Metric") instanceof String name) || Strings.isBlank(name)
                    || !(row.get("Amount") instanceof BigDecimal amount)) {
                throw new TripousDesktopException("Invalid dashboard metric.");
            }
            var card = cards.computeIfAbsent(name, key -> {
                var title = new Label(key);
                title.setStyle("-fx-font-weight: bold;");
                var box = new VBox(4, title);
                box.setMinWidth(160);
                box.setPadding(new Insets(10));
                box.setStyle("-fx-border-color: gray;");
                return box;
            });
            var currency = (String) row.get("Currency");
            var value = new Label(format.format(amount) + (Strings.isBlank(currency) ? "" : " " + currency.stripTrailing()));
            value.setStyle("-fx-font-size: 20px;");
            card.getChildren().add(value);
        }
        if (cards.isEmpty()) {
            throw new TripousDesktopException("Missing dashboard metrics.");
        }
        return List.copyOf(cards.values());
    }
    /** Binds a grid off screen so a failed refresh cannot disturb the current tabs. */
    private static Tab createTab(List<DataTable> tables, List<GridBinder> binders, String name, String title,
                                 String... columns) {
        var tbl = requireTable(tables, name, columns);
        var grid = new TableView<DataRow>();
        grid.setEditable(false);
        binders.add(GridBinder.bindGrid(grid, tbl.defaultView(), true));
        return new Tab(title, grid);
    }
    /** Disconnects the grids before releasing their source tables. */
    private static void release(List<GridBinder> binders, List<DataTable> tables) {
        binders.forEach(GridBinder::close);
        tables.stream().filter(Objects::nonNull).forEach(DataTable::close);
    }
    /** Replaces the visible results only after every card and grid is ready. */
    private void showDashboard(List<DataTable> results) {
        Objects.requireNonNull(results, "Missing dashboard results.");
        if (isDisposed() || isClosing()) {
            release(List.of(), results);
            return;
        }
        var bindings = new ArrayList<GridBinder>();
        List<VBox> cards;
        List<Tab> tabs;
        try {
            cards = createMetrics(requireTable(results, "Metrics", "Metric", "Amount", "Currency"));
            tabs = List.of(
                    createTab(results, bindings, "TopCustomers", "Top Customers",
                            "PartnerCode", "PartnerName", "CurrencyCode", "DocumentCount", "TotalAmount"),
                    createTab(results, bindings, "TopSuppliers", "Top Suppliers",
                            "PartnerCode", "PartnerName", "CurrencyCode", "DocumentCount", "TotalAmount"),
                    createTab(results, bindings, "StockSnapshot", "Stock Snapshot",
                            "ProductCode", "ProductName", "WarehouseCode", "PrimaryQuantity", "TotalCostAmount"),
                    createTab(results, bindings, "InvoiceTotals", "Posted Invoice Totals by Currency",
                            "DocumentType", "CurrencyCode", "DocumentCount", "TotalAmount"),
                    createTab(results, bindings, "StockValue", "Stock Value by Warehouse",
                            "WarehouseCode", "WarehouseName", "StockValue"),
                    createTab(results, bindings, "FinanceBalances", "Finance Balances by Currency",
                            "TradeTypeId", "CurrencyCode", "Balance"));
        } catch (RuntimeException | Error failure) {
            release(bindings, results);
            throw failure;
        }
        int index = tabDashboard.getSelectionModel().getSelectedIndex();
        release(binders, tables);
        tables = results;
        binders = bindings;
        pnlMetrics.getChildren().clear();
        for (int i = 0; i < cards.size(); i++) {
            pnlMetrics.add(cards.get(i), i % 3, i / 3);
        }
        tabDashboard.getTabs().setAll(tabs);
        tabDashboard.getSelectionModel().select(Math.max(0, index));
    }

    //  ● Loading
    /** Serializes refresh requests and handles completion on the JavaFX thread. */
    private CompletionStage<Void> refresh() {
        if (isDisposed() || isClosing() || btnRefresh.isDisabled()) {
            return CompletableFuture.completedStage(null);
        }
        btnRefresh.setDisable(true);
        return CompletableFuture.completedFuture(context().tag()).thenCompose(tag -> ((Source) tag).load())
                .thenAcceptAsync(this::showDashboard, Platform::runLater)
                .exceptionallyComposeAsync(failure -> {
                    if (isDisposed() || isClosing()) {
                        return CompletableFuture.completedStage(null);
                    }
                    var cause = failure instanceof CompletionException && failure.getCause() != null
                            ? failure.getCause() : failure;
                    return MessageBox.error(cause.getMessage(), this);
                }, Platform::runLater)
                .whenComplete((result, failure) -> {
                    if (!isDisposed() && !isClosing()) {
                        btnRefresh.setDisable(false);
                    }
                });
    }

    //  ● Form lifecycle
    /** Loads the layout and wires the workspace commands. */
    @Override
    protected void formInitialize() {
        super.formInitialize();
        var loader = new FXMLLoader(AppDashboardForm.class.getResource("AppDashboardForm.fxml"));
        loader.setRoot(this);
        loader.setController(this);
        try {
            loader.load();
        } catch (IOException failure) {
            throw new TripousDesktopException(failure);
        }
        var toolBar = new ToolBar(pnlToolBar);
        btnRefresh = toolBar.addButton("table_refresh.png", "Refresh", this::refresh);
        btnRefresh.setId("btnRefresh");
        toolBar.addSeparator();
        toolBar.addButton("door_out.png", "Close", this::closeForm).setId("btnClose");
    }
    /** Loads the first dashboard. */
    @Override
    protected CompletionStage<Void> start() {
        return refresh();
    }
    /** Releases the current results when the workspace closes. */
    @Override
    protected void closed() {
        release(binders, tables);
        binders = List.of();
        tables = List.of();
        tabDashboard.getTabs().clear();
        pnlMetrics.getChildren().clear();
        super.closed();
    }
}
