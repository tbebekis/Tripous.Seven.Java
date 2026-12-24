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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import tripous.Strings;
import tripous.Texts;
import tripous.TypeStore;
import tripous.data.DataMode;
import tripous.data.DataModule;
import tripous.data.DataRow;
import tripous.data.DataTableEvent;
import tripous.data.Db;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;
import tripous.data.SqlFilterDefs;

/** Hosts a module list and a single item page for one data form opening. */
public class DataForm extends AppForm {
    private final List<MemTable> observed = new ArrayList<>();
    private final Consumer<DataTableEvent> tableListener = this::tableChanged;
    private final Map<ButtonBase, DataFormAction> commands = new LinkedHashMap<>();
    private DataFormState formState = DataFormState.None;
    private DataFormAction lastAction = DataFormAction.None;
    private boolean actionInProgress;
    private boolean idColumnsVisible;
    private boolean filtersSideBarVisible;
    private GridBinder listBinder;
    private SelectDef boundSelect;
    private SelectDef filterSelect;

    protected ItemPage itemPage;
    protected boolean listIsDirty;
    protected Object listTargetId;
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

    //  ● Command routing
    /** Completes UI work inline on the application thread, including synchronous startup. */
    private static void onUiThread(Runnable task) {
        if (Platform.isFxApplicationThread()) {
            task.run();
        } else {
            Platform.runLater(task);
        }
    }
    /** Applies opening restrictions before considering different startup row requirements. */
    private boolean allowed(DataFormAction action, boolean starting) {
        if (btnList == null || isDisposed() || isClosing() || isDisabled() || actionInProgress
                || dataFormContext().invalidActions().contains(action)) {
            return false;
        }
        boolean list = formState == DataFormState.List;
        boolean edit = formState == DataFormState.Edit;
        boolean item = edit || formState == DataFormState.Insert;
        return switch (action) {
            case None -> false;
            case Home -> btnHome.getContextMenu() != null && !btnHome.getContextMenu().getItems().isEmpty();
            case List, RefreshList, ToggleIds -> true;
            case Find -> list && moduleDef().useFilters() && !isSingleSelect();
            case Insert -> !isReadOnlyForm() && (starting || list || edit)
                    && (starting && hasPreparedInsert() || !hasChanges());
            case Edit -> starting ? dataFormContext().rowId() != null : list && listCurrentRow() != null;
            case Delete -> list && !isReadOnlyForm() && listCurrentRow() != null;
            case Refresh -> edit && currentRow() != null;
            case Save -> item && !isReadOnlyForm();
            case Cancel -> item || list && isModal();
            case Ok -> list && isModal();
            case Close -> list && !isModal();
        };
    }
    /** Recognizes an insert already prepared by a local caller. */
    private boolean hasPreparedInsert() {
        return module() != null && module().state() == DataMode.Insert;
    }
    /** Holds the guard until both the operation and its completion hook finish. */
    private CompletionStage<Void> dispatch(DataFormAction action) {
        actionInProgress = true;
        boolean remote = module() == null;
        return CompletableFuture.completedStage(null).thenCompose(ignored -> {
            if (remote) {
                setDisable(true);
            }
            updateUi();
            if (executing(action)) {
                return CompletableFuture.<Void>completedStage(null);
            }
            return executeCore(action).thenRunAsync(() -> {
                if (!isDisposed()) {
                    executed(action);
                }
            }, DataForm::onUiThread);
        }).whenCompleteAsync((ignored, failure) -> {
            actionInProgress = false;
            if (remote) {
                setDisable(false);
            }
            updateUi();
        }, DataForm::onUiThread);
    }
    /** Reports whether a shortcut or list gesture started a command. */
    private boolean invokeAction(DataFormAction action) {
        if (!canExecute(action)) {
            return false;
        }
        DesktopExceptionHandler.observe(dispatch(action));
        return true;
    }
    /** Connects a command button and remembers its policy for subsequent updates. */
    private void connect(ButtonBase btn, DataFormAction action) {
        commands.put(btn, action);
        btn.setOnAction(event -> {
            if (btn == btnToggleIds) {
                btnToggleIds.setSelected(idColumnsVisible);
            }
            DesktopExceptionHandler.observe(execute(action));
        });
    }
    /** Ignores double clicks on the header, scroll bars and empty rows. */
    private void listClicked(MouseEvent event) {
        if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
            for (Node node = event.getPickResult().getIntersectedNode(); node != null && node != grid; node = node.getParent()) {
                if (node instanceof TableRow<?> row) {
                    if (!row.isEmpty() && row.getItem() == listCurrentRow() && invokeAction(DataFormAction.Edit)) {
                        event.consume();
                    }
                    break;
                }
            }
        }
    }
    /** Removes hidden controls from toolbar layout as well. */
    private static void showControl(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
    /** Logs statement text only for local queries with SQL logging enabled. */
    private void logListSelect(SelectDef select, int count) {
        if (Ui.settings().showDataFormLog()) {
            String message = "[" + titleText() + "] - List SELECT - Rows: " + count;
            String sql = select.sqlText();
            if (module() != null && Db.settings().logSqlStatements() && sql != null && !sql.isBlank()) {
                message += System.lineSeparator() + sql.stripTrailing();
            }
            LogBox.appendLine(message);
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
        grid.addEventHandler(MouseEvent.MOUSE_CLICKED, this::listClicked);
        grid.getSelectionModel().selectedItemProperty().addListener(observable -> updateUi());
        createToolBar();
        createSelectListToolBar();
        try {
            createItemPanel();
        } catch (SQLException failure) {
            return CompletableFuture.failedStage(failure);
        }
        filterPanelHandler = new SqlFilterPanelHandler(pnlFilters);
        cboSelectList.valueProperty().addListener((property, previous, current) -> {
            if (!isDisposed()) {
                try {
                    selectedSelectChanged();
                } catch (SQLException | RuntimeException failure) {
                    filterPanelHandler.createFilterControls(null);
                    Ui.reportFailure(failure);
                }
            }
        });
        listIsDirty = true;
        setFiltersSideBarVisible(false);
        var action = dataFormContext().startAction();
        if (action != DataFormAction.List && action != DataFormAction.Insert && action != DataFormAction.Edit) {
            updateUi();
            return CompletableFuture.completedStage(null);
        }
        if (!allowed(action, true) || !supportsAction(action)) {
            return CompletableFuture.failedStage(new IllegalStateException("Unavailable startup action: " + action));
        }
        if (action == DataFormAction.Edit) {
            listTargetId = dataFormContext().rowId();
        }
        return dispatch(action);
    }
    /** Lets descendants react to a completed change in the item tree. */
    protected void itemRowChanged(DataTableEvent event) {
        onUiThread(() -> {
            if (!actionInProgress && formState == DataFormState.Edit) {
                updateUi();
            }
        });
    }
    /** Attaches the registered page before binding so custom editors can access their host. */
    protected void createItemPanel() throws SQLException {
        itemPage = TypeStore.createInstance(formDef().itemClassName(), ItemPage.class);
        itemPage.setDataForm(this);
        pnlItem.getChildren().setAll(itemPage);
        itemPage.setReadOnly(isReadOnlyForm());
        itemPage.bind();
        setIdColumnsVisible(idColumnsVisible);
    }

    //  ● Actions
    /** Reports which commands have an installed implementation in this form. */
    protected boolean supportsAction(DataFormAction action) {
        return switch (action) {
            case List, RefreshList, Home, Find, ToggleIds -> true;
            case Insert -> formState == DataFormState.None && hasPreparedInsert();
            default -> false;
        };
    }
    /** Checks the current state, opening restrictions and command availability. */
    public final boolean canExecute(DataFormAction action) {
        return allowed(action, false) && supportsAction(action);
    }
    /** Runs an available command on the JavaFX thread. Blocked requests have no effect. */
    public final CompletionStage<Void> execute(DataFormAction action) {
        checkFxThread();
        return canExecute(action) ? dispatch(action) : CompletableFuture.completedStage(null);
    }
    /** Returns true to veto an action before it starts. */
    protected boolean executing(DataFormAction action) {
        return false;
    }
    /** Records a successfully completed action. */
    protected void executed(DataFormAction action) {
        lastAction = action;
    }
    /** Performs a checked action while the form owns the execution guard. */
    protected CompletionStage<Void> executeCore(DataFormAction action) {
        switch (action) {
            case List -> {
                return executeList();
            }
            case RefreshList -> {
                return executeRefreshList();
            }
            case Home -> setFormState(DataFormState.List);
            case Insert -> setFormState(DataFormState.Insert);
            case Find -> setFiltersSideBarVisible(!filtersSideBarVisible());
            case ToggleIds -> setIdColumnsVisible(!idColumnsVisible);
            default -> throw new UnsupportedOperationException(action.name());
        }
        return CompletableFuture.completedStage(null);
    }
    /** Handles exact shortcuts left unconsumed by the active editor. */
    @Override
    protected boolean processKeyDown(KeyEvent event) {
        if (event.isShiftDown() || event.isAltDown() || event.isMetaDown()) {
            return false;
        }
        if (!event.isControlDown()) {
            return switch (event.getCode()) {
                case F5 -> invokeAction(DataFormAction.List);
                default -> super.processKeyDown(event);
            };
        }
        return switch (event.getCode()) {
            case F5 -> invokeAction(DataFormAction.RefreshList);
            case F -> invokeAction(DataFormAction.Find);
            case INSERT -> invokeAction(DataFormAction.Insert);
            case ENTER -> invokeAction(isModal() && formState == DataFormState.List
                    ? DataFormAction.Ok : DataFormAction.Edit);
            case DELETE -> invokeAction(DataFormAction.Delete);
            case S -> invokeAction(DataFormAction.Save);
            default -> false;
        };
    }
    /** Keeps Escape subject to the same restrictions as the Cancel button. */
    @Override
    protected boolean processEscapeKey() {
        return invokeAction(DataFormAction.Cancel);
    }

    //  ● Form state
    /** Returns the current presentation state. */
    public DataFormState formState() {
        return formState;
    }
    /** Switches panels only on a real transition. */
    protected void setFormState(DataFormState value) {
        if (formState != value) {
            formState = value;
            formStateChanged();
            updateUi();
        }
    }
    /** Focuses the new panel after layout unless another transition has intervened. */
    protected void formStateChanged() {
        var state = formState;
        boolean item = state == DataFormState.Insert || state == DataFormState.Edit;
        pnlList.setVisible(state == DataFormState.List);
        pnlItem.setVisible(item);
        Platform.runLater(() -> {
            if (!isDisposed() && formState == state && state != DataFormState.None) {
                var target = item ? findFirstFocusableControl(pnlItem) : btnRefreshList;
                if (target != null && !target.isDisabled()) {
                    target.requestFocus();
                } else {
                    (item ? pnlItem : grid).requestFocus();
                }
            }
        });
    }
    /** Finds the first visible editor in layout order. */
    @Override
    protected Control findFirstFocusableControl(Parent container) {
        for (var node : container.getChildrenUnmodifiable()) {
            if (node.isVisible() && !node.isDisabled()) {
                if (node instanceof Control control && control.isFocusTraversable()) {
                    return control;
                }
                if (node instanceof Parent parent) {
                    var found = findFirstFocusableControl(parent);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }
    /** Refreshes the command and control policies after state or selection changes. */
    public void updateUi() {
        if (!isDisposed() && btnList != null && itemPage != null) {
            enableCommands();
            enableControls();
        }
    }
    /** Applies visibility separately from command permissions. */
    protected void enableCommands() {
        boolean editable = !isReadOnlyForm();
        showControl(btnFind, moduleDef().useFilters());
        showControl(btnInsert, editable);
        showControl(btnDelete, editable);
        showControl(btnSave, editable);
        showControl(sepSave, editable);
        showControl(btnOK, isModal());
        showControl(btnClose, !isModal());
        commands.forEach((btn, action) -> btn.setDisable(!canExecute(action)));
    }
    /** Keeps the list read-only even when the item permits changes. */
    protected void enableControls() {
        grid.setEditable(false);
        if (itemPage.isReadOnly() != isReadOnlyForm()) {
            itemPage.setReadOnly(isReadOnlyForm());
        }
    }
    /** Returns the current ID column preference. */
    public boolean idColumnsVisible() {
        return idColumnsVisible;
    }
    /** Synchronizes the toolbar, list and item grids with the ID column preference. */
    public void setIdColumnsVisible(boolean value) {
        idColumnsVisible = value;
        if (btnToggleIds != null) {
            btnToggleIds.setSelected(value);
            String hint = Texts.L(value ? "Hide Ids" : "Show Ids");
            btnToggleIds.getTooltip().setText(hint);
            btnToggleIds.setAccessibleText(hint);
        }
        for (var column : grid.getColumns()) {
            if (column.getId() != null && Strings.endsWithText(column.getId(), "Id")
                    && (!(column instanceof GridDisplayColumn display) || !display.definition().hasLookup())) {
                column.setVisible(value);
            }
        }
        if (itemPage != null) {
            itemPage.applyIdColumnsVisible(value);
        }
    }
    /** Returns the last completed action. */
    public DataFormAction lastAction() {
        return lastAction;
    }
    /** Returns the selected list row, if any. */
    public DataRow listCurrentRow() {
        return grid.getSelectionModel().getSelectedItem();
    }
    /** Returns the current master item row. */
    public DataRow currentRow() {
        return dataFormContext().dataSource().itemTable().currentRow();
    }
    /** Checks the whole work tree for pending changes. */
    protected boolean hasChanges() {
        return dataFormContext().dataSource().hasChanges();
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
        commands.put(btnHome, DataFormAction.Home);
        connect(btnList, DataFormAction.List);
        connect(btnRefreshList, DataFormAction.RefreshList);
        connect(btnFind, DataFormAction.Find);
        connect(btnToggleIds, DataFormAction.ToggleIds);
        connect(btnInsert, DataFormAction.Insert);
        connect(btnEdit, DataFormAction.Edit);
        connect(btnDelete, DataFormAction.Delete);
        connect(btnRefresh, DataFormAction.Refresh);
        connect(btnSave, DataFormAction.Save);
        connect(btnCancel, DataFormAction.Cancel);
        connect(btnOK, DataFormAction.Ok);
        connect(btnClose, DataFormAction.Close);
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

    //  ● List operations
    /** Shows a cached list or loads the selected query before switching panels. */
    protected CompletionStage<Void> executeList() {
        var load = listIsDirty ? listSelect() : CompletableFuture.<Void>completedStage(null);
        return load.thenRunAsync(() -> {
            if (!isDisposed()) {
                setFormState(DataFormState.List);
            }
        }, DataForm::onUiThread);
    }
    /** Forces a reload, including when called inside another guarded operation. */
    protected CompletionStage<Void> executeRefreshList() {
        listIsDirty = true;
        return executeList();
    }
    /** Rebuilds the criteria without running the new query. */
    protected void selectedSelectChanged() throws SQLException {
        listIsDirty = true;
        filterSelect = null;
        var select = cboSelectList.getValue();
        SqlFilterDefs filters = null;
        if (select != null && (select.useFilters() || moduleDef().useFilters())) {
            filters = getSavedFilterValues(select, dataFormContext().dataSource().getListFilterDefinitions(select));
        }
        filterPanelHandler.createFilterControls(filters);
        filterSelect = select;
    }
    /** Allows an application to supply saved filter values for the current user. */
    protected SqlFilterDefs getSavedFilterValues(SelectDef select, SqlFilterDefs filters) {
        return filters;
    }
    /** Detaches the old view while the source replaces its list data or schema. */
    protected CompletionStage<Void> listSelect() {
        var select = cboSelectList.getValue();
        if (select == null) {
            return CompletableFuture.completedStage(null);
        }
        if (select != filterSelect) {
            try {
                selectedSelectChanged();
            } catch (SQLException failure) {
                return CompletableFuture.failedStage(failure);
            }
        }
        var filters = filterPanelHandler.collectValues();
        Object target = listTargetId != null ? listTargetId : getCurrentListId();
        var previous = boundSelect;
        unbindListGrid();
        return CompletableFuture.completedStage(null)
                .thenCompose(ignored -> dataFormContext().dataSource().listSelectAsync(select, filters))
                .whenCompleteAsync((count, failure) -> {
                    if (isDisposed()) {
                        return;
                    }
                    bindListGrid(failure != null && previous != null ? previous : select);
                    goToListId(target);
                    if (failure == null) {
                        listTargetId = null;
                        listIsDirty = select != cboSelectList.getValue();
                        logListSelect(select, count);
                    }
                }, DataForm::onUiThread).thenAccept(count -> { });
    }
    /** Binds the current list with the metadata of the query that produced it. */
    protected void bindListGrid(SelectDef select) {
        var tblList = dataFormContext().dataSource().listTable();
        listBinder = GridBinder.bindGrid(grid, tblList.dataView(), select, moduleDef().table());
        boundSelect = select;
        setIdColumnsVisible(idColumnsVisible);
    }
    /** Releases only the form's binding, leaving the source and its view open. */
    protected void unbindListGrid() {
        if (listBinder != null) {
            listBinder.close();
            listBinder = null;
        }
    }
    /** Returns the selected identifier when the query includes the master key. */
    protected Object getCurrentListId() {
        var row = listCurrentRow();
        String key = moduleDef().table().keyField();
        return row != null && row.containsColumn(key) ? row.get(key) : null;
    }
    /** Locates a visible key using table comparison rules, falling back to the first row. */
    protected boolean goToListId(Object id) {
        var tblList = dataFormContext().dataSource().listTable();
        String key = moduleDef().table().keyField();
        var row = id == null || !tblList.containsColumn(key) ? null : tblList.findRow(key, id);
        int index = row == null ? -1 : grid.getItems().indexOf(row);
        if (!grid.getItems().isEmpty()) {
            int target = Math.max(0, index);
            grid.getSelectionModel().clearAndSelect(target);
            grid.scrollTo(target);
        }
        return index >= 0;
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
        connect(btnExecute, DataFormAction.RefreshList);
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
        unbindListGrid();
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
