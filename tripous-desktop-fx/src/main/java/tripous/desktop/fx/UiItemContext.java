/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import tripous.data.DataModule;
import tripous.data.DataRow;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.IDataModule;
import tripous.data.ModuleDef;
import tripous.data.TableDef;

/** Shares item page metadata and owns the field binders for one opening. */
public class UiItemContext implements AutoCloseable {
    /** Creates and binds an editor, allowing lookups to load their data. */
    @FunctionalInterface
    public interface ICreateEditor {
        /** Returns the editor for the specified field. */
        Node create(FieldDef field, ItemBinder binder) throws SQLException;
    }

    private final List<ItemBinder> binders = new ArrayList<>();
    private final List<ItemBinder> binderView = Collections.unmodifiableList(binders);
    private DataModule module;
    private ModuleDef moduleDef;
    private IDataModule source;
    private IRegistryItemFinder registryFinder = StaticRegistryItemFinder.INSTANCE;
    private UiTableInfo topTableUiInfo;
    private Node parentControl;
    private ICreateEditor createEditorFunc;
    private int columnCount = 2;
    private IGridHandler gridHandler;
    private final ObjectProperty<GridCommandContext> pendingCommand = new SimpleObjectProperty<>();
    private Runnable detachPage;
    private boolean closed;

    //  ● State
    /** Requires a live data source for binder operations. */
    private void checkBound() {
        if (source == null) {
            throw new IllegalStateException("The item context has no active data source.");
        }
    }

    //  ● Construction
    /** Creates an unbound context with two visual columns. */
    public UiItemContext() {
    }

    //  ● Data binding
    /** Connects a local module using its own definition. */
    public void setModule(DataModule value) {
        setModule(value, StaticRegistryItemFinder.INSTANCE);
    }
    /** Keeps a local session and its opening-specific reference definitions together. */
    void setModule(DataModule value, IRegistryItemFinder finder) {
        bindDataSource(value.moduleDef(), value, finder);
        module = value;
    }
    /** Uses the application registries for an ordinary desktop opening. */
    public void bindDataSource(ModuleDef definition, IDataModule dataSource) {
        bindDataSource(definition, dataSource, StaticRegistryItemFinder.INSTANCE);
    }
    /** Resolves visible tables once and shares the supplied finder across the page's binders. */
    public void bindDataSource(ModuleDef definition, IDataModule dataSource, IRegistryItemFinder finder) {
        if (closed) {
            throw new IllegalStateException("The item context is closed.");
        }
        if (source != null) {
            throw new TripousDesktopException("The item context is already bound.");
        }
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(finder, "finder");
        var root = UiItemInfo.createTopTableUiInfo(definition.table(), dataSource);
        binders.add(new ItemBinder(root.table().dataView(), finder));
        registryFinder = finder;
        moduleDef = definition;
        source = dataSource;
        topTableUiInfo = root;
        for (var info : root.detailList()) {
            info.setReferenceServices(finder, detailReferences());
        }
    }
    /** Returns the table's existing work view, including its current position. */
    public DataView getRowProvider(TableDef definition) {
        checkBound();
        return source.getTable(definition.name()).dataView();
    }
    /** Creates a binder for a one-to-one table and registers it for cleanup. */
    public ItemBinder createOneToOneBinder(TableDef definition) {
        var binder = new ItemBinder(getRowProvider(definition), registryFinder);
        binders.add(binder);
        return binder;
    }
    /** Removes a secondary binder when its field layout could not be completed. */
    void releaseOneToOneBinder(ItemBinder binder) {
        if (binder != itemBinder() && binders.remove(binder)) {
            binder.close();
        }
    }
    /** Returns the primary binder of the active context. */
    public ItemBinder itemBinder() {
        checkBound();
        return binders.getFirst();
    }
    /** Returns all owned binders in creation order, with the primary binder first. */
    public List<ItemBinder> binders() {
        return binderView;
    }
    /** Returns the current master row or null when the view is empty. */
    public DataRow currentRow() {
        return itemBinder().currentRow();
    }

    //  ● Properties
    /** Returns the definition finder for this opening. */
    public IRegistryItemFinder registryFinder() {
        return registryFinder;
    }
    /** Returns the active source's optional reference service, or null for local bindings. */
    public IDetailReferenceSource detailReferences() {
        return source instanceof IDetailReferenceSource references ? references : null;
    }
    /** Returns the local module assigned with setModule, if any. */
    public DataModule module() {
        return module;
    }
    /** Returns the active module definition. */
    public ModuleDef moduleDef() {
        return moduleDef;
    }
    /** Returns the root table description. */
    public UiTableInfo topTableUiInfo() {
        return topTableUiInfo;
    }
    /** Returns the parent node for this layout. */
    public Node parentControl() {
        return parentControl;
    }
    /** Sets the parent node for this layout. */
    public void setParentControl(Node value) {
        parentControl = value;
    }
    /** Returns the requested number of visual columns. */
    public int columnCount() {
        return columnCount;
    }
    /** Limits the layout to one through three columns. */
    public void setColumnCount(int value) {
        columnCount = UiItemPage.normalizeColumnCount(value);
    }
    /** Returns the page's editor callback. */
    public ICreateEditor createEditorFunc() {
        return createEditorFunc;
    }
    /** Assigns the page's editor callback. */
    public void setCreateEditorFunc(ICreateEditor value) {
        createEditorFunc = value;
    }

    //  ● Grid commands
    /** Returns the handler used when generating detail toolbars. */
    public IGridHandler gridHandler() {
        return gridHandler;
    }
    /** Supplies the handler before the detail layout is built. */
    public void setGridHandler(IGridHandler value) {
        gridHandler = value;
    }
    /** Shares the pending operation across all detail levels of this page. */
    ObjectProperty<GridCommandContext> pendingCommand() {
        return pendingCommand;
    }
    /** Blocks additional commands and form commits while a detail operation is pending. */
    boolean gridBusy() {
        return pendingCommand.get() != null;
    }
    /** Returns the active source for both local and asynchronous detail insertion. */
    IDataModule dataSource() {
        checkBound();
        return source;
    }

    //  ● Lifetime
    /** Registers cleanup for the page subscriptions that share this context's lifetime. */
    void setDetachPage(Runnable value) {
        detachPage = value;
    }
    /** Detaches generated grids in reverse order, keeping the underlying work views open. */
    void releaseDetailGrids() {
        if (topTableUiInfo != null) {
            for (var info : topTableUiInfo.detailList().reversed()) {
                info.setGrid(null);
            }
        }
    }
    /** Releases all binders and UI references. The caller retains the module and its views. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        gridHandler = null;
        source = null;
        registryFinder = StaticRegistryItemFinder.INSTANCE;
        module = null;
        moduleDef = null;
        releaseDetailGrids();
        if (topTableUiInfo != null) {
            for (var info : topTableUiInfo.detailList()) {
                info.setReferenceServices(StaticRegistryItemFinder.INSTANCE, null);
            }
        }
        topTableUiInfo = null;
        parentControl = null;
        createEditorFunc = null;
        for (var binder : binders.reversed()) {
            binder.close();
        }
        binders.clear();
        if (detachPage != null) {
            detachPage.run();
            detachPage = null;
        }
    }
}
