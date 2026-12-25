/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import javafx.beans.binding.Bindings;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import tripous.data.DataRow;
import tripous.data.MemTable;
import tripous.data.TableDef;

/** Describes a detail grid and its immediate master definition. */
public class UiDetailTableInfo {
    private TableDef tableDef;
    private MemTable tbl;
    private TableDef parentTableDef;
    private TableView<DataRow> grid;
    private GridBinder gridBinder;
    private IRegistryItemFinder finder = StaticRegistryItemFinder.INSTANCE;
    private IDetailReferenceSource references;
    private DetailGridCommands commands;
    private ToolBar toolBar;
    private BorderPane host;
    private boolean restoreToolBar;

    //  ● Construction
    /** Creates an empty entry for UiItemInfo to populate. */
    public UiDetailTableInfo() {
    }

    //  ● Reference services
    /** Carries the opening's services through layout and grid replacement. */
    void setReferenceServices(IRegistryItemFinder finder, IDetailReferenceSource references) {
        this.finder = finder;
        this.references = references;
    }
    /** Resolves definitions without falling back to another opening. */
    IRegistryItemFinder registryFinder() {
        return finder;
    }
    /** Returns the optional provider for field-specific remote data. */
    IDetailReferenceSource detailReferences() {
        return references;
    }

    //  ● Properties
    /** Returns the table definition. */
    public TableDef tableDef() {
        return tableDef;
    }
    /** Sets the table definition. */
    public void setTableDef(TableDef value) {
        tableDef = value;
    }
    /** Returns the item table. */
    public MemTable table() {
        return tbl;
    }
    /** Sets the item table. */
    public void setTable(MemTable value) {
        tbl = value;
    }
    /** Returns the immediate master definition. */
    public TableDef parentTableDef() {
        return parentTableDef;
    }
    /** Sets the immediate master definition. */
    public void setParentTableDef(TableDef value) {
        parentTableDef = value;
    }
    /** Returns the detail grid. */
    public TableView<DataRow> grid() {
        return grid;
    }
    /** Replacing a generated grid detaches its view without closing the work table. */
    public void setGrid(TableView<DataRow> value) {
        if (grid != value) {
            if (commands != null) {
                commands.close();
                commands = null;
            }
            if (toolBar != null) {
                host.topProperty().unbind();
                host.setTop(null);
                host = null;
                toolBar.setPanel(null);
                toolBar = null;
                restoreToolBar = false;
            }
            if (gridBinder != null) {
                gridBinder.close();
                gridBinder = null;
            }
            grid = value;
        }
    }
    /** Returns the generated grid binding, or null before layout or after disposal. */
    public GridBinder gridBinder() {
        return gridBinder;
    }
    /** Returns the generated detail toolbar, or null before layout and after disposal. */
    public ToolBar toolBar() {
        return toolBar;
    }
    /** Shows the toolbar only while it contains controls, including application-supplied items. */
    void attachToolBar(BorderPane panel, ToolBar bar) {
        host = panel;
        toolBar = bar;
        host.topProperty().bind(Bindings.when(Bindings.isEmpty(bar.panel().getItems()))
                .then((Node) null).otherwise(bar.panel()));
    }
    /** Hides the toolbar only for the lifetime of a grid lock. */
    void updateToolBarVisibility() {
        if (toolBar != null && !grid.isEditable() && toolBar.isVisible()) {
            restoreToolBar = true;
            toolBar.setVisible(false);
        } else if (restoreToolBar && grid.isEditable()) {
            restoreToolBar = false;
            toolBar.setVisible(true);
        }
    }
    /** Retains toolbar and shortcut subscriptions for the current grid. */
    void attachCommands(DetailGridCommands value) {
        commands = value;
    }
    /** Rechecks the form's restrictions without rebuilding the toolbar. */
    void refreshCommands() {
        if (commands != null) {
            commands.refresh();
        }
    }
    /** Publishes a fully initialized grid together with its binding. */
    void attachGrid(TableView<DataRow> value, GridBinder binder) {
        setGrid(value);
        gridBinder = binder;
    }
}
