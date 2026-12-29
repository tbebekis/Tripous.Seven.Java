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
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import tripous.Broadcaster;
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
    private static final Object DISCARD_PROMPT = new Object();
    private final List<MemTable> observed = new ArrayList<>();
    private final Consumer<DataTableEvent> tableListener = this::tableChanged;
    private final Map<ButtonBase, DataFormAction> commands = new LinkedHashMap<>();
    private DataFormState formState = DataFormState.None;
    private DataFormAction lastAction = DataFormAction.None;
    private boolean actionInProgress;
    private boolean tabClosePending;
    private boolean idColumnsVisible;
    private boolean filtersSideBarVisible;
    private GridBinder listBinder;
    private boolean listFilterPanelVisible;
    private SelectDef boundSelect;
    private SelectDef filterSelect;
    private long listRevision;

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

    //  ● Form helpers
    /** Preserves invalidations that arrive while a query is in flight. */
    final void invalidateList() {
        listIsDirty = true;
        listRevision++;
    }
    /** Requires a live item pane even when its inspector is temporarily hidden. */
    private boolean hasFactBoxItem() {
        return !isDisposed() && hasVisibleFactBoxes() && itemPage != null && itemPage.hasFactBoxPane()
                && (formState == DataFormState.Insert || formState == DataFormState.Edit);
    }

    //  ● Item focus
    /** Treats compound editors and grids as single stops regardless of their current skin. */
    private static boolean hasFocusChildren(Node node) {
        return !(node instanceof TableView<?> || node instanceof ComboBoxBase<?> || node instanceof TextInputControl);
    }
    /** Finds the first or last live stop without scanning all intermediate controls. */
    private static Node edgeTabStop(Parent container, boolean last) {
        var children = container.getChildrenUnmodifiable();
        for (var node : last ? children.reversed() : children) {
            if (!node.isVisible() || node.isDisabled()) {
                continue;
            }
            if (!last && node.isFocusTraversable()) {
                return node;
            }
            if (node instanceof Parent parent && hasFocusChildren(node)) {
                var stop = edgeTabStop(parent, last);
                if (stop != null) {
                    return stop;
                }
            }
            if (last && node.isFocusTraversable()) {
                return node;
            }
        }
        return null;
    }
    /** Wraps only at the two ends of the item panel. Interior traversal stays with JavaFX. */
    private void cycleItemFocus(KeyEvent event) {
        if (event.getCode() != KeyCode.TAB || event.isControlDown() || event.isAltDown() || event.isMetaDown()
                || isDisposed() || !pnlItem.isVisible() || getScene() == null) {
            return;
        }
        var owner = getScene().getFocusOwner();
        boolean reverse = event.isShiftDown();
        if (owner instanceof ComboBoxBase<?> box && box.isShowing()) {
            return;
        }
        if (owner == null || owner != edgeTabStop(pnlItem, !reverse)) {
            return;
        }
        if (owner instanceof TableView<?> table && GridEditController.handlesTab(table, reverse)) {
            return;
        }
        event.consume();
        edgeTabStop(pnlItem, reverse).requestFocus();
    }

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
        if (btnList == null || isDisposed() || isClosing() || isDisabled() || actionInProgress || tabClosePending
                || dataFormContext().invalidActions().contains(action)) {
            return false;
        }
        boolean list = isInListState();
        boolean edit = formState == DataFormState.Edit;
        boolean item = edit || formState == DataFormState.Insert;
        return switch (action) {
            case None -> false;
            case Home -> btnHome.getContextMenu() != null && !btnHome.getContextMenu().getItems().isEmpty();
            case List, RefreshList, ToggleIds -> true;
            case Find -> list && moduleDef().useFilters() && !isSingleSelect();
            case Insert -> isEditableForm() && (starting || list || edit)
                    && (starting && hasPreparedInsert() || !hasChanges());
            case Edit -> starting ? dataFormContext().rowId() != null : list && listCurrentRow() != null;
            case Delete -> list && isEditableForm() && listCurrentRow() != null;
            case Refresh -> edit && currentRow() != null;
            case Save -> item && isEditableForm();
            case Cancel -> item || list && isModal();
            case Ok -> list && isModal();
            case Close -> list && !isModal();
        };
    }
    /** Recognizes an insert already prepared by a local caller. */
    private boolean hasPreparedInsert() {
        return module() != null && module().state() == DataMode.Insert;
    }
    /** Identifies commands that may need the current editor until the discard decision. */
    private static boolean mayDiscard(DataFormAction action) {
        return switch (action) {
            case List, RefreshList, Cancel, Refresh -> true;
            default -> false;
        };
    }
    /** Holds the guard until both the operation and its completion hook finish. */
    private CompletionStage<Void> dispatch(DataFormAction action) {
        // Insert must not post or replace a draft, even when it parses to the existing value.
        if (action == DataFormAction.Insert && formState == DataFormState.Edit && itemPage.hasPendingEdits()) {
            return CompletableFuture.completedStage(null);
        }
        // A modal question already blocks input. Keep the active editor intact while it is open.
        boolean lockForm = module() == null && !(isModal() && action == DataFormAction.Cancel);
        return runGuarded(lockForm, () -> {
            // Post before disabling a remote form, as disabled editors skip validation.
            if (executing(action) || isDisposed() || action == DataFormAction.Save && !itemPage.applyPendingEdits()) {
                return CompletableFuture.<Void>completedStage(null);
            }
            boolean deferLock = lockForm && !isModal() && mayDiscard(action) && pnlItem.isVisible() && hasItemChanges();
            if (lockForm && !deferLock) {
                setDisable(true);
            }
            return executeCore(action).thenRunAsync(() -> {
                if (!isDisposed()) {
                    executed(action);
                }
            }, DataForm::onUiThread);
        });
    }
    /** Shares the command and tab-close guard with asynchronous Home menu operations. */
    protected final CompletionStage<Void> runHomeAction(Supplier<CompletionStage<Void>> operation) {
        checkFxThread();
        if (!canExecute(DataFormAction.Home)) {
            return CompletableFuture.completedStage(null);
        }
        return runGuarded(true, () -> {
            setDisable(true);
            return operation.get();
        });
    }
    /** Restores command availability even when the operation fails before returning a stage. */
    private CompletionStage<Void> runGuarded(boolean lockForm, Supplier<CompletionStage<Void>> operation) {
        actionInProgress = true;
        return CompletableFuture.completedStage(null).thenCompose(ignored -> {
            updateUi();
            return operation.get();
        }).whenCompleteAsync((ignored, failure) -> {
            actionInProgress = false;
            if (lockForm) {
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
        if (mayDiscard(action) || action == DataFormAction.Insert) {
            btn.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                // JavaFX normally takes focus on press, before the button action checks the draft.
                if (event.getButton() == MouseButton.PRIMARY && btn.isFocusTraversable()
                        && !btn.focusTraversableProperty().isBound() && itemPage != null && itemPage.isFocusWithin()
                        && hasItemChanges()) {
                    btn.setFocusTraversable(false);
                    Platform.runLater(() -> {
                        if (!btn.focusTraversableProperty().isBound()) {
                            btn.setFocusTraversable(true);
                        }
                    });
                }
            });
        }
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
    /** Includes editor drafts that have not yet reached the work tables. */
    protected boolean hasItemChanges() {
        return hasChanges() || itemPage.hasPendingEdits();
    }
    /** Identifies focus loss caused by a discard question instead of navigation. */
    static boolean isConfirmingDiscard(TextInputControl edt) {
        return edt.hasProperties() && edt.getProperties().containsKey(DISCARD_PROMPT);
    }
    /** Keeps the focused editor alive while the user decides whether to discard its draft. */
    CompletionStage<Boolean> confirmDiscard(String question) {
        var focus = getScene() == null ? null : getScene().getFocusOwner();
        TextInputControl edt = focus instanceof DatePicker picker ? picker.getEditor()
                : focus instanceof TextInputControl input ? input : null;
        if (edt == null)
            return confirm(question);
        String draft = edt.getText();
        int anchor = edt.getAnchor();
        int caret = edt.getCaretPosition();
        edt.getProperties().put(DISCARD_PROMPT, true);
        return CompletableFuture.completedStage(null).thenCompose(ignored -> confirm(question))
                .whenCompleteAsync((yes, failure) -> {
                    edt.getProperties().remove(DISCARD_PROMPT);
                    if (!Boolean.TRUE.equals(yes) && !isDisposed() && edt.getScene() == getScene()) {
                        if (!Objects.equals(edt.getText(), draft))
                            edt.setText(draft);
                        focus.requestFocus();
                        edt.selectRange(anchor, caret);
                    }
                }, DataForm::onUiThread);
    }
    /** Discards drafts and rows only after confirmation, keeping the opening alive on refusal. */
    private CompletionStage<Boolean> discardChanges(String question) {
        if ((formState != DataFormState.Insert && formState != DataFormState.Edit) || !hasItemChanges()) {
            return CompletableFuture.completedStage(true);
        }
        var answer = isReadOnlyForm() ? CompletableFuture.completedStage(true) : confirmDiscard(question);
        return answer.thenApplyAsync(yes -> {
            if (!yes || isDisposed()) {
                return false;
            }
            if (module() == null && actionInProgress && !isModal()) {
                setDisable(true);
            }
            itemPage.cancelGridEdits();
            dataFormContext().dataSource().cancel();
            itemPage.refresh();
            return true;
        }, DataForm::onUiThread);
    }
    /** Logs statement text only for local operations with SQL logging enabled. */
    private void uiLog(String message, String sql) {
        if (Ui.settings().showDataFormLog()) {
            if (module() != null && Db.settings().logSqlStatements() && sql != null && !sql.isBlank()) {
                message += System.lineSeparator() + sql.stripTrailing();
            }
            LogBox.appendLine("[" + titleText() + "] - " + message);
        }
    }
    /** Switches away from a cancelled insert even if loading the list fails. */
    private CompletionStage<Void> showList() {
        if (formState == DataFormState.Insert) {
            setFormState(DataFormState.List);
        }
        var load = listIsDirty ? listSelect() : CompletableFuture.<Void>completedStage(null);
        return load.thenRunAsync(() -> {
            if (!isDisposed()) {
                setFormState(DataFormState.List);
            }
        }, DataForm::onUiThread);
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
        pnlItem.addEventFilter(KeyEvent.KEY_PRESSED, this::cycleItemFocus);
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
        invalidateList();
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

    //  ● Item commands
    /** Allows reference dialogs and detail commands only while the host is idle and editing an item. */
    boolean canEditItem() {
        return !actionInProgress && !tabClosePending && !isDisposed() && !isClosing() && !isDisabled()
                && isEditableForm() && (formState == DataFormState.Insert || formState == DataFormState.Edit);
    }
    /** Lets a form veto a detail command without bypassing the page's normal checks. */
    public boolean canExecuteGridCommand(GridCommandContext context) {
        return true;
    }

    //  ● Actions
    /** Reports which commands have an installed implementation in this form. */
    protected boolean supportsAction(DataFormAction action) {
        return switch (action) {
            case List, RefreshList, Home, Find, ToggleIds, Insert, Edit, Delete, Refresh, Save, Cancel, Ok, Close -> true;
            default -> false;
        };
    }
    /** Checks the current state, opening restrictions and command availability. */
    public final boolean canExecute(DataFormAction action) {
        if (!allowed(action, false) || !supportsAction(action)) {
            return false;
        }
        // A descendant can further restrict the primary button after enabling commands.
        for (var entry : commands.entrySet()) {
            if (entry.getValue() == action) {
                return entry.getKey().isVisible() && !entry.getKey().isDisabled();
            }
        }
        return false;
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
            case Ok -> setModalResult(ModalResult.Ok);
            case Close -> closeForm();
            case Home -> setFormState(DataFormState.List);
            case Insert -> {
                return executeInsert();
            }
            case Edit -> {
                Object id = formState == DataFormState.None ? dataFormContext().rowId() : getCurrentListId();
                return id == null ? CompletableFuture.completedStage(null) : executeEdit(id);
            }
            case Delete -> {
                Object id = getCurrentListId();
                return id == null ? CompletableFuture.completedStage(null) : executeDelete(id);
            }
            case Refresh -> {
                return executeRefresh();
            }
            case Save -> {
                return executeSave();
            }
            case Cancel -> {
                return executeCancel();
            }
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
            case ENTER -> invokeAction(isModal() && isInListState()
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
    /** Returns whether the form is presenting the list. */
    public boolean isInListState() {
        return formState() == DataFormState.List;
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
        pnlList.setVisible(isInListState());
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
    /** Recognizes editable fields, including the individual text editors of a LocatorBox. */
    protected boolean isEditableFocusControl(Control control) {
        return control != null && control.isVisible() && control.isFocusTraversable() && !control.isDisabled()
                && (control instanceof TextInputControl input && input.isEditable()
                    || control instanceof ComboBox<?> || control instanceof DatePicker || control instanceof CheckBox);
    }
    /** Finds the first visible editor in layout order. */
    @Override
    protected Control findFirstFocusableControl(Parent container) {
        for (var node : container.getChildrenUnmodifiable()) {
            if (node.isVisible() && !node.isDisabled()) {
                if (node instanceof Control control && isEditableFocusControl(control)) {
                    return control;
                }
                if (node instanceof Parent parent && hasFocusChildren(node)) {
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
        boolean editable = isEditableForm();
        showControl(btnFind, moduleDef().useFilters());
        showControl(btnInsert, editable);
        showControl(btnDelete, editable);
        showControl(btnSave, editable);
        showControl(sepSave, editable);
        showControl(btnOK, isModal());
        showControl(btnClose, !isModal());
        commands.forEach((btn, action) -> btn.setDisable(!allowed(action, false) || !supportsAction(action)));
    }
    /** Keeps the list read-only even when the item permits changes. */
    protected void enableControls() {
        grid.setEditable(false);
        if (itemPage.isReadOnly() != isReadOnlyForm()) {
            itemPage.setReadOnly(isReadOnlyForm());
        }
        if (itemPage.isBindingDone()) {
            for (var info : itemPage.context().topTableUiInfo().detailList()) {
                info.refreshCommands();
            }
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
        // List queries project labels separately, even when the item editor uses a lookup.
        for (var column : grid.getColumns()) {
            if (column.getId() != null && Strings.endsWithText(column.getId(), "Id")) {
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
        mnuToggleFactBoxPane = MenuExtensions.addCheckBoxMenuItem(menu.getItems(), Texts.L("Show FactBox"),
                this::executeToggleFactBoxPane);
        mnuCopyFactBox = MenuExtensions.addMenuItem(menu.getItems(), Texts.L("Copy FactBox"), this::executeCopyFactBox);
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
        boolean available = hasFactBoxItem();
        if (mnuToggleFactBoxPane != null) {
            mnuToggleFactBoxPane.setDisable(!available);
            mnuToggleFactBoxPane.setSelected(available && itemPage.isFactBoxPaneVisible());
        }
        if (mnuCopyFactBox != null) {
            mnuCopyFactBox.setDisable(!available);
        }
    }
    /** Shows or hides the current inspector and synchronizes the Home check mark. */
    protected void executeToggleFactBoxPane() {
        if (hasFactBoxItem()) {
            itemPage.toggleFactBoxPane();
        }
        updateHomeMenuItems();
    }
    /** Copies all available sections without opening the inspector or clearing an empty selection. */
    protected void executeCopyFactBox() {
        if (hasFactBoxItem()) {
            String text = itemPage.getFactBoxText();
            if (!Strings.trim(text).isEmpty()) {
                var content = new ClipboardContent();
                content.putString(text);
                Clipboard.getSystemClipboard().setContent(content);
            }
        }
    }
    /** Reports whether the desktop preference allows the form to offer FactBox commands. */
    protected boolean hasVisibleFactBoxes() {
        return Ui.settings().showDataFormFactBoxPane() && moduleDef() != null && formDef() != null;
    }

    //  ● Item operations
    /** Shows a confirmation owned by this form. */
    protected CompletionStage<Boolean> confirm(String message) {
        // Let JavaFX finish hiding the question before a continuation closes its owner.
        return MessageBox.yesNo(message, this).thenApplyAsync(answer -> answer, Platform::runLater);
    }
    /** Formats the visible code and caption, falling back to the key. */
    protected String getItemLogText(Object id) {
        var row = isInListState() ? listCurrentRow() : currentRow();
        var parts = new ArrayList<String>();
        String field = moduleDef().itemCaptionField();
        if (row != null) {
            if (!"Code".equalsIgnoreCase(field) && row.containsColumn("Code") && row.get("Code") != null) {
                parts.add(row.get("Code").toString());
            }
            if (field != null && !field.isBlank() && row.containsColumn(field) && row.get(field) != null) {
                parts.add(row.get(field).toString());
            }
        }
        return parts.isEmpty() ? (id == null ? Texts.L("Current item") : id.toString()) : String.join(" - ", parts);
    }
    /** Creates a new item or adopts the insert prepared before opening. */
    protected CompletionStage<Void> executeInsert() {
        var operation = formState == DataFormState.None && hasPreparedInsert()
                ? CompletableFuture.<Void>completedStage(null) : dataFormContext().dataSource().insertAsync();
        return operation.thenRunAsync(() -> {
            if (!isDisposed()) {
                setFormState(DataFormState.Insert);
                itemPage.refresh();
            }
        }, DataForm::onUiThread);
    }
    /** Loads the requested row before entering the item panel. */
    protected CompletionStage<Void> executeEdit(Object id) {
        return dataFormContext().dataSource().editAsync(id).thenRunAsync(() -> {
            if (!isDisposed()) {
                setFormState(DataFormState.Edit);
                itemPage.refresh();
                uiLog(Texts.L("Loaded") + " " + getItemLogText(id), null);
            }
        }, DataForm::onUiThread);
    }
    /** Captures the selected key and version together before asking for confirmation. */
    protected CompletionStage<Void> executeDelete(Object id) {
        String field = moduleDef().rowVersionFieldName();
        var row = listCurrentRow();
        String version = field != null && !field.isBlank() && row != null && row.containsColumn(field)
                && Objects.equals(id, getCurrentListId()) ? (String) row.get(field) : null;
        if (moduleDef().requireRowVersionOnDelete() && (version == null || version.isBlank())) {
            return CompletableFuture.failedStage(new IllegalStateException(
                    "Deletion requires '" + field + "' in the selected list row."));
        }
        String text = getItemLogText(id);
        return confirm(Texts.L("Delete item") + ": " + text + "?").thenComposeAsync(yes -> {
            if (!yes || isDisposed()) {
                return CompletableFuture.completedStage(null);
            }
            var source = dataFormContext().dataSource();
            var deletion = version == null ? source.deleteAsync(id) : source.deleteAsync(id, version);
            return deletion.thenComposeAsync(ignored -> {
                if (isDisposed()) {
                    return CompletableFuture.completedStage(null);
                }
                invalidateList();
                String message = Texts.L("Deleted") + " " + text;
                uiLog("DELETE - " + message, module() == null ? null : module().itemTable().sqls().deleteRowSql());
                Ui.successNote(message);
                return isInListState() ? executeRefreshList() : CompletableFuture.completedStage(null);
            }, DataForm::onUiThread);
        }, DataForm::onUiThread);
    }
    /** Supplies the module and committed key for other open forms. */
    protected Map<String, Object> createSavedBroadcasterArgs(Object id, boolean wasInsert) {
        var args = new LinkedHashMap<String, Object>();
        args.put("ModuleName", moduleDef().name());
        args.put("Id", id);
        args.put("WasInsert", wasInsert);
        return args;
    }
    /** Defers the next query until List is requested. */
    @Override
    protected void handleBroadcasterEvent(String eventName, Map<String, Object> args) {
        super.handleBroadcasterEvent(eventName, args);
        if (args != null && (Strings.isSameText(eventName, "DataModule.Saved")
                || Strings.isSameText(eventName, "Document.Posted"))
                && args.get("ModuleName") instanceof String name && Strings.isSameText(name, moduleDef().name())) {
            invalidateList();
        }
    }
    /** Commits posted values without reselecting and restores the active detail cells. */
    protected CompletionStage<Void> executeSave() {
        boolean inserting = formState == DataFormState.Insert;
        var selection = itemPage.captureDetailGridSelection();
        var source = dataFormContext().dataSource();
        return source.commitAsync().thenRunAsync(() -> {
            Object id = source.lastCommittedId();
            if (!isDisposed()) {
                invalidateList();
                listTargetId = id;
            }
            try {
                Broadcaster.send("DataModule.Saved", this, createSavedBroadcasterArgs(id, inserting));
            } catch (RuntimeException failure) {
                String detail = Strings.trim(failure.getMessage());
                Ui.warningNote(Texts.L("The item was saved, but the save notification failed.")
                        + (detail.isEmpty() ? "" : " " + detail));
            }
            if (!isDisposed()) {
                setFormState(DataFormState.Edit);
                itemPage.refresh();
                itemPage.restoreDetailGridSelection(selection);
                String message = Texts.L("Saved") + " " + getItemLogText(listTargetId);
                var sqls = module() == null ? null : module().itemTable().sqls();
                uiLog((inserting ? "INSERT" : "UPDATE") + " - " + message,
                        sqls == null ? null : inserting ? sqls.insertRowSql() : sqls.updateRowSql());
                Ui.successNote(message);
            }
        }, DataForm::onUiThread);
    }
    /** Reloads the current key only after the user permits discarding edits. */
    protected CompletionStage<Void> executeRefresh() {
        Object id = currentRow().get(moduleDef().table().keyField());
        return discardChanges(Texts.L("Cancel changes and refresh the current item?")).thenComposeAsync(yes -> {
            if (!yes || isDisposed()) {
                return CompletableFuture.completedStage(null);
            }
            return dataFormContext().dataSource().editAsync(id).thenRunAsync(() -> {
                if (!isDisposed()) {
                    invalidateList();
                    itemPage.refresh();
                    uiLog(Texts.L("Refreshed") + " " + getItemLogText(id), null);
                }
            }, DataForm::onUiThread);
        }, DataForm::onUiThread);
    }
    /** Keeps a reverted edit open and returns a cancelled nonmodal insert to the list. */
    protected CompletionStage<Void> executeCancel() {
        if (isInListState()) {
            setModalResult(ModalResult.Cancel);
            return CompletableFuture.completedStage(null);
        }
        boolean returnToList = formState == DataFormState.Insert || !hasItemChanges();
        return executeCancelEdit().thenComposeAsync(yes -> {
            if (yes && !isDisposed()) {
                if (isModal()) {
                    setModalResult(ModalResult.Cancel);
                } else if (returnToList) {
                    return showList();
                }
            }
            return CompletableFuture.completedStage(null);
        }, DataForm::onUiThread);
    }
    /** Checks whether the user allows leaving the current item. */
    protected CompletionStage<Boolean> executeCancelEdit() {
        return discardChanges(Texts.L("Cancel changes?"));
    }

    //  ● List operations
    /** Confirms loss of item edits before displaying or refreshing the list. */
    protected CompletionStage<Void> executeList() {
        if (formState != DataFormState.Insert && formState != DataFormState.Edit) {
            return showList();
        }
        return executeCancelEdit().thenComposeAsync(yes -> yes && !isDisposed()
                ? showList() : CompletableFuture.completedStage(null), DataForm::onUiThread);
    }
    /** Forces a reload, including when called inside another guarded operation. */
    protected CompletionStage<Void> executeRefreshList() {
        invalidateList();
        return executeList();
    }
    /** Rebuilds the criteria without running the new query. */
    protected void selectedSelectChanged() throws SQLException {
        invalidateList();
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
        Object previousId = getCurrentListId();
        Object target = listTargetId != null ? listTargetId : previousId;
        long revision = listRevision;
        var previous = boundSelect;
        unbindListGrid();
        return CompletableFuture.completedStage(null)
                .thenCompose(ignored -> dataFormContext().dataSource().listSelectAsync(select, filters))
                .whenCompleteAsync((count, failure) -> {
                    if (isDisposed()) {
                        return;
                    }
                    if (failure != null) {
                        // The pending target belongs to the next successful query.
                        invalidateList();
                        bindListGrid(previous);
                        goToListId(previousId);
                        return;
                    }
                    bindListGrid(select);
                    goToListId(target);
                    listTargetId = null;
                    listIsDirty = revision != listRevision || select != cboSelectList.getValue();
                    uiLog("List SELECT - Rows: " + count, select.sqlText());
                }, DataForm::onUiThread).thenAccept(count -> { });
    }
    /** Binds the current list with the metadata of the query that produced it. */
    protected void bindListGrid(SelectDef select) {
        var tblList = dataFormContext().dataSource().listTable();
        listBinder = GridBinder.bindGrid(grid, tblList.dataView(), select, moduleDef().table());
        listBinder.setFilterPanelVisible(listFilterPanelVisible);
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

    //  ● List filters
    /** Reports the per-opening column filter setting for the list grid. */
    public boolean isListFilterPanelVisible() {
        return listFilterPanelVisible;
    }
    /** Applies optional local column filters to the list grid across query bindings. */
    public void setListFilterPanelVisible(boolean value) {
        if (listBinder != null) {
            listBinder.setFilterPanelVisible(value);
        }
        listFilterPanelVisible = value;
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
    /** Returns whether the form and its opening allow editing. */
    public final boolean isEditableForm() {
        return !isReadOnlyForm();
    }
    /** Reports whether the definition suppresses alternate SELECT choices. */
    public boolean isSingleSelect() {
        return moduleDef().isSingleSelect();
    }
    /** Checks the underlying list table before view filters, including an absent list before setup. */
    public final boolean isListEmpty() {
        var opening = dataFormContext();
        var source = opening == null ? null : opening.dataSource();
        var tblList = source == null ? null : source.listTable();
        return tblList == null || tblList.rowCount() == 0;
    }

    //  ● Closing
    /** Routes modal X through Cancel and serializes tab prompts with other commands. */
    @Override
    CompletionStage<Boolean> requestUserClose() {
        if (actionInProgress || tabClosePending || isDisposed() || isClosing() || !closableByUser()) {
            return CompletableFuture.completedStage(false);
        }
        if (isModal()) {
            return execute(DataFormAction.Cancel).thenApply(ignored -> isDisposed());
        }
        if (itemPage == null || !hasItemChanges()) {
            return super.requestUserClose();
        }
        var tab = parentTabPage();
        var pager = parentTabControl();
        tabClosePending = true;
        return CompletableFuture.completedStage(null).thenCompose(ignored -> {
            updateUi();
            return confirmDiscard(Texts.L("Close") + " “" + titleText() + "” "
                    + Texts.L("and discard its unsaved changes?"));
        }).thenApplyAsync(yes -> yes && !isDisposed() && closableByUser() && tab != null
                && tab.getTabPane() == pager && tab.getContent() == this && closeForm(), DataForm::onUiThread)
                .whenCompleteAsync((closed, failure) -> {
                    tabClosePending = false;
                    updateUi();
                }, DataForm::onUiThread);
    }
    /** Publishes only an accepted modal result, preferring the user's latest selection. */
    @Override
    protected void passResultBack() {
        if (isModal() && modalResult() == ModalResult.Ok) {
            Object id = getCurrentListId();
            dataFormContext().setResultData(id != null ? id : dataFormContext().dataSource().lastCommittedId());
        }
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
