/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.desktop.common;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import tripous.data.DataRow;
import tripous.data.DataTable;
import tripous.data.JsonSelectFilter;
import tripous.data.JsonSelectFilters;
import tripous.data.SelectViewDef;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.GridBinder;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.SqlFilterPanelHandler;
import tripous.desktop.fx.ToolBar;
import tripous.desktop.fx.TripousDesktopException;

/** Displays a registered query in a read-only workspace tab. */
public final class SelectViewForm extends AppForm {
    /** Opening tag supplied by the local or remote host. Each load transfers a new table to the form. */
    public record Source(SelectViewDef definition, Function<JsonSelectFilters, CompletionStage<DataTable>> load) {
        /** Requires a query definition and its asynchronous loader. */
        public Source {
            Objects.requireNonNull(definition, "definition");
            Objects.requireNonNull(load, "load");
        }
    }

    @FXML private javafx.scene.control.ToolBar pnlToolBar;
    @FXML private SplitPane layout;
    @FXML private VBox sidebar;
    @FXML private VBox filters;
    @FXML private TableView<DataRow> gridResults;
    private Source source;
    private SqlFilterPanelHandler filterPanel;
    private Button btnRefresh;
    private GridBinder binder;
    private DataTable tblResults;
    private double filterWidth;

    //  ● Filters
    /** Restores the last sidebar width after the split pane acquires its initial size. */
    private void restoreWidth() {
        if (layout.getWidth() > 0) {
            layout.setDividerPosition(0, filterWidth / layout.getWidth());
        }
    }
    /** Hides the sidebar without discarding its editors or their values. */
    private void toggleFilters() {
        if (layout.getItems().contains(sidebar)) {
            if (layout.getWidth() > 0) {
                filterWidth = layout.getDividerPositions()[0] * layout.getWidth();
            }
            layout.getItems().remove(sidebar);
        } else {
            layout.getItems().addFirst(sidebar);
            restoreWidth();
        }
    }
    /** Copies the current editor values into the query transfer contract. */
    private JsonSelectFilters collectFilters() {
        var values = new JsonSelectFilters();
        for (var filter : filterPanel.collectValues()) {
            var value = new JsonSelectFilter();
            value.setName(filter.name());
            value.setBoolOp(filter.boolOp().name());
            value.setConditionOp(filter.conditionOp().name());
            value.setValue(filter.value());
            value.setValue2(filter.value2());
            values.add(value);
        }
        return values;
    }

    //  ● Results
    /** Detaches the grid before closing its table. */
    private void clearResults() {
        if (binder != null) {
            binder.close();
            binder = null;
        }
        if (tblResults != null) {
            tblResults.close();
            tblResults = null;
        }
    }
    /** Accepts a fresh result on the JavaFX thread or releases it after closure. */
    private void showResults(DataTable tblNew) {
        Objects.requireNonNull(tblNew, "The query returned no result table.");
        if (isDisposed() || isClosing()) {
            tblNew.close();
            return;
        }
        clearResults();
        tblResults = tblNew;
        binder = GridBinder.bindGrid(gridResults, tblResults.defaultView(), true);
    }
    /** Loads one result at a time and keeps the previous data on query failure. */
    private CompletionStage<Void> refresh() {
        if (btnRefresh.isDisabled() || isDisposed() || isClosing()) {
            return CompletableFuture.completedStage(null);
        }
        btnRefresh.setDisable(true);
        return CompletableFuture.completedFuture(source).thenCompose(item -> item.load().apply(collectFilters()))
                .thenAcceptAsync(this::showResults, Platform::runLater)
                .exceptionallyComposeAsync(failure -> {
                    if (isDisposed() || isClosing()) {
                        return CompletableFuture.completedStage(null);
                    }
                    var cause = failure instanceof CompletionException && failure.getCause() != null
                            ? failure.getCause() : failure;
                    return MessageBox.error(cause.getMessage(), this);
                }, Platform::runLater)
                .whenComplete((result, failure) -> btnRefresh.setDisable(false));
    }

    //  ● Form lifecycle
    /** Builds the toolbar and the optional filter sidebar for this opening. */
    @Override
    protected void formInitialize() {
        super.formInitialize();
        source = (Source) context().tag();
        var loader = new FXMLLoader(SelectViewForm.class.getResource("SelectViewForm.fxml"));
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
        filterPanel = new SqlFilterPanelHandler(filters);
        var select = source.definition().select();
        if (select.useFilters() && !select.filterDefs().isEmpty()) {
            filterPanel.createFilterControls(select.filterDefs());
            filterWidth = sidebar.getPrefWidth();
            layout.widthProperty().addListener((property, previous, width) -> {
                if (previous.doubleValue() == 0 && width.doubleValue() > 0) {
                    restoreWidth();
                }
            });
            toolBar.addButton("find.png", "Toggle Filters", this::toggleFilters).setId("btnToggleFilters");
            var clear = toolBar.addButton("textfield_clear.png", "Clear Filters", () -> {
                filterPanel.clear();
                return refresh();
            });
            clear.setId("btnClearFilters");
            clear.disableProperty().bind(btnRefresh.disableProperty());
        } else {
            layout.getItems().remove(sidebar);
        }
        toolBar.addSeparator();
        toolBar.addButton("door_out.png", "Close", this::closeForm).setId("btnClose");
    }
    /** Loads the initial result. */
    @Override
    protected CompletionStage<Void> start() {
        return refresh();
    }
    /** Releases the grid and current table when the tab closes. */
    @Override
    protected void closed() {
        clearResults();
        super.closed();
    }
}
