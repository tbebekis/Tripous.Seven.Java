/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Broadcaster;
import tripous.BroadcasterArgs;
import tripous.IBroadcasterListener;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataMode;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.FieldFlags;
import tripous.data.IDataModule;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;
import tripous.data.SqlStore;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.AppFormDialog;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.DesktopNote;
import tripous.desktop.fx.DesktopNoteType;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.DetailGridCommandContext;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.GridActionType;
import tripous.desktop.fx.GridCommandContext;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the data form opening contract independently of list and item actions. */
public class DataFormContextTest extends FxTest {
    private final String name = "Orders" + UUID.randomUUID();
    private final ModuleDef definition = new ModuleDef();
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private FormDef form;
    private List<Window> previousWindows;

    /** A custom form that accepts the opening once its window is visible. */
    public static class AcceptingForm extends DataForm {
        //  ● Startup
        /** Schedules acceptance on the next JavaFX turn. */
        @Override
        protected CompletionStage<Void> start() {
            Platform.runLater(() -> setModalResult(ModalResult.Ok));
            return CompletableFuture.completedFuture(null);
        }
    }

    /** Captures the automatically created module before startup fails. */
    public static class FailingForm extends DataForm {
        private static DataModule captured;

        //  ● Startup
        /** Simulates an unsuccessful opening after the form has received its context. */
        @Override
        protected CompletionStage<Void> start() {
            captured = dataFormContext().module();
            return CompletableFuture.failedStage(new IllegalStateException("Opening failed"));
        }
    }

    /** Exercises the actual list controls with a local SQLite source. */
    private static class ListForm extends DataForm {
        private boolean accept;
        private int questions;
        private String copied;

        /** Uses the real clipboard only on a dedicated test display. */
        @Override
        protected void executeCopyFactBox() {
            copied = itemPage().getFactBoxText();
            if (Boolean.getBoolean("tripous.test.isolatedClipboard")) {
                super.executeCopyFactBox();
                assertEquals(copied, Clipboard.getSystemClipboard().getString());
            }
        }
        /** Checks the current command state as the Home menu opens. */
        void checkMenu(boolean enabled, boolean checked) {
            updateHomeMenuItems();
            assertEquals(!enabled, mnuToggleFactBoxPane.isDisable());
            assertEquals(!enabled, mnuCopyFactBox.isDisable());
            assertEquals(checked, mnuToggleFactBoxPane.isSelected());
        }
        /** Exercises both actions while the same row remains selected. */
        void checkInspector() {
            checkMenu(false, false);
            runAction(DataFormAction.Edit);
            itemPage().setFactBoxPaneVisible(false);
            checkMenu(true, false);
            mnuToggleFactBoxPane.fire();
            assertTrue(itemPage().isFactBoxPaneVisible());
            assertTrue(mnuToggleFactBoxPane.isSelected());
            mnuToggleFactBoxPane.fire();
            checkMenu(true, false);
            mnuCopyFactBox.fire();
            assertFalse(copied.isBlank());
            assertFalse(itemPage().isFactBoxPaneVisible());
            runAction(DataFormAction.List);
            checkMenu(false, false);
        }

        /** Checks the actual toolbar button independently of its localized caption. */
        void checkListFocus() {
            assertSame(btnRefreshList, getScene().getFocusOwner());
        }
        /** Checks the optional list header independently of the SQL filter sidebar. */
        void checkFilterPanel(boolean visible) {
            assertEquals(visible, isListFilterPanelVisible());
            assertEquals(visible, grid.getColumns().getFirst().getGraphic() != null);
        }
        /** Supplies deterministic answers to discard and delete prompts. */
        @Override
        protected CompletionStage<Boolean> confirm(String message) {
            questions++;
            return CompletableFuture.completedStage(accept);
        }
        /** Runs an action whose local source completes synchronously. */
        void runAction(DataFormAction action) {
            execute(action).toCompletableFuture().join();
        }
        /** Finds an automatically generated text editor. */
        TextField editor(String name) {
            return (TextField) itemPage().context().topTableUiInfo().fieldList().stream()
                    .filter(info -> name.equals(info.fieldName())).findFirst().orElseThrow().control();
        }
        /** Compares the selected key across provider-specific numeric representations. */
        void checkId(int expected) {
            assertEquals(expected, ((Number) getCurrentListId()).intValue());
            assertSame(listCurrentRow(), module().listTable().currentRow());
        }
        /** Checks the cache, query changes, filter editors and one-shot selection target. */
        void checkList() {
            assertEquals(DataFormState.List, formState());
            assertFalse(listIsDirty());
            assertEquals(3, grid.getItems().size());
            checkId(1);
            listTargetId = 3L;
            execute(DataFormAction.RefreshList).toCompletableFuture().join();
            checkId(3);
            grid.getSelectionModel().clearAndSelect(1);
            checkId(2);
            execute(DataFormAction.RefreshList).toCompletableFuture().join();
            checkId(2);
            var prior = listCurrentRow();
            execute(DataFormAction.List).toCompletableFuture().join();
            assertSame(prior, listCurrentRow());
            cboSelectList.getSelectionModel().select(1);
            assertTrue(listIsDirty());
            assertSame(prior, listCurrentRow());
            assertEquals(1, filterPanelHandler.filterInfos().size());
            execute(DataFormAction.List).toCompletableFuture().join();
            assertEquals(2, grid.getItems().size());
            checkId(1);
            var edtName = (TextField) filterPanelHandler.filterInfos().getFirst().control();
            edtName.setText("Zoe");
            btnExecute.fire();
            assertEquals(1, grid.getItems().size());
            checkId(3);
            edtName.setText("Missing");
            btnExecute.fire();
            assertTrue(grid.getItems().isEmpty());
            assertNull(listCurrentRow());
            btnClearFilter.fire();
            assertTrue(grid.getItems().isEmpty());
            btnRefreshList.fire();
            assertEquals(2, grid.getItems().size());
            checkId(1);
            grid.getSelectionModel().clearAndSelect(1);
            listTargetId = 1L;
            cboSelectList.getSelectionModel().select(2);
            for (int attempt = 0; attempt < 2; attempt++) {
                assertThrows(CompletionException.class, () -> runAction(DataFormAction.List));
                assertTrue(listIsDirty());
                assertEquals(2, cboSelectList.getSelectionModel().getSelectedIndex());
                assertEquals("Customers", grid.getColumns().stream()
                        .filter(column -> "Name".equals(column.getId())).findFirst().orElseThrow().getText());
                checkId(3);
                assertEquals(1L, listTargetId);
            }
            cboSelectList.getSelectionModel().select(1);
            runAction(DataFormAction.List);
            assertFalse(listIsDirty());
            checkId(1);
            assertNull(listTargetId);
        }
    }

    //  ● Close requests
    /** Answers a single outstanding discard prompt. */
    private static void answer(String text) {
        var dialogs = Window.getWindows().stream().filter(MessageBox.class::isInstance).toList();
        assertEquals(1, dialogs.size());
        dialogs.getFirst().getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(btn -> text.equals(btn.getText())).findFirst().orElseThrow().fire();
    }
    /** Sends the same request as the window manager's title bar button. */
    private static void requestClose(DataForm data) {
        var stage = data.parentWindow();
        stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
    }
    /** Exercises both answers through real JavaFX window requests and message boxes. */
    private void verifyWindowClose(boolean detail) throws Exception {
        try (var module = DataFormContext.create(name).module()) {
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[] { IDataModule.class }, (proxy, method, args) -> method.invoke(module, args));
            var opening = (detail ? DataFormContext.createWithDataSource(name, source) : DataFormContext.create(name, module))
                    .setStartAction(DataFormAction.Edit).setRowId(1L);
            var result = onFx(() -> AppFormDialog.showModalDataForm(opening).toCompletableFuture());
            var data = opening.dataForm();
            try {
                var edtQty = onFx(() -> {
                    var top = data.itemPage().context().topTableUiInfo();
                    var edt = detail ? EditableGridTest.editor(top.detailList().getFirst().grid(), 0, TextField.class)
                            : (TextField) top.fieldList().stream().filter(info -> "Qty".equals(info.fieldName()))
                                    .findFirst().orElseThrow().control();
                    edt.requestFocus();
                    edt.setText("bad");
                    assertFalse(module.hasChanges());
                    requestClose(data);
                    requestClose(data);
                    return edt;
                });
                onFx(() -> {
                    answer("No");
                    return null;
                });
                onFx(() -> {
                    assertFalse(result.isDone());
                    assertTrue(data.parentWindow().isShowing());
                    assertEquals("bad", edtQty.getText());
                    assertNotNull(edtQty.getScene());
                    assertEquals(ModalResult.None, opening.modalResult());
                    data.currentRow().set("Name", "Changed");
                    requestClose(data);
                    return null;
                });
                onFx(() -> {
                    answer("Yes");
                    return null;
                });
                assertSame(opening, result.get(5, TimeUnit.SECONDS));
                assertEquals(ModalResult.Cancel, opening.modalResult());
                assertNull(opening.resultData());
                assertEquals("Alice", module.currentRow().get("Name"));
            } finally {
                onFx(data::closeForm);
            }
        }
    }

    //  ● Fixture
    /** Defines the registered form and its local module without opening a connection. */
    @BeforeEach
    void register() throws Exception {
        previousWindows = onFx(() -> List.copyOf(Window.getWindows()));
        definition.setName("Module" + name);
        definition.table().setName("Customer");
        definition.table().addInt64Id();
        definition.table().addString("Name", 40);
        DataRegistry.modules().add(definition);
        form = DesktopRegistry.addForm(name, definition.name(), "Sales");
        form.setTitleKey("Sales Orders");
    }
    /** Prepares an isolated local table for factories that initialize their own module. */
    private void prepareDatabase(Path directory) throws SQLException {
        connection.setName(name);
        connection.setConnectionString("Database=" + directory.resolve("opening.db"));
        Db.connections().add(connection);
        definition.setConnectionName(name);
        new SqlStore(connection).execSql("create table Customer (Id integer primary key, Name text)");
    }
    /** Provides a customer with two existing detail rows. */
    private SqlStore prepareDetails(Path directory) throws SQLException {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        store.execSql("insert into Customer values (1, 'Alice')");
        store.execSql("create table Lines (Id integer primary key, CustomerId integer, Qty integer)");
        store.execSql("insert into Lines values (10, 1, 2), (11, 1, 3)");
        var lines = definition.table().addDetail("Lines", "Id", "CustomerId");
        lines.addInt64Id();
        lines.addInt64("CustomerId");
        lines.addInteger("Qty");
        return store;
    }
    /** Releases registrations and closes success notes created by this test. */
    @AfterEach
    void unregister() throws Exception {
        DesktopRegistry.forms().remove(form);
        DataRegistry.modules().remove(definition);
        if (name.equals(connection.name())) {
            Db.connections().remove(name);
            DbSchemas.remove(name);
        }
        onFx(() -> {
            for (var window : List.copyOf(Window.getWindows())) {
                if (window instanceof DesktopNote note && !previousWindows.contains(note)) {
                    note.close();
                }
            }
            return null;
        });
    }

    //  ● Values
    /** Preserves individual identifiers and all valid bit combinations. */
    @Test
    void actionAndStateMasks() {
        assertEquals(0, DataFormAction.None.value());
        assertEquals(4096, DataFormAction.RefreshList.value());
        assertEquals(4, DataFormState.Edit.value());
        for (var action : DataFormAction.values()) {
            assertSame(action, DataFormAction.fromValue(action.value()));
        }
        for (var state : DataFormState.values()) {
            assertSame(state, DataFormState.fromValue(state.value()));
        }
        for (int mask = 0; mask <= 8191; mask++) {
            assertEquals(mask, DataFormAction.toMask(DataFormAction.fromMask(mask)));
        }
        for (int mask = 0; mask <= 7; mask++) {
            assertEquals(mask, DataFormState.toMask(DataFormState.fromMask(mask)));
        }
        assertThrows(IllegalArgumentException.class, () -> DataFormAction.fromMask(8192));
        assertThrows(IllegalArgumentException.class, () -> DataFormState.fromMask(8));
        assertThrows(IllegalArgumentException.class, () -> DataFormState.fromValue(3));
        assertThrows(IllegalArgumentException.class, () -> DataFormAction.fromValue(3));
    }

    //  ● Local openings
    /** Resolves a separate opening identifier and accepts an existing initialized module. */
    @Test
    void localModule(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create("second", name.toLowerCase(java.util.Locale.ROOT));
        try (var module = opening.module()) {
            assertSame(module, opening.dataSource());
            assertEquals("second", opening.formId());
            assertSame(form, opening.formDef());
            assertSame(definition, opening.moduleDef());
            assertEquals(form.title(), opening.title());
            assertEquals(FormDisplayMode.TabItem, opening.displayMode());
            assertEquals(DataFormAction.List, opening.startAction());
            assertFalse(opening.forceReadOnly());
            assertTrue(opening.invalidActions().isEmpty());
            assertNull(opening.rowId());
            assertNull(opening.dataForm());
            var borrowed = DataFormContext.create(name, module);
            assertSame(module, borrowed.module());
            assertSame(form, borrowed.registryFinder().findForm(name));
            assertEquals(name, borrowed.registryName());
            var excluded = EnumSet.of(DataFormAction.None, DataFormAction.Delete);
            borrowed.setStartAction(DataFormAction.Edit).setRowId(5000000000L)
                    .setForceReadOnly(true).setInvalidActions(excluded);
            excluded.clear();
            borrowed.invalidActions().clear();
            assertEquals(EnumSet.of(DataFormAction.Delete), borrowed.invalidActions());
            assertTrue(borrowed.forceReadOnly());
            assertFalse(form.isReadOnly());
            assertEquals(5000000000L, borrowed.rowId());
            assertTrue(opening.invalidActions().isEmpty());
            assertThrows(IllegalStateException.class, opening::createForm);
            onFx(() -> {
                var created = opening.createForm();
                assertEquals(DataForm.class, created.getClass());
                assertSame(created, opening.createForm());
                assertSame(created, opening.dataForm());
                return null;
            });
        }
    }
    /** Exercises save from the active editor, refresh, discard and direct post-delete reload. */
    @Test
    void editsLocalItems(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        store.execSql("insert into Customer values (1, 'Alice'), (2, 'Bob')");
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm();
                var stage = new Stage();
                try {
                    stage.setScene(new Scene(created, 640, 480));
                    stage.show();
                    created.setup(opening).toCompletableFuture().join();
                    created.runAction(DataFormAction.Edit);
                    assertEquals(DataFormState.Edit, created.formState());
                    var edtName = created.editor("Name");
                    created.applyCss();
                    created.layout();
                    assertSame(stage.getScene(), edtName.getScene());
                    edtName.requestFocus();
                    assertSame(edtName, stage.getScene().getFocusOwner());
                    assertTrue(created.canExecute(DataFormAction.Save));
                    edtName.setText("Ann");
                    assertEquals("Alice", module.currentRow().get("Name"));
                    edtName.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.S, false, true, false, false));
                    assertEquals(DataFormAction.Save, created.lastAction());
                    assertEquals("Ann", module.currentRow().get("Name"));
                    assertEquals("Ann", store.selectResult("select Name from Customer where Id=1"));
                    assertTrue(created.listIsDirty());
                    assertFalse(module.hasChanges());
                    store.execSql("update Customer set Name='Other' where Id=1");
                    edtName.setText("Draft");
                    created.runAction(DataFormAction.Refresh);
                    assertEquals("Draft", edtName.getText());
                    created.accept = true;
                    created.runAction(DataFormAction.Refresh);
                    assertEquals("Other", edtName.getText());
                    module.currentRow().set("Name", "Changed");
                    created.runAction(DataFormAction.Cancel);
                    assertEquals(DataFormState.Edit, created.formState());
                    assertEquals("Other", edtName.getText());
                    created.runAction(DataFormAction.Cancel);
                    created.checkId(1);
                    created.runAction(DataFormAction.Insert);
                    assertEquals(DataFormState.Insert, created.formState());
                    edtName.setText("New");
                    created.accept = false;
                    created.runAction(DataFormAction.List);
                    assertEquals(DataFormState.Insert, created.formState());
                    created.accept = true;
                    created.runAction(DataFormAction.Cancel);
                    assertEquals(DataMode.None, module.state());
                    assertEquals(DataFormState.List, created.formState());
                    created.accept = false;
                    created.runAction(DataFormAction.Delete);
                    assertEquals(2, module.listTable().rows().size());
                    created.accept = true;
                    created.runAction(DataFormAction.Delete);
                    assertEquals(1, module.listTable().rows().size());
                    assertFalse(created.listIsDirty());
                    created.checkId(2);
                    assertEquals(7, created.questions);
                } finally {
                    created.closeForm();
                    stage.close();
                }
                return null;
            });
        }
    }
    /** Sends an unmodified Tab or Shift+Tab through the current scene owner. */
    private static void tab(Scene scene, boolean reverse) {
        scene.getFocusOwner().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB,
                reverse, false, false, false));
    }
    /** Verifies native JavaFX traversal around a closed date picker without a form handler. */
    @Test
    void traversesDatePicker() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            var edtBefore = new TextField();
            var picker = new DatePicker();
            var edtAfter = new TextField();
            var scene = new Scene(new VBox(edtBefore, picker, edtAfter));
            try {
                stage.setScene(scene);
                stage.show();
                picker.requestFocus();
                assertSame(picker, scene.getFocusOwner());
                tab(scene, true);
                assertSame(edtBefore, scene.getFocusOwner());
                tab(scene, false);
                assertSame(picker, scene.getFocusOwner());
                tab(scene, false);
                assertSame(edtAfter, scene.getFocusOwner());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Cycles the generated page without taking Tab from an editable grid or its active editor. */
    @Test
    void cyclesGeneratedItem(@TempDir Path directory) throws Exception {
        prepareDetails(directory);
        new SqlStore(connection).execSql("alter table Customer add City text");
        definition.table().findField("Name").setFlags(FieldFlags.ReadOnlyEdit);
        definition.table().addString("City", 40);
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            var created = onFx(ListForm::new);
            var stage = onFx(Stage::new);
            try {
                onFx(() -> {
                    created.setup(opening).toCompletableFuture().join();
                    stage.setScene(new Scene(created, 900, 600));
                    stage.show();
                    return null;
                });
                onFx(() -> {
                    created.checkListFocus();
                    created.runAction(DataFormAction.Edit);
                    return null;
                });
                onFx(() -> {
                    var scene = stage.getScene();
                    assertSame(created.editor("City"), scene.getFocusOwner());
                    var grid = created.itemPage().getDetailInfo("Lines").grid();
                    grid.requestFocus();
                    grid.getSelectionModel().clearAndSelect(0, grid.getColumns().getFirst());
                    tab(scene, false);
                    assertSame(grid, scene.getFocusOwner());
                    assertEquals(1, grid.getFocusModel().getFocusedIndex());
                    var edtQty = EditableGridTest.editor(grid, 0, TextField.class);
                    edtQty.setText("bad");
                    tab(scene, false);
                    assertSame(edtQty, scene.getFocusOwner());
                    edtQty.setText("25");
                    tab(scene, false);
                    assertSame(grid, scene.getFocusOwner());
                    assertEquals(25, grid.getItems().getLast().get("Qty"));
                    tab(scene, false);
                    assertNotSame(grid, scene.getFocusOwner());
                    assertTrue(created.itemPage().isFocusWithin(), () -> "Unexpected focus " + scene.getFocusOwner());
                    tab(scene, true);
                    assertSame(grid, scene.getFocusOwner());
                    return null;
                });
            } finally {
                onFx(() -> {
                    created.closeForm();
                    stage.close();
                    return null;
                });
            }
        }
    }
    /** An Insert cycles in both directions and skips hidden or disabled editors. */
    @Test
    void cyclesInsertEditors(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        for (String field : List.of("Hidden", "Disabled", "City")) {
            store.execSql("alter table Customer add " + field + " text");
            definition.table().addString(field, 40);
        }
        var opening = DataFormContext.create(name).setStartAction(DataFormAction.Insert);
        try (var module = opening.module()) {
            var created = onFx(ListForm::new);
            var stage = onFx(Stage::new);
            try {
                onFx(() -> {
                    created.setup(opening).toCompletableFuture().join();
                    created.editor("Hidden").setVisible(false);
                    created.editor("Disabled").setDisable(true);
                    stage.setScene(new Scene(created, 900, 600));
                    stage.show();
                    return null;
                });
                onFx(() -> {
                    var scene = stage.getScene();
                    var edtName = created.editor("Name");
                    var edtCity = created.editor("City");
                    assertSame(edtName, scene.getFocusOwner());
                    for (boolean reverse : List.of(false, true)) {
                        boolean reachedCity = false;
                        for (int step = 0; step < 20; step++) {
                            tab(scene, reverse);
                            var owner = scene.getFocusOwner();
                            assertTrue(created.itemPage().isFocusWithin(), () -> "Unexpected focus " + owner);
                            assertNotSame(created.editor("Hidden"), owner);
                            assertNotSame(created.editor("Disabled"), owner);
                            if (owner == edtName) {
                                break;
                            }
                            reachedCity |= owner == edtCity;
                        }
                        assertTrue(reachedCity);
                        assertSame(edtName, scene.getFocusOwner());
                    }
                    return null;
                });
            } finally {
                onFx(() -> {
                    created.closeForm();
                    stage.close();
                    return null;
                });
            }
        }
    }
    /** Rechecks the form veto for toolbar, shortcut and direct calls after a state transition. */
    @Test
    void restrictsDetailCommands(@TempDir Path directory) throws Exception {
        prepareDetails(directory);
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm() {
                    private boolean blockAdd = true;

                    /** Restricts only the Add command of the Lines grid. */
                    @Override
                    public boolean canExecuteGridCommand(GridCommandContext context) {
                        return !(blockAdd && context.command().actionType() == GridActionType.Add
                                && "Lines".equals(context.table().name())) && super.canExecuteGridCommand(context);
                    }
                };
                try {
                    created.setup(opening).toCompletableFuture().join();
                    var page = created.itemPage();
                    var info = page.getDetailInfo("Lines");
                    var grid = info.grid();
                    var buttons = info.toolBar().getButtons();
                    var btnAdd = buttons.getFirst();
                    var btnDelete = buttons.getLast();
                    var add = new DetailGridCommandContext(page.getGridCommands().getFirst(), info, page.context());
                    var delete = new DetailGridCommandContext(page.getGridCommands().getLast(), info, page.context());
                    assertTrue(btnAdd.isDisabled());
                    assertTrue(btnDelete.isDisabled());
                    created.runAction(DataFormAction.Edit);
                    grid.getSelectionModel().clearAndSelect(0);
                    assertFalse(btnDelete.isDisabled());
                    assertTrue(btnAdd.isDisabled());
                    btnAdd.fire();
                    grid.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.INSERT, true, false, false, false));
                    page.execute(add).toCompletableFuture().join();
                    assertEquals(2, info.table().rowCount());
                    created.blockAdd = false;
                    created.updateUi();
                    assertFalse(btnAdd.isDisabled());
                    created.runAction(DataFormAction.List);
                    assertFalse(page.canExecute(add));
                    assertTrue(btnAdd.isDisabled());
                    created.runAction(DataFormAction.Edit);
                    grid.getSelectionModel().clearAndSelect(0);
                    assertTrue(page.canExecute(add));
                    assertTrue(page.canExecute(delete));
                    opening.setInvalidActions(EnumSet.of(DataFormAction.Insert, DataFormAction.Delete));
                    created.updateUi();
                    assertTrue(btnAdd.isDisabled());
                    assertTrue(btnDelete.isDisabled());
                    assertFalse(page.canExecute(delete));
                    assertNull(page.executeGridAdd(add).toCompletableFuture().join());
                    opening.setInvalidActions(EnumSet.noneOf(DataFormAction.class));
                    created.updateUi();
                    btnAdd.fire();
                    assertEquals(3, info.table().rowCount());
                } finally {
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Omits restricted commands at creation and checks the Insert state separately. */
    @Test
    void filtersDetailToolbars(@TempDir Path directory) throws Exception {
        prepareDetails(directory);
        for (var restriction : List.of(DataFormAction.Insert, DataFormAction.Delete, DataFormAction.None)) {
            boolean readOnly = restriction == DataFormAction.None;
            var opening = DataFormContext.create(name).setInvalidActions(EnumSet.of(restriction))
                    .setForceReadOnly(readOnly).setStartAction(restriction == DataFormAction.Delete
                            ? DataFormAction.Insert : DataFormAction.Edit).setRowId(1L);
            try (var module = opening.module()) {
                onFx(() -> {
                    var created = new ListForm();
                    try {
                        created.setup(opening).toCompletableFuture().join();
                        var page = created.itemPage();
                        var info = page.getDetailInfo("Lines");
                        var buttons = info.toolBar().getButtons();
                        if (readOnly) {
                            assertTrue(buttons.isEmpty());
                        } else {
                            assertEquals(1, buttons.size());
                            assertEquals(restriction == DataFormAction.Insert ? "Delete" : "Add", buttons.getFirst().getId());
                            info.grid().getSelectionModel().selectFirst();
                            assertFalse(buttons.getFirst().isDisabled());
                        }
                    } finally {
                        created.closeForm();
                    }
                    return null;
                });
            }
        }
    }
    /** Ctrl+S must validate and post the active detail cell before the SQLite commit. */
    @Test
    void savesActiveDetail(@TempDir Path directory) throws Exception {
        var store = prepareDetails(directory);
        var opening = DataFormContext.create(name).setStartAction(DataFormAction.Edit).setRowId(1L);
        try (var module = opening.module()) {
            onFx(() -> {
                var stage = new Stage();
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    stage.setScene(new Scene(created, 900, 600));
                    stage.show();
                    var info = created.itemPage().context().topTableUiInfo().detailList().getFirst();
                    var grid = info.grid();
                    grid.getSelectionModel().clearAndSelect(1);
                    var edtQty = EditableGridTest.editor(grid, 0, TextField.class);
                    edtQty.setText("bad");
                    edtQty.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.S, false, true, false, false));
                    assertEquals(DataFormAction.Edit, created.lastAction());
                    assertEquals("bad", edtQty.getText());
                    assertNotNull(grid.getEditingCell());
                    edtQty.setText("17");
                    edtQty.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.S, false, true, false, false));
                    assertEquals(DataFormAction.Save, created.lastAction());
                    assertEquals(17, ((Number) store.selectResult("select Qty from Lines where Id=11")).intValue());
                    assertFalse(module.hasChanges());
                    assertEquals(1, grid.getSelectionModel().getSelectedIndex());
                } finally {
                    created.closeForm();
                    stage.close();
                }
                return null;
            });
        }
    }
    /** Reuses an existing insert and commits it without creating another row. */
    @Test
    void savesPreparedInsert(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create(name).setStartAction(DataFormAction.Insert);
        try (var module = opening.module()) {
            module.insert();
            var row = module.currentRow();
            row.set("Name", "Prepared");
            onFx(() -> {
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    assertSame(row, created.currentRow());
                    assertEquals("Prepared", created.editor("Name").getText());
                    created.runAction(DataFormAction.Save);
                    assertEquals(DataFormState.Edit, created.formState());
                    assertEquals(DataMode.Edit, module.state());
                    created.runAction(DataFormAction.List);
                    created.checkId(((Number) module.lastCommittedId()).intValue());
                    assertEquals("Prepared", created.listCurrentRow().get("Name"));
                } finally {
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Verifies posting before the remote lock, mode-specific editors and versioned deletion. */
    @Test
    void handlesRemoteItems() throws Exception {
        definition.table().findField("Name").setFlags(FieldFlags.ReadOnlyEdit, FieldFlags.Required);
        definition.table().addInteger("Qty");
        definition.selectList().add("All", "select * from Customer");
        definition.setRowVersionFieldName("Version").setRequireRowVersionOnDelete(true);
        var calls = new ArrayList<String>();
        try (var tbl = new MemTable("Customer"); var tblList = new MemTable("List")) {
            tbl.addColumn(new DataColumn<>("Id", Long.class));
            tbl.addColumn(new DataColumn<>("Name", String.class));
            tbl.addColumn(new DataColumn<>("Qty", Integer.class));
            tblList.addColumn(new DataColumn<>("Id", Long.class));
            tblList.addColumn(new DataColumn<>("Version", String.class));
            tblList.loadRow(1L, null);
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[] { IDataModule.class }, (proxy, method, args) -> switch (method.getName()) {
                        case "itemTable", "getTable" -> tbl;
                        case "listTable" -> tblList;
                        case "hasChanges" -> tbl.hasChangesAll();
                        case "getListFilterDefinitions" -> ((SelectDef) args[0]).filterDefs();
                        case "listSelectAsync" -> {
                            calls.add("List");
                            yield CompletableFuture.completedFuture(tblList.rows().size());
                        }
                        case "insertAsync" -> {
                            tbl.addRow(1L, null, 2);
                            yield CompletableFuture.completedFuture(null);
                        }
                        case "commitAsync" -> {
                            calls.add("Save " + tbl.currentRow().get("Name") + " " + tbl.currentRow().get("Qty"));
                            tbl.acceptChangesAll();
                            yield CompletableFuture.completedFuture(null);
                        }
                        case "lastCommittedId" -> 1L;
                        case "deleteAsync" -> {
                            calls.add("Delete " + args[0] + " " + args[1]);
                            tblList.clearRows();
                            yield CompletableFuture.completedFuture(null);
                        }
                        default -> throw new AssertionError(method.getName());
                    });
            var opening = DataFormContext.createWithDataSource(name, source).setStartAction(DataFormAction.Insert);
            onFx(() -> {
                var created = new ListForm();
                var events = new ArrayList<BroadcasterArgs>();
                IBroadcasterListener listener = args -> {
                    events.add(args);
                    throw new IllegalStateException("remote listener");
                };
                Broadcaster.add(listener);
                try {
                    created.setup(opening).toCompletableFuture().join();
                    var edtName = created.editor("Name");
                    var edtQty = created.editor("Qty");
                    assertTrue(edtName.isEditable());
                    created.runAction(DataFormAction.Save);
                    assertTrue(calls.isEmpty());
                    edtName.setText("Remote");
                    edtQty.setText("bad");
                    created.runAction(DataFormAction.Save);
                    assertTrue(calls.isEmpty());
                    assertEquals("bad", edtQty.getText());
                    assertEquals(DataFormState.Insert, created.formState());
                    assertTrue(events.isEmpty());
                    edtQty.setText("42");
                    var before = List.copyOf(Window.getWindows());
                    created.runAction(DataFormAction.Save);
                    checkSaveNotes(before, " remote listener");
                    assertEquals(DataFormState.Edit, created.formState());
                    assertEquals(List.of("Save Remote 42"), calls);
                    assertEquals(1, events.size());
                    var event = events.getFirst();
                    assertSame(created, event.sender());
                    assertEquals("DataModule.Saved", event.eventName());
                    assertEquals(Map.of("ModuleName", definition.name(), "Id", 1L, "WasInsert", true), event.params());
                    assertFalse(edtName.isEditable());
                    created.runAction(DataFormAction.List);
                    created.accept = true;
                    assertThrows(CompletionException.class, () -> created.runAction(DataFormAction.Delete));
                    assertEquals(0, created.questions);
                    tblList.currentRow().set("Version", "v1");
                    created.runAction(DataFormAction.Delete);
                    assertEquals(List.of("Save Remote 42", "List", "Delete 1 v1", "List"), calls);
                    assertNull(created.listCurrentRow());
                } finally {
                    Broadcaster.remove(listener);
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Both commands are available only for an item, including with a hidden pane. */
    @Test
    void operatesHomeMenu(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        new SqlStore(connection).execSql("insert into Customer values (1, 'Alice')");
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    created.checkInspector();
                } finally {
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Checks the actual warning and success windows without counting earlier saves. */
    private static void checkSaveNotes(List<Window> before, String detail) {
        var notes = Window.getWindows().stream().filter(window -> !before.contains(window))
                .filter(DesktopNote.class::isInstance).map(DesktopNote.class::cast).toList();
        assertEquals(2, notes.size());
        assertTrue(notes.stream().anyMatch(note -> DesktopNoteType.Success.name().equals(note.getTitle())));
        var warning = notes.stream().filter(note -> DesktopNoteType.Warning.name().equals(note.getTitle()))
                .findFirst().orElseThrow();
        var edtMessage = (TextArea) warning.getScene().lookup(".text-area");
        assertEquals("The item was saved, but the save notification failed." + detail, edtMessage.getText());
    }
    /** A committed insert and update stay successful if synchronous delivery fails. */
    @Test
    void separatesNotificationFailures(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create(name).setStartAction(DataFormAction.Insert);
        var events = new ArrayList<BroadcasterArgs>();
        var errors = new ArrayList<Throwable>();
        IBroadcasterListener listener = args -> {
            events.add(args);
            throw new IllegalStateException(events.size() == 1 ? "listener" : null);
        };
        var thread = onFx(Thread::currentThread);
        var previous = thread.getUncaughtExceptionHandler();
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    thread.setUncaughtExceptionHandler((sender, error) -> errors.add(error));
                    Broadcaster.add(listener);
                    for (boolean insert : List.of(true, false)) {
                        created.editor("Name").setText(insert ? "Alice" : "Bob");
                        var before = List.copyOf(Window.getWindows());
                        created.runAction(DataFormAction.Save);
                        checkSaveNotes(before, insert ? " listener" : "");
                        assertEquals(DataFormState.Edit, created.formState());
                        assertTrue(created.listIsDirty());
                        var event = events.getLast();
                        assertSame(created, event.sender());
                        assertEquals("DataModule.Saved", event.eventName());
                        assertEquals(Map.of("ModuleName", definition.name(), "Id", module.lastCommittedId(),
                                "WasInsert", insert), event.params());
                    }
                    assertEquals(2, events.size());
                    created.runAction(DataFormAction.List);
                    created.checkId(((Number) module.lastCommittedId()).intValue());
                    assertEquals("Bob", created.listCurrentRow().get("Name"));
                } finally {
                    Broadcaster.remove(listener);
                    created.closeForm();
                }
                return null;
            });
            onFx(() -> {
                assertTrue(errors.isEmpty(), errors::toString);
                return null;
            });
        } finally {
            thread.setUncaughtExceptionHandler(previous);
        }
    }
    /** A late SELECT cannot consume a notification received after the query started. */
    @Test
    void preservesInvalidations(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        try (var module = definition.create()) {
            var queries = new ArrayList<CompletableFuture<Integer>>();
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[] { IDataModule.class }, (proxy, method, args) -> {
                        if ("listSelectAsync".equals(method.getName())) {
                            var pending = new CompletableFuture<Integer>();
                            queries.add(pending);
                            return pending;
                        }
                        return method.invoke(module, args);
                    });
            var opening = DataFormContext.createWithDataSource(name, source);
            onFx(() -> {
                var created = new ListForm();
                try {
                    var setup = created.setup(opening);
                    queries.getFirst().complete(0);
                    setup.toCompletableFuture().join();
                    var params = Map.<String, Object>of("ModuleName", definition.name().toUpperCase(java.util.Locale.ROOT));
                    Broadcaster.send("Document.Posted", this, Map.of("ModuleName", "Other"));
                    Broadcaster.send("DataModule.Saved", this);
                    Broadcaster.send("Other", this, params);
                    assertFalse(created.listIsDirty());
                    for (var event : List.of("datamodule.saved", "DOCUMENT.POSTED")) {
                        int count = queries.size();
                        Broadcaster.send(event, this, params);
                        assertTrue(created.listIsDirty());
                        assertEquals(count, queries.size());
                        var first = created.execute(DataFormAction.List);
                        Broadcaster.send(event, this, params);
                        queries.getLast().complete(0);
                        first.toCompletableFuture().join();
                        assertTrue(created.listIsDirty());
                        var next = created.execute(DataFormAction.List);
                        queries.getLast().complete(0);
                        next.toCompletableFuture().join();
                        assertFalse(created.listIsDirty());
                        assertEquals(count + 2, queries.size());
                    }
                } finally {
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Runs the protected list flow using actual SQL, filters and JavaFX selection. */
    @Test
    void selectsLocalList(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        new SqlStore(connection).execSql("insert into Customer values (1, 'Alice'), (2, 'Bob'), (3, 'Zoe')");
        definition.selectList().add("All", "select Id, Name from Customer order by Id");
        definition.selectList().add("Some", "select Id, Name from Customer where Id <> 2 order by Id")
                .setDisplayLabels(Map.of("Name", "Customers"))
                .addFilter("Name", "Name", DataFieldType.String);
        definition.selectList().add("Broken", "select Id, Name from MissingTable")
                .setDisplayLabels(Map.of("Name", "Wrong label"))
                .addFilter("Name", "Name", DataFieldType.String);
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    created.checkList();
                } finally {
                    created.closeForm();
                }
                assertEquals(2, module.listTable().rows().size());
                return null;
            });
        }
    }
    /** Uses the effective local module definition and leaves the caller's module open. */
    @Test
    void initializesLocalPage(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = DesktopRegistry.createDataForm(name.toLowerCase(java.util.Locale.ROOT));
                assertNotSame(created, form.create());
                created.setup(opening).toCompletableFuture().join();
                try {
                    assertSame(module, created.module());
                    assertSame(module, created.itemPage().context().module());
                    assertSame(module.itemTable(), created.itemPage().context().topTableUiInfo().table());
                    assertTrue(created.itemPage().isBindingDone());
                    assertSame(created, created.itemPage().dataForm());
                    assertSame(opening.registryFinder(), created.itemPage().context().registryFinder());
                } finally {
                    created.closeForm();
                }
                assertNotNull(module.itemTable());
                assertFalse(created.itemPage().isBindingDone());
                return null;
            });
        }
    }
    /** Rejects missing declarations and incompatible local modules before form construction. */
    @Test
    void rejectsWrongModule(@TempDir Path directory) throws Exception {
        assertThrows(IllegalArgumentException.class, () -> DataFormContext.create(" "));
        assertThrows(NoSuchElementException.class, () -> DataFormContext.create("missing" + name));
        try (var empty = new DataModule()) {
            assertThrows(IllegalArgumentException.class, () -> DataFormContext.create(name, empty));
        }
        prepareDatabase(directory);
        try (var module = definition.create()) {
            form.setModule(" ");
            assertEquals(name, form.module());
            assertThrows(NoSuchElementException.class, () -> DataFormContext.create(name, module));
            form.setModule("missing" + name);
            assertThrows(NoSuchElementException.class, () -> DataFormContext.create(name, module));
            var other = new ModuleDef();
            other.setName(form.module());
            DataRegistry.modules().add(other);
            try {
                var failure = assertThrows(TripousDesktopException.class, () -> DataFormContext.create(name, module));
                assertTrue(failure.getMessage().contains(definition.name()));
            } finally {
                DataRegistry.modules().remove(other);
            }
        }
    }
    /** Rejects an ordinary AppForm before it can become the data form instance. */
    @Test
    void rejectsWrongType() throws Exception {
        form.setClassName(AppForm.class.getName());
        try (var source = new DataModule()) {
            var opening = DataFormContext.createWithDataSource(name, source);
            onFx(() -> {
                assertThrows(IllegalStateException.class, opening::createForm);
                assertNull(opening.form());
                return null;
            });
        }
    }

    //  ● Remote openings
    /** Uses private definitions instead of global definitions with the same names. */
    @Test
    void privateRegistryAndRemoteSource() throws Exception {
        var remote = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                new Class<?>[] { IDataModule.class }, (proxy, method, args) -> {
                    throw new AssertionError("Unexpected data operation: " + method.getName());
                });
        var incompleteForm = new FormDef() {
            /** Simulates an incomplete definition supplied by a custom finder. */
            @Override
            public String module() {
                return "";
            }
        };
        var privateForm = new FormDef();
        privateForm.setName(name);
        privateForm.setModule(definition.name());
        var privateModule = new ModuleDef();
        privateModule.setName(definition.name());
        var finder = new IRegistryItemFinder() {
            /** Supplies only the requested form. */
            public FormDef findForm(String key) {
                if ("Incomplete".equals(key)) {
                    return incompleteForm;
                }
                return name.equalsIgnoreCase(key) ? privateForm : null;
            }
            /** Supplies only the private module. */
            public ModuleDef findModule(String key) {
                return privateModule.name().equalsIgnoreCase(key) ? privateModule : null;
            }
            /** No lookup is needed to open a context. */
            public LookupDef findLookup(String key) {
                throw new AssertionError(key);
            }
            /** No locator is needed to open a context. */
            public LocatorDef findLocator(String key) {
                throw new AssertionError(key);
            }
        };
        onFx(() -> {
            var previous = Ui.mainWindow();
            var owner = new Stage();
            try {
                Ui.setMainWindow(owner);
                assertThrows(TripousDesktopException.class,
                        () -> DataFormContext.createWithDataSource("Incomplete", remote, null, finder));
                var opening = DataFormContext.createWithDataSource(name, remote, null, finder);
                assertSame(owner, opening.caller());
                assertSame(privateForm, opening.formDef());
                assertSame(privateModule, opening.moduleDef());
                assertSame(finder, opening.registryFinder());
                assertSame(remote, opening.dataSource());
                assertNull(opening.module());
                opening.setReferenceDataSourceFactory(key -> {
                    assertEquals("Reference", key);
                    return CompletableFuture.completedFuture(remote);
                });
                assertSame(remote, opening.referenceDataSourceFactory().apply("Reference").toCompletableFuture().join());
                var caller = new Stage();
                assertSame(caller, DataFormContext.createWithDataSource(name, remote, caller).caller());
                assertThrows(NullPointerException.class, () -> DataFormContext.createWithDataSource(name, null));
            } finally {
                Ui.setMainWindow(previous);
            }
            return null;
        });
    }

    //  ● Dialogs
    /** A failed convenience opening must release the module that the caller cannot retrieve. */
    @Test
    void releasesUnreturnedModule(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        TypeStore.register(FailingForm.class);
        form.setClassName(FailingForm.class.getName());
        try {
            var stage = onFx(() -> DataFormContext.showFormModal(name));
            var error = assertThrows(ExecutionException.class,
                    () -> stage.toCompletableFuture().get(10, TimeUnit.SECONDS));
            assertEquals("Opening failed", error.getCause().getMessage());
            assertNotNull(FailingForm.captured);
            assertNull(FailingForm.captured.itemTable());
        } finally {
            if (FailingForm.captured != null) {
                FailingForm.captured.close();
                FailingForm.captured = null;
            }
        }
    }
    /** A later selection supersedes the saved key, which remains a fallback without a selection. */
    @Test
    void returnsSelectedKey(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        store.execSql("insert into Customer values (1, 'Alice'), (2, 'Bob')");
        for (boolean empty : List.of(false, true)) {
            var opening = DataFormContext.create(name).setStartAction(DataFormAction.Edit).setRowId(1L);
            try (var module = opening.module()) {
                onFx(() -> {
                    var result = AppFormDialog.showModalDataForm(opening).toCompletableFuture();
                    var data = opening.dataForm();
                    try {
                        data.currentRow().set("Name", empty ? "One" : "Another");
                        data.execute(DataFormAction.Save).toCompletableFuture().join();
                        assertEquals(1, ((Number) module.lastCommittedId()).intValue());
                        if (empty) {
                            store.execSql("delete from Customer");
                        }
                        data.execute(DataFormAction.List).toCompletableFuture().join();
                        if (!empty) {
                            module.listTable().dataView().moveTo(1);
                        }
                        data.execute(DataFormAction.Ok).toCompletableFuture().join();
                        assertSame(opening, result.getNow(null));
                        assertEquals(ModalResult.Ok, opening.modalResult());
                        assertEquals(empty ? 1 : 2, ((Number) opening.resultData()).intValue());
                    } finally {
                        data.closeForm();
                    }
                    return null;
                });
            }
        }
    }
    /** Uses actual questions to test unposted fields and detail cells with a clean work table. */
    private void verifyNonmodalDraft(boolean remote, String field) throws Exception {
        try (var module = definition.create()) {
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[] { IDataModule.class }, (proxy, method, args) -> method.invoke(module, args));
            var opening = DataFormContext.createWithDataSource(name, remote ? source : module)
                    .setStartAction(DataFormAction.Edit).setRowId(1L);
            var stage = onFx(() -> {
                var pager = new TabPane();
                var workspace = new AppFormPagerHandler(pager);
                var host = new Stage();
                host.setScene(new Scene(pager, 900, 600));
                host.show();
                workspace.showDataForm(opening);
                return host;
            });
            var data = opening.dataForm();
            try {
                var edt = onFx(() -> {
                    var top = data.itemPage().context().topTableUiInfo();
                    stage.getScene().getRoot().applyCss();
                    stage.getScene().getRoot().layout();
                    if ("Lines".equals(field)) {
                        var grid = top.detailList().getFirst().grid();
                        grid.getSelectionModel().clearAndSelect(0);
                        return EditableGridTest.editor(grid, 0, TextField.class);
                    }
                    var control = top.fieldList().stream().filter(info -> field.equals(info.fieldName()))
                            .findFirst().orElseThrow().control();
                    control.requestFocus();
                    return control instanceof DatePicker picker ? picker.getEditor() : (TextField) control;
                });
                onFx(() -> {
                    var owner = stage.getScene().getFocusOwner();
                    assertSame(edt, owner instanceof DatePicker picker ? picker.getEditor() : owner, field + " before F5");
                    edt.setText("bad");
                    data.execute(DataFormAction.Insert).toCompletableFuture().join();
                    assertEquals(DataFormState.Edit, data.formState());
                    assertEquals("bad", edt.getText());
                    assertFalse(module.hasChanges());
                    return null;
                });
                for (var action : List.of(DataFormAction.List, DataFormAction.Cancel, DataFormAction.Refresh,
                        DataFormAction.RefreshList, DataFormAction.Close)) {
                    onFx(() -> {
                        if (action == DataFormAction.Close) {
                            Event.fireEvent(data.parentTabPage(), new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                        } else if (action == DataFormAction.RefreshList && !"Lines".equals(field)) {
                            var btn = data.getTop().lookupAll(".button").stream().filter(Button.class::isInstance)
                                    .map(Button.class::cast).filter(button -> button.getTooltip() != null
                                            && button.getTooltip().getText().contains("Ctrl+F5")).findFirst().orElseThrow();
                            EditableGridTest.click(btn);
                        } else if (action == DataFormAction.List) {
                            stage.getScene().getFocusOwner().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                                    KeyCode.F5, false, false, false, false));
                        } else {
                            data.execute(action);
                        }
                        return null;
                    });
                    onFx(() -> {
                        answer("No");
                        return null;
                    });
                    onFx(() -> {
                        assertFalse(data.isDisposed());
                        assertEquals(DataFormState.Edit, data.formState());
                        assertEquals("bad", edt.getText(), field + " after " + action);
                        assertSame(stage.getScene(), edt.getScene());
                        var owner = stage.getScene().getFocusOwner();
                        assertSame(edt, owner instanceof DatePicker picker ? picker.getEditor() : owner, field + " after " + action);
                        if (!"Name".equals(field)) {
                            assertFalse(module.hasChanges());
                        }
                        return null;
                    });
                }
                onFx(() -> {
                    if ("Lines".equals(field)) {
                        edt.setText("02");
                        data.execute(DataFormAction.Insert).toCompletableFuture().join();
                        assertEquals(DataFormState.Edit, data.formState(), "Do not replace an active detail draft");
                        assertEquals("02", edt.getText());
                    }
                    data.execute(DataFormAction.List);
                    return null;
                });
                onFx(() -> {
                    answer("Yes");
                    return null;
                });
                onFx(() -> {
                    assertEquals(DataFormState.List, data.formState());
                    return null;
                });
            } finally {
                onFx(() -> {
                    data.closeForm();
                    stage.close();
                    return null;
                });
            }
        }
    }
    /** Exercises both direct and supplied sources with incomplete nonmodal input. */
    @Test
    void protectsNonmodalDrafts(@TempDir Path directory) throws Exception {
        var store = prepareDetails(directory);
        store.execSql("alter table Customer add Qty integer");
        store.execSql("alter table Customer add Day date");
        definition.table().addInteger("Qty");
        definition.table().addDate("Day");
        for (boolean remote : List.of(false, true)) {
            for (var field : List.of("Qty", "Day", "Lines", "Name")) {
                verifyNonmodalDraft(remote, field);
            }
        }
    }
    /** Declining X preserves an invalid draft. Accepting discards it without publishing a key. */
    @Test
    void protectsWindowClose(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        store.execSql("alter table Customer add Qty integer");
        store.execSql("insert into Customer values (1, 'Alice', 2)");
        definition.table().addInteger("Qty");
        verifyWindowClose(false);
    }
    /** The same refusal protects an unposted detail editor before any work row changes. */
    @Test
    void protectsDetailClose(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var store = new SqlStore(connection);
        store.execSql("insert into Customer values (1, 'Alice')");
        store.execSql("create table Lines (Id integer primary key, CustomerId integer, Qty integer)");
        store.execSql("insert into Lines values (10, 1, 2)");
        var lines = definition.table().addDetail("Lines", "Id", "CustomerId");
        lines.addInt64Id();
        lines.addInt64("CustomerId");
        lines.addInteger("Qty");
        verifyWindowClose(true);
    }
    /** A clean list closes without a question, but X cannot bypass an excluded Cancel. */
    @Test
    void checksModalCancelPolicy(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create(name).setInvalidActions(EnumSet.of(DataFormAction.Cancel));
        try (var module = opening.module()) {
            var result = onFx(() -> AppFormDialog.showModalDataForm(opening).toCompletableFuture());
            onFx(() -> {
                var data = opening.dataForm();
                try {
                    requestClose(data);
                    assertFalse(result.isDone());
                    opening.setInvalidActions(EnumSet.noneOf(DataFormAction.class));
                    data.updateUi();
                    requestClose(data);
                    assertSame(opening, result.getNow(null));
                    assertEquals(ModalResult.Cancel, opening.modalResult());
                    assertNotNull(module.itemTable());
                } finally {
                    data.closeForm();
                }
                return null;
            });
        }
    }
    /** Enables column filters across list refreshes and leaves all item details unchanged. */
    @Test
    void limitsFiltersToList(@TempDir Path directory) throws Exception {
        prepareDetails(directory);
        var opening = DataFormContext.create(name);
        try (var module = opening.module()) {
            onFx(() -> {
                var created = new ListForm();
                try {
                    created.setup(opening).toCompletableFuture().join();
                    created.checkFilterPanel(false);
                    created.setListFilterPanelVisible(true);
                    created.checkFilterPanel(true);
                    created.runAction(DataFormAction.RefreshList);
                    created.checkFilterPanel(true);
                    created.runAction(DataFormAction.Edit);
                    var grid = created.itemPage().getDetailInfo("Lines").grid();
                    assertFalse(grid.getColumns().isEmpty());
                    assertTrue(grid.getColumns().stream().allMatch(column -> column.getGraphic() == null));
                } finally {
                    created.closeForm();
                }
                return null;
            });
        }
    }
    /** Uses one prompt for tab X or a menu batch and closes only pager-owned modules. */
    @Test
    void protectsTabClosure(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        var opening = DataFormContext.create("middle", name).setStartAction(DataFormAction.Insert);
        var lastOpening = DataFormContext.create("last", name);
        try (var module = opening.module(); var lastModule = lastOpening.module()) {
            var stage = onFx(() -> {
                var pager = new TabPane();
                var workspace = new AppFormPagerHandler(pager);
                workspace.setTabHeaderContextMenuVisible(true);
                var host = new Stage();
                host.setScene(new Scene(pager, 800, 600));
                host.show();
                var first = workspace.showDataForm(name, pager);
                var owned = first.module();
                assertSame(first, workspace.showDataForm(name));
                var middle = workspace.showDataForm(opening);
                workspace.showDataForm(lastOpening);
                middle.parentTabPage().getContextMenu().getItems().get(2).fire();
                assertTrue(first.isDisposed());
                assertNull(owned.itemTable());
                return host;
            });
            try {
                onFx(() -> {
                    answer("No");
                    return null;
                });
                onFx(() -> {
                    assertFalse(lastOpening.dataForm().isDisposed());
                    assertFalse(opening.dataForm().isDisposed());
                    Event.fireEvent(opening.dataForm().parentTabPage(), new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                    return null;
                });
                onFx(() -> {
                    answer("Yes");
                    return null;
                });
                onFx(() -> {
                    assertTrue(opening.dataForm().isDisposed());
                    assertNotNull(module.itemTable());
                    lastOpening.dataForm().execute(DataFormAction.Close).toCompletableFuture().join();
                    assertTrue(((TabPane) stage.getScene().getRoot()).getTabs().isEmpty());
                    assertNotNull(lastModule.itemTable());
                    return null;
                });
            } finally {
                onFx(() -> {
                    stage.close();
                    return null;
                });
            }
        }
    }
    /** Opens the registered subclass and returns its typed context after acceptance. */
    @Test
    void opensModal(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        TypeStore.register(AcceptingForm.class);
        form.setClassName(AcceptingForm.class.getName());
        var stage = onFx(() -> DataFormContext.showFormModal(name, DataFormAction.Edit, 5000000000L));
        var result = stage.toCompletableFuture().get(10, TimeUnit.SECONDS);
        try (var module = result.module()) {
            assertEquals(ModalResult.Ok, result.modalResult());
            assertEquals(FormDisplayMode.Dialog, result.displayMode());
            assertEquals(DataFormAction.Edit, result.startAction());
            assertEquals(5000000000L, result.rowId());
            assertInstanceOf(AcceptingForm.class, result.dataForm());
            assertSame(result, result.dataForm().dataFormContext());
            assertTrue(result.dataForm().isDisposed());
        }
    }
}
