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
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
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
import tripous.data.DataModuleStructureFactBoxProvider;
import tripous.data.DataRow;
import tripous.data.DataRowState;
import tripous.data.DataView;
import tripous.data.FieldDef;
import tripous.data.IDataModule;
import tripous.data.ItemFactBoxContext;
import tripous.data.ItemFactBoxDef;
import tripous.data.ItemInfoFactBoxProvider;
import tripous.data.LocatorActions;
import tripous.data.LocatorContext;
import tripous.data.LocatorRequest;
import tripous.data.Locators;
import tripous.data.LookupItem;
import tripous.data.JsonItemFactBox;
import tripous.data.MemTable;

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
    private DataForm dataForm;
    private final Map<Tab, ItemFactBoxDef> factBoxes = new LinkedHashMap<>();
    private SplitPane split;
    private TabPane tabs;
    private Tab infoTab;
    private Tab dataTab;
    private long remoteFactBoxVersion;
    private Object remoteFactBoxKey;
    private double paneWidth = 280;
    private boolean binding;
    private boolean closed;

    //  ● Reference editors
    /** Leaves permanently locked field editors without a menu. */
    private void attachReferenceMenu(FieldDef field, Binding binding) {
        if (!field.isReadOnly() && !field.isReadOnlyUI()) {
            createReferenceContextMenu().initialize(this, binding);
        }
    }
    /** Checks the original editor and its owner after an asynchronous operation. */
    private boolean acceptsReference(ReferenceMenuCommandContext command, IDetailReferenceSource provider) {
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
    private CompletionStage<Boolean> reloadRemote(ReferenceMenuCommandContext command, IDetailReferenceSource provider) {
        return provider.reloadLookupAsync(command.field()).handleAsync((source, failure) -> {
            if (acceptsReference(command, provider)) {
                if (failure != null) {
                    throw new CompletionException(failure);
                }
                command.menu().target().refresh().accept(Objects.requireNonNull(source, "Missing reloaded lookup"),
                        command.actionType() != ReferenceMenuActionType.Reload);
                return true;
            }
            return false;
        }, Platform::runLater);
    }
    /** Applies the parent opening's registry, user and permissions to a child form. */
    private boolean canOpenDialog(ReferenceMenuCommandContext command) {
        if (dataForm == null || !dataForm.canEditItem() || !isShowingEditor(command.caller())) {
            return false;
        }
        var action = command.actionType();
        if ((action == ReferenceMenuActionType.Edit || action == ReferenceMenuActionType.View)
                && command.rowId() == null) {
            return false;
        }
        String name = command.formName();
        var finder = context.registryFinder();
        var form = name == null || name.isBlank() ? null : finder.findForm(name);
        if (form == null || form.isReadOnly() && (action == ReferenceMenuActionType.Add
                || action == ReferenceMenuActionType.Edit)) {
            return false;
        }
        var module = finder.findModule(form.module());
        var session = context.module() == null ? dataForm.dataFormContext().userContext() : context.module().userContext();
        var user = session == null ? null : session.currentUser();
        return module != null && form.canAccess(user) && module.canAccess(user)
                && (context.module() != null || context.detailReferences() != null
                    && dataForm.dataFormContext().referenceDataSourceFactory() != null);
    }
    /** Constrains the dialog independently of the actions visible in the editor menu. */
    private void configureDialog(ReferenceMenuCommandContext command, DataFormContext dialog) {
        var action = command.actionType();
        dialog.setStartAction(switch (action) {
            case ShowList -> DataFormAction.List;
            case Add -> DataFormAction.Insert;
            case Edit, View -> DataFormAction.Edit;
            default -> throw new IllegalArgumentException(action.name());
        }).setRowId(command.rowId());
        var locator = command.menu().target().locator();
        if (locator != null) {
            var allowed = locator.allowedActions();
            boolean add = allowed.contains(LocatorActions.Add);
            boolean edit = allowed.contains(LocatorActions.Edit);
            var invalid = dialog.invalidActions();
            if (!add) {
                invalid.add(DataFormAction.Insert);
            }
            if (!edit) {
                invalid.add(DataFormAction.Delete);
                if (action != ReferenceMenuActionType.View && (add || !allowed.contains(LocatorActions.View))) {
                    invalid.add(DataFormAction.Edit);
                }
            }
            dialog.setInvalidActions(invalid).setForceReadOnly(action == ReferenceMenuActionType.View
                    || action == ReferenceMenuActionType.ShowList && !edit && !add);
        }
    }
    /** Direct calls must match the captured action and still be allowed by the host. */
    private boolean acceptsAction(ReferenceMenuCommandContext command, ReferenceMenuActionType action) {
        return command != null && command.actionType() == action && canExecute(command);
    }
    /** Shares dialog creation and asynchronous failure reporting across the four opening actions. */
    private CompletionStage<DataFormContext> executeReferenceDialog(ReferenceMenuCommandContext command,
                                                                    ReferenceMenuActionType action) {
        if (!acceptsAction(command, action)) {
            return CompletableFuture.completedFuture(null);
        }
        try {
            return openReference(command);
        } catch (SQLException | RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }
    /** Allocates only local modules here. Supplied remote sources remain caller-owned. */
    private CompletionStage<DataFormContext> openReference(ReferenceMenuCommandContext command) throws SQLException {
        var parent = dataForm.dataFormContext();
        var provider = context.detailReferences();
        var finder = parent.registryFinder();
        String name = command.formName();
        if (context.module() == null) {
            var factory = parent.referenceDataSourceFactory();
            return factory.apply(name).thenComposeAsync(source -> {
                if (!acceptsReference(command, provider) || parent.referenceDataSourceFactory() != factory) {
                    return CompletableFuture.completedStage(null);
                }
                return showReference(command, source, provider);
            }, Platform::runLater);
        }
        var definition = finder.findModule(finder.findForm(name).module());
        var source = definition.create(context.module().userContext());
        try {
            return showReference(command, source, provider).whenComplete((result, failure) -> source.close());
        } catch (RuntimeException | Error failure) {
            source.close();
            throw failure;
        }
    }
    /** Opens the child and applies an accepted selection only to the original live editor. */
    private CompletionStage<DataFormContext> showReference(ReferenceMenuCommandContext command, IDataModule source,
                                                            IDetailReferenceSource provider) {
        var parent = dataForm.dataFormContext();
        var dialog = DataFormContext.createWithDataSource(command.formName(), source, command.caller(), parent.registryFinder());
        dialog.setUserContext(context.module() == null ? parent.userContext() : context.module().userContext());
        dialog.setReferenceDataSourceFactory(parent.referenceDataSourceFactory());
        configureDialog(command, dialog);
        return AppFormDialog.showModalDataForm(dialog).thenComposeAsync(result -> {
            command.setFormContext(result);
            if (!result.result() || command.actionType() == ReferenceMenuActionType.View
                    || result.resultData() == null || !acceptsReference(command, provider)) {
                return CompletableFuture.completedStage(result);
            }
            try {
                var operation = command.menu().target().locator() == null
                        ? applyLookup(command, provider, result) : applyLocator(command, provider, result.resultData());
                return operation.thenApply(ignored -> result);
            } catch (SQLException failure) {
                return CompletableFuture.failedStage(failure);
            }
        }, Platform::runLater);
    }
    /** Completes any required reload before writing the selected key and its snapshots. */
    private CompletionStage<Void> applyLookup(ReferenceMenuCommandContext command, IDetailReferenceSource provider,
                                               DataFormContext dialog) throws SQLException {
        var target = command.menu().target();
        boolean reload = command.actionType() != ReferenceMenuActionType.ShowList
                || dialog.dataSource().lastCommittedId() != null;
        CompletionStage<Boolean> ready = CompletableFuture.completedStage(true);
        if (reload) {
            if (provider == null) {
                var source = target.source().get().lookupDef().create();
                source.getList();
                if (!acceptsReference(command, provider)) {
                    return CompletableFuture.completedStage(null);
                }
                target.refresh().accept(source, true);
            } else {
                ready = reloadRemote(command, provider);
            }
        }
        return ready.thenAcceptAsync(success -> {
            if (!success || !acceptsReference(command, provider)) {
                return;
            }
            try {
                var key = LookupValues.key(target.col().type(), dialog.resultData());
                var item = target.source().get().findItem(key);
                if (key != null && acceptsReference(command, provider)) {
                    target.assign().accept(command, new ReferenceContextMenu.Selection(key, item == null ? null : item.row()));
                }
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }, Platform::runLater);
    }
    /** Resolves a selected identifier into a row for the existing locator mapping plan. */
    private CompletionStage<Void> applyLocator(ReferenceMenuCommandContext command, IDetailReferenceSource provider,
                                                Object key) throws SQLException {
        var target = command.menu().target();
        var request = new LocatorRequest();
        request.setKeyValue(key);
        if (provider == null) {
            var parameters = new LocatorContext(target.locator().name());
            parameters.params().put("Row", command.row());
            parameters.params().put("DataRow", command.row());
            request.setContext(parameters);
        }
        var search = provider == null ? CompletableFuture.completedStage(Locators.execute(target.locator(), request))
                : provider.searchLocatorAsync(command.field(), request);
        return search.thenAcceptAsync(result -> {
            try (result) {
                if (!acceptsReference(command, provider)) {
                    return;
                }
                if (!result.hasSingleResult() && provider != null) {
                    throw new IllegalStateException(Objects.requireNonNullElse(result.message(), "The selected reference was not found."));
                }
                var row = result.hasSingleResult() ? result.table().rows().getFirst() : null;
                target.assign().accept(command, new ReferenceContextMenu.Selection(key, row));
            }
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
        refreshFactBoxes();
    }
    /** Removes the page's view subscriptions and releases the generated controls. */
    private void detachPage() {
        closed = true;
        remoteFactBoxVersion++;
        remoteFactBoxKey = null;
        if (dsMaster != null) {
            dsMaster.removePositionChangingListener(beforeChange);
            dsMaster.removePositionListener(afterChange);
            dsMaster = null;
        }
        dataForm = null;
        changing.clear();
        changed.clear();
        if (tabs != null) {
            removeDataTab();
            infoTab = null;
            factBoxes.clear();
            tabs.getTabs().clear();
            split.getItems().clear();
            tabs = null;
            split = null;
        }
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
    /** Applies the opening restrictions both when generating and when executing commands. */
    private boolean allowsGridAction(GridActionType action) {
        if (dataForm == null) {
            return true;
        }
        if (dataForm.isReadOnlyForm()) {
            return false;
        }
        var invalid = dataForm.dataFormContext().invalidActions();
        return switch (action) {
            case Add -> !invalid.contains(DataFormAction.Insert);
            case Delete -> !invalid.contains(DataFormAction.Delete);
            default -> true;
        };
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

    //  ● FactBox layout
    /** Keeps the editor in the same parent while the inspector opens and closes. */
    private void createFactBoxPane(Region content) {
        split = new SplitPane(content);
        split.widthProperty().addListener((o, old, width) -> {
            if (old.doubleValue() == 0 && width.doubleValue() > 0 && isFactBoxPaneVisible()) {
                split.setDividerPositions(1 - paneWidth / width.doubleValue());
            }
        });
        tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.setMinWidth(220);
        tabs.setPrefWidth(paneWidth);
        SplitPane.setResizableWithParent(tabs, false);
        infoTab = new Tab(Texts.L("Info"));
        tabs.getTabs().add(infoTab);
        for (var def : getVisibleFactBoxes()) {
            if (Strings.isSameText(def.name(), "Structure") && Strings.isSameText(def.providerClassName(),
                    DataModuleStructureFactBoxProvider.class.getName())) {
                continue;
            }
            factBoxes.put(new Tab(def.title()), def);
        }
        tabs.getTabs().addAll(factBoxes.keySet());
    }
    /** Discards privileged data when the page closes or the user loses access. */
    private void removeDataTab() {
        if (dataTab != null) {
            ((ItemDataFactBox) dataTab.getContent()).close();
            tabs.getTabs().remove(dataTab);
            dataTab = null;
        }
    }
    /** Observes work rows only while the authorized pane is open. */
    private void refreshDataFactBox() {
        if (!canShowDataFactBox()) {
            removeDataTab();
            return;
        }
        if (dataTab == null) {
            dataTab = new Tab(Texts.L("Data"), new ItemDataFactBox());
            tabs.getTabs().add(1, dataTab);
        }
        if (isFactBoxPaneVisible()) {
            ((ItemDataFactBox) dataTab.getContent()).refresh(getDataFactBoxTables());
        }
    }
    /** Reuses a successful control and replaces failed content so a previous row cannot leak. */
    private void bindFactBox(Tab tab, Object data) {
        var def = factBoxes.get(tab);
        boolean remote = def != null && context.dataSource() instanceof IFactBoxDataSource;
        try {
            var request = createFactBoxContext(def);
            var control = tab.getContent() instanceof ItemFactBoxControl existing ? existing : createFactBoxControl(def);
            if (remote && data != null) {
                control.bindRemoteFactBox(request, data);
            } else if (remote) {
                control.bindFactBox(request, null);
            } else {
                control.bindFactBox(request, def == null ? createStandardInfoFactBoxData(request) : getFactBoxData(def, request));
            }
            tab.setContent(control);
        } catch (SQLException | RuntimeException ex) {
            var lbl = new Label(Objects.toString(ex.getMessage(), ex.getClass().getSimpleName()));
            lbl.setWrapText(true);
            tab.setContent(lbl);
        }
    }

    //  ● Remote FactBoxes
    /** Preserves the key type and excludes rows without a saved identity. */
    private Object savedKey(DataRow row) {
        if (row == null || (row.state() != DataRowState.Unchanged && row.state() != DataRowState.Modified)) {
            return null;
        }
        String key = context.moduleDef().table().keyField();
        return key != null && row.containsColumn(key) ? row.get(key) : null;
    }
    /** Checks the queued request both before dispatch and after asynchronous completion. */
    private boolean acceptsFactBoxes(long version, DataRow row, Object key) {
        return version == remoteFactBoxVersion && isFactBoxPaneVisible() && row == currentRow()
                && Objects.equals(key, savedKey(row));
    }
    /** Clears obsolete data even while hidden. A same-row hide keeps the last successful result. */
    private void queueRemoteFactBoxes(IFactBoxDataSource source) {
        long version = ++remoteFactBoxVersion;
        var row = currentRow();
        Object key = savedKey(row);
        boolean reset = key == null || !Objects.equals(key, remoteFactBoxKey);
        remoteFactBoxKey = key;
        boolean hasControls = false;
        for (var entry : factBoxes.entrySet()) {
            var tab = entry.getKey();
            if (reset || !(tab.getContent() instanceof ItemFactBoxControl control)
                    || control.context() == null || control.context().row() != row) {
                bindFactBox(tab, null);
            }
            hasControls |= tab.getContent() instanceof ItemFactBoxControl;
        }
        if (hasControls && key != null && isFactBoxPaneVisible()) {
            Platform.runLater(() -> loadRemoteFactBoxes(source, version, row, key));
        }
    }
    /** Starts one request for all custom tabs and marshals its result back to JavaFX. */
    private void loadRemoteFactBoxes(IFactBoxDataSource source, long version, DataRow row, Object key) {
        if (!acceptsFactBoxes(version, row, key)) {
            return;
        }
        try {
            source.loadFactBoxesAsync(key).whenCompleteAsync((packets, failure) -> {
                if (!acceptsFactBoxes(version, row, key)) {
                    return;
                }
                if (failure != null) {
                    logFactBoxFailure(failure);
                    return;
                }
                for (var entry : factBoxes.entrySet()) {
                    if (!acceptsFactBoxes(version, row, key)) {
                        return;
                    }
                    bindFactBox(entry.getKey(), packetData(packets, entry.getValue().name()));
                }
            }, Platform::runLater);
        } catch (RuntimeException ex) {
            if (acceptsFactBoxes(version, row, key)) {
                logFactBoxFailure(ex);
            }
        }
    }
    /** Uses the first matching packet and clears missing or empty sections. */
    private static Object packetData(List<JsonItemFactBox> packets, String name) {
        if (packets != null) {
            for (var packet : packets) {
                if (packet != null && Strings.isSameText(name, packet.name())) {
                    return packet.data();
                }
            }
        }
        return null;
    }
    /** Reports current request failures without interrupting editing. */
    private static void logFactBoxFailure(Throwable failure) {
        if (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        LogBox.appendLine("FactBox: " + failure.getMessage());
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
        if (closed || binding) {
            throw new IllegalStateException("The item page is closed or binding is in progress.");
        }
        if (isBindingDone()) {
            throw new TripousDesktopException("The item page is already bound.");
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
            createFactBoxPane(content);
            setCenter(split);
            dsMaster = ds;
            dsMaster.addPositionChangingListener(beforeChange);
            dsMaster.addPositionListener(afterChange);
            refreshFactBoxes();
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
        refreshFactBoxes();
    }
    /** Includes draft text and active detail cells in discard decisions. */
    boolean hasPendingEdits() {
        return isBindingDone() && (binders().stream().anyMatch(ItemBinder::hasPendingEdits)
                || context.topTableUiInfo().detailList().stream()
                        .anyMatch(info -> info.grid() != null && info.grid().getEditingCell() != null));
    }
    /** Discards detail cell input before rejecting changes to the underlying rows. */
    void cancelGridEdits() {
        for (var info : context.topTableUiInfo().detailList()) {
            if (info.gridBinder() != null) {
                info.gridBinder().cancelPendingEdits();
            }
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

    //  ● FactBoxes
    /** Merges visible definitions in declaration order, giving the module precedence. */
    protected List<ItemFactBoxDef> getVisibleFactBoxes() {
        var definitions = new ArrayList<ItemFactBoxDef>();
        definitions.addAll(context.moduleDef().factBoxes());
        if (formDef != null) {
            definitions.addAll(formDef.factBoxes());
        }
        var result = new ArrayList<ItemFactBoxDef>();
        for (var def : definitions) {
            if (def.isVisible() && result.stream().noneMatch(item -> Strings.isSameText(item.name(), def.name()))) {
                result.add(def);
            }
        }
        return result;
    }
    /** Captures the selected row for the standard summary or a declared provider. */
    protected ItemFactBoxContext createFactBoxContext(ItemFactBoxDef def) {
        var local = context.dataSource() instanceof DataModule module ? module : null;
        return new ItemFactBoxContext(def, local, context.moduleDef(), currentRow());
    }
    /** Creates the standard summary for a null definition or a registered application control. */
    protected ItemFactBoxControl createFactBoxControl(ItemFactBoxDef def) {
        if (def == null) {
            return new ItemInfoFactBoxControl();
        }
        if (Strings.trim(def.desktopControlClassName()).isEmpty()) {
            throw new IllegalStateException(Texts.L("No FactBox control is defined."));
        }
        return FormDef.createFactBoxControl(def);
    }
    /** Requests local data for one custom tab. */
    protected Object getFactBoxData(ItemFactBoxDef def, ItemFactBoxContext request) throws SQLException {
        var provider = def.createProvider();
        return provider == null ? null : provider.getData(request);
    }
    /** Combines row information and the module structure in the first tab. */
    protected ItemStandardInfoFactBoxData createStandardInfoFactBoxData(ItemFactBoxContext request) {
        var result = new ItemStandardInfoFactBoxData();
        result.setItemInfo(new ItemInfoFactBoxProvider().getData(request));
        result.setStructure(new DataModuleStructureFactBoxProvider().getData(request));
        return result;
    }
    /** Limits raw work tables to an authenticated administrator or God. */
    protected boolean canShowDataFactBox() {
        var session = context.dataSource() instanceof DataModule module ? module.userContext() : null;
        var user = session == null ? null : session.currentUser();
        if (user == null && dataForm != null && dataForm.dataFormContext().userContext() != null) {
            user = dataForm.dataFormContext().userContext().currentUser();
        }
        return user != null && (user.isAdmin() || user.isGod());
    }
    /** Includes the entire item tree, even tables without a generated detail grid. */
    protected List<MemTable> getDataFactBoxTables() {
        return context.topTableUiInfo().table().getTreeAsFlatList();
    }
    /** Refreshes local content even when the pane is hidden and available only for copying. */
    protected void refreshFactBoxes() {
        if (tabs != null) {
            refreshDataFactBox();
            bindFactBox(infoTab, null);
            if (context.dataSource() instanceof IFactBoxDataSource source) {
                queueRemoteFactBoxes(source);
            } else {
                factBoxes.keySet().forEach(tab -> bindFactBox(tab, null));
            }
        }
    }
    /** Returns whether the page has created its inspector. */
    public boolean hasFactBoxPane() {
        return tabs != null;
    }
    /** Returns whether the inspector currently shares the editor layout. */
    public boolean isFactBoxPaneVisible() {
        return tabs != null && split.getItems().contains(tabs);
    }
    /** Restores the last inspector width without rebuilding editors. */
    public void setFactBoxPaneVisible(boolean value) {
        if (tabs == null || value == isFactBoxPaneVisible()) {
            return;
        }
        if (value) {
            split.getItems().add(tabs);
            if (split.getWidth() > 0) {
                split.setDividerPositions(1 - paneWidth / split.getWidth());
            }
            refreshDataFactBox();
        } else {
            if (tabs.getWidth() >= 220) {
                paneWidth = tabs.getWidth();
            }
            split.getItems().remove(tabs);
            if (dataTab != null) {
                ((ItemDataFactBox) dataTab.getContent()).close();
            }
        }
        if (context.dataSource() instanceof IFactBoxDataSource source) {
            queueRemoteFactBoxes(source);
        }
    }
    /** Honors the desktop setting when invoked by a form command. */
    public void toggleFactBoxPane() {
        setFactBoxPaneVisible(Ui.settings().showDataFormFactBoxPane() && !isFactBoxPaneVisible());
    }
    /** Collects all current sections without activating tabs or changing the clipboard. */
    public String getFactBoxText() {
        if (tabs == null) {
            return "";
        }
        var text = new StringBuilder();
        for (var tab : tabs.getTabs()) {
            if (tab == dataTab && canShowDataFactBox()) {
                text.append(tab.getText()).append('\n');
                for (var tbl : getDataFactBoxTables()) {
                    text.append(tbl.name()).append('\n').append(FactBoxText.formatTable(tbl)).append("\n\n");
                }
            } else if (tab.getContent() instanceof ItemFactBoxControl control
                    && control.context() != null && control.context().row() == currentRow()
                    && (tab == infoTab || !(context.dataSource() instanceof IFactBoxDataSource)
                        || Objects.equals(remoteFactBoxKey, savedKey(currentRow())))) {
                String section = control.getClipboardText();
                if (!Strings.trim(section).isEmpty()) {
                    text.append(tab.getText()).append('\n').append(section).append("\n\n");
                }
            }
        }
        return text.toString().stripTrailing();
    }

    //  ● Form hosting
    /** Connects this page once to the opening's definitions and borrowed data source. */
    public void setDataForm(DataForm value) {
        if (!closed && dataForm != null) {
            throw new TripousDesktopException("The item page already has a data form.");
        }
        if (closed || binding || isBindingDone()) {
            throw new IllegalStateException("The page is closed or already bound.");
        }
        var opening = Objects.requireNonNull(value.dataFormContext(), "data form context");
        if (opening.module() != null) {
            context.setModule(opening.module(), opening.registryFinder());
        } else {
            context.bindDataSource(opening.moduleDef(), opening.dataSource(), opening.registryFinder());
        }
        formDef = opening.formDef();
        dataForm = value;
    }
    /** Returns the hosting data form, or null for a standalone page. */
    public DataForm dataForm() {
        return dataForm;
    }

    //  ● Reference commands
    /** Supplies the menu factory before the page generates its editors. */
    public void setFormDef(FormDef value) {
        if (closed || binding || isBindingDone() || dataForm != null) {
            throw new IllegalStateException("Set the standalone form definition before binding.");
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
    /** Checks both the live binding and the permissions of the requested form. */
    @Override
    public boolean canExecute(ReferenceMenuCommandContext command) {
        return command != null && command.menu().ownedBy(this) && command.isCurrent()
                && (command.actionType() == ReferenceMenuActionType.Clear
                    || command.actionType() == ReferenceMenuActionType.Reload || canOpenDialog(command));
    }
    /** Dispatches an allowed command to its action-specific method. */
    @Override
    public CompletionStage<?> execute(ReferenceMenuCommandContext command) {
        if (!canExecute(command)) {
            return CompletableFuture.completedFuture(null);
        }
        return switch (command.actionType()) {
            case ShowList -> executeReferenceShowList(command);
            case Reload -> executeReferenceReload(command);
            case View -> executeReferenceView(command);
            case Edit -> executeReferenceEdit(command);
            case Add -> executeReferenceAdd(command);
            case Clear -> executeReferenceClear(command);
        };
    }
    /** Opens the reference list and applies the accepted selection to the original editor. */
    public CompletionStage<DataFormContext> executeReferenceShowList(ReferenceMenuCommandContext command) {
        return executeReferenceDialog(command, ReferenceMenuActionType.ShowList);
    }
    /** Reloads local or remote lookup choices without changing the stored key or snapshots. */
    public CompletionStage<Void> executeReferenceReload(ReferenceMenuCommandContext command) {
        if (!acceptsAction(command, ReferenceMenuActionType.Reload)) {
            return CompletableFuture.completedFuture(null);
        }
        try {
            var provider = context.detailReferences();
            if (provider != null) {
                return reloadRemote(command, provider).thenApply(success -> null);
            }
            var target = command.menu().target();
            var source = target.source().get();
            source.reload();
            if (command.isCurrent()) {
                target.refresh().accept(source, false);
            }
            return CompletableFuture.completedFuture(null);
        } catch (SQLException | RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }
    /** Shows a locator reference read-only and leaves the original selection unchanged. */
    public CompletionStage<DataFormContext> executeReferenceView(ReferenceMenuCommandContext command) {
        return executeReferenceDialog(command, ReferenceMenuActionType.View);
    }
    /** Edits the referenced record and applies the accepted result after any required reload. */
    public CompletionStage<DataFormContext> executeReferenceEdit(ReferenceMenuCommandContext command) {
        return executeReferenceDialog(command, ReferenceMenuActionType.Edit);
    }
    /** Opens a new referenced record and applies its accepted key. */
    public CompletionStage<DataFormContext> executeReferenceAdd(ReferenceMenuCommandContext command) {
        return executeReferenceDialog(command, ReferenceMenuActionType.Add);
    }
    /** Clears the key and mapped values through the original editor when allowed. */
    public CompletionStage<Void> executeReferenceClear(ReferenceMenuCommandContext command) {
        if (!acceptsAction(command, ReferenceMenuActionType.Clear)) {
            return CompletableFuture.completedFuture(null);
        }
        try {
            command.menu().target().assign().accept(command, new ReferenceContextMenu.Selection(null, null));
            return CompletableFuture.completedFuture(null);
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    //  ● Editing policy
    /** Allows a host with a nonlocal source to supply its insert state. */
    protected boolean isInsertMode() {
        return context.dataSource() instanceof DataModule module ? module.state() == DataMode.Insert
                : dataForm != null && dataForm.formState() == DataFormState.Insert;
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
        var commands = new ArrayList<GridCommand>();
        if (allowsGridAction(GridActionType.Add)) {
            commands.add(new GridCommand(GridActionType.Add, "Add", Texts.L("Add"), Texts.L("Add row (Shift+Insert)"),
                    "table_add.png", new KeyCodeCombination(KeyCode.INSERT, KeyCombination.SHIFT_DOWN)));
        }
        if (allowsGridAction(GridActionType.Delete)) {
            commands.add(new GridCommand(GridActionType.Delete, "Delete", Texts.L("Delete"), Texts.L("Delete row (Shift+Delete)"),
                    "table_delete.png", new KeyCodeCombination(KeyCode.DELETE, KeyCombination.SHIFT_DOWN)));
        }
        return List.copyOf(commands);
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
        if (dataForm != null && (!dataForm.canEditItem() || !allowsGridAction(target.command().actionType())
                || !dataForm.canExecuteGridCommand(target))) {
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
