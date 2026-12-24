/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import tripous.Strings;
import tripous.Texts;
import tripous.data.DataColumn;
import tripous.data.DataMode;
import tripous.data.DataModule;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.LookupItem;

/** Hosts an item layout and supplies its overridable editor factory. */
public class ItemPage extends BorderPane implements IGridHandler, ReferenceContextMenuHost, AutoCloseable {
    /** Captures a visible row index and a stable column identifier across a reload. */
    public record DetailGridSelection(int rowIndex, String columnId) {
    }

    private final UiItemContext context = new UiItemContext();
    private final List<Consumer<DataView.PositionChangedArgs>> changing = new ArrayList<>();
    private final List<Consumer<DataView.PositionChangedArgs>> changed = new ArrayList<>();
    private final Predicate<DataView.PositionChangedArgs> beforeChange = this::currentRowChanging;
    private final Consumer<DataView.PositionChangedArgs> afterChange = this::currentRowChanged;
    private DataView dsMaster;
    private boolean readOnly;
    private FormDef formDef;
    private boolean binding;
    private boolean closed;

    //  ● Reference editors
    /** Leaves permanently locked field editors without a menu. */
    private void attachReferenceMenu(FieldDef field, Binding binding) {
        if (!field.isReadOnly() && !field.isReadOnlyUI()) {
            createReferenceContextMenu().initialize(this, binding);
        }
    }
    /** Checks the original editor and its owner after an asynchronous reload. */
    private boolean acceptsReload(ReferenceMenuCommandContext command, IDetailReferenceSource provider) {
        if (!isBindingDone() || context.detailReferences() != provider || !command.isCurrent()
                || !isShowingEditor(command.caller()) || !canExecute(command)) {
            return false;
        }
        var target = command.menu().target();
        if (target.binding() instanceof GridBinder gridBinder) {
            return context.topTableUiInfo().detailList().stream().anyMatch(info ->
                    info.gridBinder() == gridBinder && gridBinder.isBoundTo(info.grid(), target.DS()));
        }
        return binders().stream().anyMatch(binder -> binder.dataSource() == target.DS()
                && binder.bindings().contains(target.binding()));
    }
    /** Returns to JavaFX before checking the page or changing choices. */
    private CompletionStage<Void> reloadRemote(ReferenceMenuCommandContext command, IDetailReferenceSource provider) {
        return provider.reloadLookupAsync(command.field()).handleAsync((source, failure) -> {
            if (acceptsReload(command, provider)) {
                if (failure != null) {
                    throw new CompletionException(failure);
                }
                command.menu().target().refresh().accept(Objects.requireNonNull(source, "Missing reloaded lookup"));
            }
            return null;
        }, Platform::runLater);
    }

    //  ● Page lifetime
    /** Relays the proposed change without adding another veto to the data view. */
    private boolean currentRowChanging(DataView.PositionChangedArgs args) {
        for (var listener : List.copyOf(changing)) {
            listener.accept(args);
        }
        return true;
    }
    /** Notifies the host after the field editors have followed the new master row. */
    private void currentRowChanged(DataView.PositionChangedArgs args) {
        for (var listener : List.copyOf(changed)) {
            listener.accept(args);
        }
    }
    /** Removes the page's view subscriptions and releases the generated controls. */
    private void detachPage() {
        closed = true;
        if (dsMaster != null) {
            dsMaster.removePositionChangingListener(beforeChange);
            dsMaster.removePositionListener(afterChange);
            dsMaster = null;
        }
        changing.clear();
        changed.clear();
        setCenter(null);
    }
    /** Applies the current host policy without replacing field or grid bindings. */
    private void updateReadOnly(boolean inserting) {
        for (var binder : binders()) {
            binder.setPageReadOnly(readOnly, inserting);
        }
        for (var info : context.topTableUiInfo().detailList()) {
            if (info.gridBinder() != null) {
                info.gridBinder().setPageReadOnly(readOnly, inserting);
                info.updateToolBarVisibility();
            }
        }
    }
    /** Restores parent rows before selecting any dependent rows. */
    private void restoreSelections(Map<TableView<DataRow>, DetailGridSelection> selections) {
        if (closed) {
            return;
        }
        for (var info : context.topTableUiInfo().detailList()) {
            var grid = info.grid();
            if (grid == null || grid.getEditingCell() != null) {
                continue;
            }
            var selection = selections.get(grid);
            if (selection == null || selection.rowIndex() < 0 || grid.getItems().isEmpty()) {
                continue;
            }
            var columns = grid.getVisibleLeafColumns();
            int index = 0;
            for (int i = 0; i < columns.size(); i++) {
                if (Strings.isSameText(columns.get(i).getId(), selection.columnId())) {
                    index = i;
                    break;
                }
            }
            GridEditController.select(grid, selection.rowIndex(), index);
        }
    }

    //  ● Editor helpers
    /** Preserves the work column's numeric storage type, including long keys. */
    @SuppressWarnings("unchecked")
    private static TextField createNumberEditor(FieldDef field, ItemBinder binder, DataColumn<?> col) {
        if (!Number.class.isAssignableFrom(col.type())) {
            throw new IllegalArgumentException("Expected a numeric column for " + field.name());
        }
        var edt = new TextField();
        edt.setAlignment(Pos.CENTER_RIGHT);
        binder.bindNumber(edt, (DataColumn<? extends Number>) col, Locale.getDefault(Locale.Category.FORMAT), field);
        return edt;
    }
    /** Binds one logical timestamp even when its parts have separate editors. */
    private static Region createDateTimeEditor(FieldDef field, ItemBinder binder, DataColumn<LocalDateTime> col) {
        return switch (field.dateTimeDisplayMode()) {
            case Default, TimeOnly -> {
                var edt = new TextField();
                binder.bindDateTime(edt, col, field);
                yield edt;
            }
            case DateOnly -> {
                var picker = new DatePicker();
                binder.bindDateTime(picker, col, field);
                yield picker;
            }
            case SeparateDateAndTime -> {
                var picker = new DatePicker();
                picker.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(picker, Priority.ALWAYS);
                var edtTime = new TextField();
                edtTime.setPrefColumnCount(8);
                binder.bindDateTime(picker, edtTime, col, field);
                yield new HBox(6, picker, edtTime);
            }
        };
    }

    //  ● Grid helpers
    /** Runs local completions immediately and marshals remote completions to JavaFX. */
    static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }
    /** Rejects commands retained after the page or the originating grid was replaced. */
    private boolean isCurrent(GridCommandContext target) {
        return target instanceof DetailGridCommandContext detail && detail.itemContext() == context
                && detail.detailInfo().grid() == target.grid() && detail.detailInfo().table() == target.table()
                && detail.detailInfo().gridBinder() != null && context.gridHandler() == this;
    }
    /** Checks visibility through the entire parent chain, including tabs and the host page. */
    private boolean isShowingEditor(Node editor) {
        var scene = getScene();
        if (scene == null || scene != editor.getScene() || scene.getWindow() == null || !scene.getWindow().isShowing()) {
            return false;
        }
        boolean foundPage = false;
        for (Node node = editor; node != null; node = node.getParent()) {
            if (!node.isVisible()) {
                return false;
            }
            foundPage |= node == this;
        }
        return foundPage;
    }
    /** Restores keyboard navigation after the work view has applied its filter and sort. */
    private void selectRow(GridCommandContext target, DataRow row, BooleanSupplier active) {
        if (!active.getAsBoolean()) {
            return;
        }
        var grid = target.grid();
        if (row != null && target.table().dataView().rows().contains(row) && target.table().trySetCurrentRow(row)) {
            grid.scrollTo(row);
        }
        Ui.post(() -> {
            if (active.getAsBoolean()) {
                grid.requestFocus();
            }
        });
    }

    //  ● Construction
    /** Connects the layout callback without opening a data source. */
    public ItemPage() {
        context.setDetachPage(this::detachPage);
        context.setGridHandler(this);
        context.setCreateEditorFunc(this::createEditor);
    }

    //  ● Data binding
    /** Builds the page from its connected context using the application's preferred column count. */
    public void bind() throws SQLException {
        bind(Ui.settings().formColumnCount());
    }
    /** Builds a single scrollable form or a master section with recursive detail grids once. */
    public void bind(int columnCount) throws SQLException {
        if (closed || binding || isBindingDone()) {
            throw new IllegalStateException("The item page is closed or already bound.");
        }
        var ds = itemBinder().dataSource();
        binding = true;
        try {
            boolean inserting = isInsertMode();
            context.setColumnCount(columnCount);
            Region content;
            if (context.topTableUiInfo().detailList().isEmpty()) {
                var scroll = UiFactory.createScrollViewer();
                var panel = UiFactory.createStackPanel();
                panel.setMinWidth(0);
                scroll.setContent(panel);
                context.setParentControl(panel);
                UiItemPage.createSinglePageLayout(context);
                content = scroll;
            } else {
                var panel = new BorderPane();
                context.setParentControl(panel);
                UiItemPage.createTabbedTopLayout(context);
                content = panel;
            }
            updateReadOnly(inserting);
            setCenter(content);
            dsMaster = ds;
            dsMaster.addPositionChangingListener(beforeChange);
            dsMaster.addPositionListener(afterChange);
        } finally {
            binding = false;
            if (!isBindingDone()) {
                context.setParentControl(null);
            }
        }
    }
    /** Returns whether the page has an active generated layout. */
    public boolean isBindingDone() {
        return dsMaster != null;
    }
    /** Returns the primary field binder for the connected source. */
    public ItemBinder itemBinder() {
        return context.itemBinder();
    }
    /** Returns all field binders in creation order, including one-to-one sections. */
    public List<ItemBinder> binders() {
        return context.binders();
    }
    /** Returns the current master row, or null when the view is empty. */
    public DataRow currentRow() {
        return context.currentRow();
    }
    /** Reloads fields from the work views and reapplies the current edit mode. */
    public void refresh() {
        if (!isBindingDone()) {
            return;
        }
        updateReadOnly(isInsertMode());
        for (var binder : binders()) {
            binder.refresh();
        }
    }
    /** Validates and posts field and grid drafts, stopping at the first rejection. */
    public boolean applyPendingEdits() {
        if (!isBindingDone() || context.gridBusy()) {
            return false;
        }
        for (var binder : binders()) {
            if (!binder.applyPendingEdits()) {
                return false;
            }
        }
        for (var info : context.topTableUiInfo().detailList()) {
            if (info.gridBinder() != null && !info.gridBinder().applyPendingEdits()) {
                return false;
            }
        }
        return true;
    }

    //  ● Reference commands
    /** Supplies the menu factory before the page generates its editors. */
    public void setFormDef(FormDef value) {
        if (closed || binding || isBindingDone()) {
            throw new IllegalStateException("Set the form definition before binding.");
        }
        formDef = value;
    }
    /** Returns the optional form definition supplied by the host. */
    public FormDef formDef() {
        return formDef;
    }
    /** Creates one menu per bound control or active cell editor. */
    @Override
    public ReferenceContextMenu createReferenceContextMenu() {
        return formDef == null ? new ReferenceContextMenu() : formDef.createReferenceContextMenu();
    }
    /** Restricts menus to available editors on an unlocked page. */
    @Override
    public boolean canOpenRefContextMenu(ReferenceContextMenu menu) {
        return !closed && !readOnly && !isDisabled() && !context.gridBusy();
    }
    /** Form-dependent actions remain disabled until a host implements them. */
    @Override
    public boolean canExecute(ReferenceMenuCommandContext command) {
        return command != null && command.menu().ownedBy(this) && command.isCurrent()
                && (command.actionType() == ReferenceMenuActionType.Clear
                    || command.actionType() == ReferenceMenuActionType.Reload);
    }
    /** Clears through the binding or refreshes choices without assigning a new key. */
    @Override
    public CompletionStage<?> execute(ReferenceMenuCommandContext command) {
        if (!canExecute(command)) {
            return CompletableFuture.completedFuture(null);
        }
        var target = command.menu().target();
        try {
            switch (command.actionType()) {
                case Clear -> target.clear().accept(command);
                case Reload -> {
                    var provider = context.detailReferences();
                    if (provider != null) {
                        return reloadRemote(command, provider);
                    }
                    var source = target.source().get();
                    source.reload();
                    if (command.isCurrent()) {
                        target.refresh().accept(source);
                    }
                }
                default -> { }
            }
            return CompletableFuture.completedFuture(null);
        } catch (SQLException | RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    //  ● Editing policy
    /** Allows a host with a nonlocal source to supply its insert state. */
    protected boolean isInsertMode() {
        return context.dataSource() instanceof DataModule module && module.state() == DataMode.Insert;
    }
    /** Returns the restriction requested for the whole page. */
    public boolean isReadOnly() {
        return readOnly;
    }
    /** Temporarily locks the page without lifting restrictions declared by individual fields. */
    public void setReadOnly(boolean value) {
        readOnly = value;
        if (isBindingDone()) {
            updateReadOnly(isInsertMode());
        }
    }

    //  ● Subscriptions
    /** Observes a proposed master row change. */
    public void addCurrentRowChangingListener(Consumer<DataView.PositionChangedArgs> listener) {
        changing.add(Objects.requireNonNull(listener));
    }
    /** Stops observing proposed master row changes. */
    public void removeCurrentRowChangingListener(Consumer<DataView.PositionChangedArgs> listener) {
        changing.remove(listener);
    }
    /** Observes a completed master row change. */
    public void addCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener) {
        changed.add(Objects.requireNonNull(listener));
    }
    /** Stops observing completed master row changes. */
    public void removeCurrentRowChangedListener(Consumer<DataView.PositionChangedArgs> listener) {
        changed.remove(listener);
    }

    //  ● Editors
    /** Creates and binds an ordinary field editor. The layout handles check boxes, images and large memos. */
    protected Node createEditor(FieldDef field, ItemBinder binder) throws SQLException {
        var col = UiFactory.getColumn(field, binder);
        Region editor;
        var provider = context.detailReferences();
        if (field.isLocator()) {
            var box = new LocatorBox();
            var locatorBinding = binder.bind(box, field, provider);
            if (field.isReadOnly() || field.isReadOnlyUI()) {
                box.menuButton().setVisible(false);
                box.menuButton().setManaged(false);
            } else {
                attachReferenceMenu(field, locatorBinding);
            }
            editor = box;
        } else if (field.isLookup()) {
            var cbo = new ComboBox<LookupItem>();
            var lookupBinding = provider == null ? binder.bindLookup(cbo, col, field)
                    : binder.bindLookup(cbo, col, provider.getLookup(field), field);
            attachReferenceMenu(field, lookupBinding);
            editor = cbo;
        } else if (field.isDateTime() && col.type() == LocalDateTime.class) {
            editor = createDateTimeEditor(field, binder, UiFactory.typed(col, LocalDateTime.class));
        } else if (field.isDateTime()) {
            var picker = new DatePicker();
            binder.bind(picker, UiFactory.typed(col, LocalDate.class), field);
            editor = picker;
        } else if (field.isNumeric()) {
            editor = createNumberEditor(field, binder, col);
        } else if (field.isMemo()) {
            var edt = new TextArea();
            edt.setWrapText(true);
            edt.setPrefRowCount(Ui.settings().formMemoRowCount());
            binder.bind(edt, UiFactory.typed(col, String.class), field);
            editor = edt;
        } else {
            var edt = new TextField();
            binder.bind(edt, UiFactory.typed(col, String.class), field);
            editor = edt;
        }
        var definition = context.moduleDef();
        if (definition != null && field.tableDef() == definition.table()
                && !Strings.trim(definition.codeProvider()).isEmpty()
                && Strings.isSameText(field.name(), definition.codeFieldName())) {
            editor.getStyleClass().add("code-provider");
        }
        editor.setMaxWidth(Double.MAX_VALUE);
        return editor;
    }

    //  ● Detail grids
    /** Finds a one-to-many detail at any depth by table name, ignoring case. Returns null if absent. */
    public UiDetailTableInfo findDetailInfo(String tableName) {
        var root = context.topTableUiInfo();
        if (root != null && !Strings.trim(tableName).isEmpty()) {
            for (var info : root.detailList()) {
                if (Strings.isSameText(info.tableDef().name(), tableName)) {
                    return info;
                }
            }
        }
        return null;
    }
    /** Returns the requested detail or throws when the page has no such table. */
    public UiDetailTableInfo getDetailInfo(String tableName) {
        var info = findDetailInfo(tableName);
        if (info == null) {
            throw new NoSuchElementException("Detail table not found: " + tableName);
        }
        return info;
    }
    /** Shows or hides plain identifier columns, preserving lookup and locator columns. */
    public void applyIdColumnsVisible(boolean value) {
        if (!isBindingDone()) {
            return;
        }
        for (var info : context.topTableUiInfo().detailList()) {
            if (info.gridBinder() != null) {
                info.gridBinder().applyIdColumnsVisible(value);
            }
        }
    }
    /** Captures the current cell of each populated detail grid in parent-first order. */
    public Map<TableView<DataRow>, DetailGridSelection> captureDetailGridSelection() {
        var result = new LinkedHashMap<TableView<DataRow>, DetailGridSelection>();
        if (!isBindingDone()) {
            return result;
        }
        for (var info : context.topTableUiInfo().detailList()) {
            var grid = info.grid();
            if (grid != null && grid.getSelectionModel().getSelectedIndex() >= 0) {
                var cell = grid.getFocusModel().getFocusedCell();
                var column = cell == null ? null : cell.getTableColumn();
                result.put(grid, new DetailGridSelection(grid.getSelectionModel().getSelectedIndex(),
                        column == null ? null : column.getId()));
            }
        }
        return result;
    }
    /** Restores saved cells after pending JavaFX view updates, ignoring detached grids. */
    public void restoreDetailGridSelection(Map<TableView<DataRow>, DetailGridSelection> selections) {
        if (isBindingDone() && selections != null && !selections.isEmpty()) {
            var snapshot = Map.copyOf(selections);
            Ui.post(() -> restoreSelections(snapshot));
        }
    }

    //  ● Grid commands
    /** Supplies the standard detail actions in toolbar order. */
    @Override
    public List<GridCommand> getGridCommands() {
        return List.of(
                new GridCommand(GridActionType.Add, "Add", Texts.L("Add"), Texts.L("Add row (Shift+Insert)"),
                        "table_add.png", new KeyCodeCombination(KeyCode.INSERT, KeyCombination.SHIFT_DOWN)),
                new GridCommand(GridActionType.Delete, "Delete", Texts.L("Delete"), Texts.L("Delete row (Shift+Delete)"),
                        "table_delete.png", new KeyCodeCombination(KeyCode.DELETE, KeyCombination.SHIFT_DOWN)));
    }
    /** Checks the current parent or selection before allowing a detail action. */
    @Override
    public boolean canExecute(GridCommandContext target) {
        if (readOnly || !isCurrent(target) || isDisabled()
                || (context.gridBusy() && context.pendingCommand().get() != target)
                || target.grid().isDisabled() || !target.grid().isEditable()
                || !target.command().isEnabled() || !target.command().isVisible()) {
            return false;
        }
        var tbl = target.table();
        return switch (target.command().actionType()) {
            case Add -> context.module() != null ? context.module().canAddDetailLine(tbl)
                    : tbl.master() != null && tbl.master().currentRow() != null;
            case Delete -> tbl.currentRow() != null && target.grid().getSelectionModel() != null
                    && target.grid().getSelectionModel().getSelectedItem() == tbl.currentRow();
            default -> true;
        };
    }
    /** Posts the active cell before dispatching a command to its specific operation. */
    @Override
    public CompletionStage<?> execute(GridCommandContext target) {
        if (context.gridBusy() || !(target instanceof DetailGridCommandContext detail) || !canExecute(target)) {
            return CompletableFuture.completedFuture(null);
        }
        var selected = target.table().currentRow();
        if (!detail.detailInfo().gridBinder().applyPendingEdits()
                || (target.command().actionType() == GridActionType.Delete && selected != target.table().currentRow())) {
            return CompletableFuture.completedFuture(null);
        }
        return switch (target.command().actionType()) {
            case Add -> executeGridAdd(target);
            case Delete -> executeGridDelete(target);
            default -> CompletableFuture.completedFuture(null);
        };
    }
    /** Adds through IDataModule so defaults and inherited keys are applied by the source. */
    public CompletionStage<DataRow> executeGridAdd(GridCommandContext target) {
        if (context.gridBusy() || !canExecute(target) || target.command().actionType() != GridActionType.Add) {
            return CompletableFuture.completedFuture(null);
        }
        var tblMaster = target.table().master();
        var parent = tblMaster.currentRow();
        return context.dataSource().addDetailAsync(target.table()).thenApplyAsync(row -> {
            if (isCurrent(target) && target.table().master() == tblMaster && tblMaster.currentRow() == parent) {
                selectRow(target, row, () -> isCurrent(target));
            }
            return row;
        }, ItemPage::onFx);
    }
    /** Confirms deletion of the selected work row and keeps the nearest visible row selected. */
    public CompletionStage<Void> executeGridDelete(GridCommandContext target) {
        if (context.gridBusy() || !(target instanceof DetailGridCommandContext detail)
                || target.command().actionType() != GridActionType.Delete || !isCurrent(target) || !canExecute(target)) {
            return CompletableFuture.completedFuture(null);
        }
        var grid = target.grid();
        var tbl = target.table();
        var ds = tbl.dataView();
        var row = tbl.currentRow();
        var binder = detail.detailInfo().gridBinder();
        var scene = getScene();
        var selection = grid.getSelectionModel();
        if (row == null || selection == null || selection.getSelectedItem() != row || !isShowingEditor(grid)) {
            return CompletableFuture.completedFuture(null);
        }
        var window = scene.getWindow();
        BooleanSupplier active = () -> isCurrent(target) && getScene() == scene && scene.getWindow() == window
                && isShowingEditor(grid) && grid.getSelectionModel() == selection
                && detail.detailInfo().gridBinder() == binder && binder.isBoundTo(grid, ds) && tbl.dataView() == ds;
        if (!active.getAsBoolean()) {
            return CompletableFuture.completedFuture(null);
        }
        return MessageBox.yesNo(Texts.L("Delete selected row?"), grid).thenAcceptAsync(yes -> {
            if (!yes || !active.getAsBoolean() || readOnly || grid.isDisabled() || !grid.isEditable()
                    || !target.command().isEnabled() || !target.command().isVisible() || !canExecute(target)) {
                return;
            }
            int index = selection.getSelectedIndex();
            if (row.state() == DataRowState.Deleted || row.state() == DataRowState.Detached
                    || tbl.currentRow() != row || selection.getSelectedItem() != row
                    || index < 0 || !selection.isSelected(index) || index >= ds.count() || ds.rows().get(index) != row
                    || index >= grid.getItems().size() || grid.getItems().get(index) != row) {
                return;
            }
            if (tbl.deleteRow(row) && active.getAsBoolean()) {
                selectRow(target, ds.count() == 0 ? null : ds.rows().get(Math.min(index, ds.count() - 1)), active);
            }
        }, ItemPage::onFx);
    }

    //  ● Lifetime
    /** Returns the page's binding and layout context. */
    public UiItemContext context() {
        return context;
    }
    /** Releases page bindings without closing the data source. */
    @Override
    public void close() {
        context.close();
    }
}
