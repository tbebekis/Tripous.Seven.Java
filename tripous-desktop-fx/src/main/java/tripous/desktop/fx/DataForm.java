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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import tripous.Texts;
import tripous.TypeStore;
import tripous.data.DataModule;
import tripous.data.DataRow;
import tripous.data.DataTableEvent;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;

/** Hosts a module list and a single item page for one data form opening. */
public class DataForm extends AppForm {
    private final List<MemTable> observed = new ArrayList<>();
    private final Consumer<DataTableEvent> tableListener = this::tableChanged;
    private boolean filtersSideBarVisible;

    protected ItemPage itemPage;
    protected boolean listIsDirty;
    protected final TableView<DataRow> grid = new TableView<>();
    protected final SplitPane pnlList = new SplitPane(grid);
    protected final StackPane pnlItem = new StackPane();
    protected final BorderPane pnlSideBar = new BorderPane();
    protected final VBox pnlFilters = new VBox(10);
    protected ToolBar toolBar;
    protected ToolBar selectListToolBar;
    protected ComboBox<SelectDef> cboSelectList;
    protected SqlFilterPanelHandler filterPanelHandler;
    protected Button btnHome;
    protected Button btnList;
    protected Button btnRefreshList;
    protected Button btnFind;
    protected ToggleButton btnToggleIds;
    protected Button btnInsert;
    protected Button btnEdit;
    protected Button btnDelete;
    protected Button btnRefresh;
    protected Button btnSave;
    protected Button btnCancel;
    protected Button btnOK;
    protected Separator sepHome;
    protected Separator sepList;
    protected Separator sepEdit;
    protected Separator sepSave;
    protected Separator sepCancelOK;
    protected Button btnClose;
    protected Button btnExecute;
    protected Button btnClearFilter;
    protected CheckMenuItem mnuToggleFactBoxPane;
    protected MenuItem mnuCopyFactBox;

    //  ● Work tables
    /** Relays completed edits and bulk operations, excluding schema and proposed changes. */
    private void tableChanged(DataTableEvent event) {
        switch (event.kind()) {
            case RowAdded, RowRemoved, ColumnChanged, RowsCleared, ChangesAccepted, ChangesRejected, BatchModified ->
                    itemRowChanged(event);
            default -> { }
        }
    }
    /** Observes the complete tree, including tables without a visible editor. */
    private void observeTables() {
        for (var tbl : dataFormContext().dataSource().itemTable().getTreeAsFlatList()) {
            tbl.addTableListener(tableListener);
            observed.add(tbl);
        }
    }

    //  ● Construction
    /** Builds both panels before the application initialization hooks run. */
    public DataForm() {
        getStyleClass().add("data-form");
        setPadding(new Insets(2));
        grid.setEditable(false);
        grid.setMinWidth(0);
        pnlFilters.setPadding(new Insets(10));
        pnlFilters.getChildren().add(new Label(Texts.L("No Filters")));
        var scroll = UiFactory.createScrollViewer();
        scroll.setContent(pnlFilters);
        pnlSideBar.setCenter(scroll);
        pnlSideBar.setMinWidth(250);
        pnlSideBar.setPrefWidth(250);
        SplitPane.setResizableWithParent(pnlSideBar, false);
        pnlItem.setVisible(false);
        pnlItem.managedProperty().bind(pnlItem.visibleProperty());
        pnlList.managedProperty().bind(pnlList.visibleProperty());
        setCenter(new StackPane(pnlList, pnlItem));
    }

    //  ● Initialization
    /** Initializes the controls once after AppForm has attached the host and definitions. */
    @Override
    protected CompletionStage<Void> start() {
        if (dataFormContext() == null) {
            return CompletableFuture.failedStage(new IllegalStateException("A DataFormContext is required."));
        }
        observeTables();
        createToolBar();
        createSelectListToolBar();
        try {
            createItemPanel();
        } catch (SQLException failure) {
            return CompletableFuture.failedStage(failure);
        }
        filterPanelHandler = new SqlFilterPanelHandler(pnlFilters);
        listIsDirty = true;
        setFiltersSideBarVisible(false);
        return CompletableFuture.completedStage(null);
    }
    /** Lets descendants react to a completed change in the item tree. */
    protected void itemRowChanged(DataTableEvent event) {
    }
    /** Attaches the registered page before binding so custom editors can access their host. */
    protected void createItemPanel() throws SQLException {
        itemPage = TypeStore.createInstance(formDef().itemClassName(), ItemPage.class);
        itemPage.setDataForm(this);
        pnlItem.getChildren().setAll(itemPage);
        itemPage.setReadOnly(isReadOnlyForm());
        itemPage.bind();
        itemPage.applyIdColumnsVisible(btnToggleIds != null && btnToggleIds.isSelected());
    }

    //  ● Main toolbar
    /** Builds the standard groups once. Commands start disabled until their policies are applied. */
    protected boolean createToolBar() {
        if (toolBar != null) {
            return false;
        }
        toolBar = new ToolBar();
        setTop(toolBar.panel());
        btnHome = toolBar.addDropDownButton("application_home.png", Texts.L("Home"), createHomeMenu(), this::homeMenuOpening);
        sepHome = toolBar.addSeparator();
        btnList = toolBar.addButton("table.png", Texts.L("List (F5)"));
        btnRefreshList = toolBar.addButton("table_refresh.png", Texts.L("Refresh List (Ctrl+F5)"));
        btnFind = toolBar.addButton("find.png", Texts.L("Find (Ctrl+F)"));
        btnToggleIds = toolBar.addToggleButton("table_select_row.png", Texts.L("Toggle Ids"));
        sepList = toolBar.addSeparator();
        btnInsert = toolBar.addButton("table_add.png", Texts.L("Insert (Ctrl+Insert)"));
        btnEdit = toolBar.addButton("table_edit.png", Texts.L("Edit (Ctrl+Enter)"));
        btnDelete = toolBar.addButton("table_delete.png", Texts.L("Delete (Ctrl+Delete)"));
        btnRefresh = toolBar.addButton("table_refresh.png", Texts.L("Refresh Item"));
        sepEdit = toolBar.addSeparator();
        btnSave = toolBar.addButton("disk.png", Texts.L("Save (Ctrl+S)"));
        sepSave = toolBar.addSeparator();
        btnCancel = toolBar.addButton("cancel.png", Texts.L("Cancel (Escape)"));
        btnOK = toolBar.addButton("accept.png", Texts.L("OK (Ctrl+Enter)"));
        sepCancelOK = toolBar.addSeparator();
        btnClose = toolBar.addButton("door_out.png", Texts.L("Close"));
        for (var btn : toolBar.getButtons()) {
            btn.setDisable(btn != btnHome || btnHome.getContextMenu() == null);
        }
        return true;
    }
    /** Returns the optional Home menu for this opening. */
    protected ContextMenu createHomeMenu() {
        if (!hasVisibleFactBoxes()) {
            return null;
        }
        var menu = new ContextMenu();
        mnuToggleFactBoxPane = MenuExtensions.addCheckBoxMenuItem(menu.getItems(), Texts.L("Show FactBox"));
        mnuCopyFactBox = MenuExtensions.addMenuItem(menu.getItems(), Texts.L("Copy FactBox"));
        mnuToggleFactBoxPane.setDisable(true);
        mnuCopyFactBox.setDisable(true);
        return menu;
    }
    /** Gives descendants a chance to update or suppress the menu before display. */
    protected boolean homeMenuOpening(ContextMenu menu) {
        updateHomeMenuItems();
        return !menu.getItems().isEmpty();
    }
    /** Reflects the pane state without changing the current item. */
    protected void updateHomeMenuItems() {
        if (mnuToggleFactBoxPane != null) {
            mnuToggleFactBoxPane.setSelected(itemPage != null && pnlItem.isVisible() && itemPage.isFactBoxPaneVisible());
        }
    }
    /** Reports whether the desktop preference allows the form to offer FactBox commands. */
    protected boolean hasVisibleFactBoxes() {
        return Ui.settings().showDataFormFactBoxPane() && moduleDef() != null && formDef() != null;
    }

    //  ● List sidebar
    /** Creates the SELECT picker above the scrollable filter editors. */
    protected void createSelectListToolBar() {
        if (selectListToolBar != null) {
            return;
        }
        selectListToolBar = new ToolBar();
        pnlSideBar.setTop(selectListToolBar.panel());
        cboSelectList = selectListToolBar.addComboBox(moduleDef().selectList(), 0, 150);
        btnExecute = selectListToolBar.addButton("lightning.png", Texts.L("Execute"));
        btnExecute.setDisable(true);
        btnClearFilter = selectListToolBar.addButton("textfield_clear.png", Texts.L("Clear Filter"),
                () -> filterPanelHandler.clear());
    }
    /** Returns whether the list layout includes its filter sidebar. */
    public boolean filtersSideBarVisible() {
        return filtersSideBarVisible;
    }
    /** Removes the divider as well as the sidebar when hidden or restricted to one SELECT. */
    public void setFiltersSideBarVisible(boolean value) {
        boolean visible = value && !isSingleSelect();
        if (visible != filtersSideBarVisible) {
            filtersSideBarVisible = visible;
            if (visible) {
                pnlList.getItems().addFirst(pnlSideBar);
                if (pnlList.getWidth() > 0) {
                    pnlList.setDividerPositions(250 / pnlList.getWidth());
                }
            } else {
                pnlList.getItems().remove(pnlSideBar);
            }
        }
    }

    //  ● Properties
    /** Returns the typed opening context, or null before setup. */
    public DataFormContext dataFormContext() {
        return context() instanceof DataFormContext opening ? opening : null;
    }
    /** Returns the registered form definition. */
    public FormDef formDef() {
        return dataFormContext().formDef();
    }
    /** Returns the module definition of this opening. */
    public ModuleDef moduleDef() {
        return dataFormContext().moduleDef();
    }
    /** Returns the local session, or null when the source is remote. */
    public DataModule module() {
        return dataFormContext().module();
    }
    /** Returns the active item editor, or null before it has been built. */
    public ItemPage itemPage() {
        return itemPage;
    }
    /** Reports whether the list needs loading or refreshing. */
    public boolean listIsDirty() {
        return listIsDirty;
    }
    /** Combines the registered and per-opening restrictions. */
    public boolean isReadOnlyForm() {
        return formDef().isReadOnly() || dataFormContext().forceReadOnly();
    }
    /** Reports whether the definition suppresses alternate SELECT choices. */
    public boolean isSingleSelect() {
        return moduleDef().isSingleSelect();
    }

    //  ● Lifetime
    /** Releases form-owned listeners and controls while leaving the source available to its caller. */
    @Override
    protected void closed() {
        for (var tbl : observed) {
            tbl.removeTableListener(tableListener);
        }
        observed.clear();
        if (btnHome != null && btnHome.getContextMenu() != null) {
            btnHome.getContextMenu().hide();
        }
        if (itemPage != null) {
            itemPage.close();
            pnlItem.getChildren().clear();
        }
        if (selectListToolBar != null) {
            selectListToolBar.setPanel(null);
        }
        if (toolBar != null) {
            toolBar.setPanel(null);
        }
        super.closed();
    }
}
