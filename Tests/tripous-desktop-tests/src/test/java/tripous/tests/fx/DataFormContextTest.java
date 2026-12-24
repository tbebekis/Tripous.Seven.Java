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
import java.util.EnumSet;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.DataFieldType;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.IDataModule;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the data form opening contract independently of list and item actions. */
public class DataFormContextTest extends FxTest {
    private final String name = "Orders" + UUID.randomUUID();
    private final ModuleDef definition = new ModuleDef();
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private FormDef form;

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
            cboSelectList.getSelectionModel().select(2);
            assertThrows(CompletionException.class, () -> execute(DataFormAction.List).toCompletableFuture().join());
            assertTrue(listIsDirty());
            checkId(3);
            cboSelectList.getSelectionModel().select(1);
            execute(DataFormAction.List).toCompletableFuture().join();
            assertFalse(listIsDirty());
            checkId(3);
        }
    }

    //  ● Fixture
    /** Defines the registered form and its local module without opening a connection. */
    @BeforeEach
    void register() {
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
    /** Releases only registrations owned by this test. */
    @AfterEach
    void unregister() {
        DesktopRegistry.forms().remove(form);
        DataRegistry.modules().remove(definition);
        if (name.equals(connection.name())) {
            Db.connections().remove(name);
            DbSchemas.remove(name);
        }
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
    /** Runs the protected list flow using actual SQL, filters and JavaFX selection. */
    @Test
    void selectsLocalList(@TempDir Path directory) throws Exception {
        prepareDatabase(directory);
        new SqlStore(connection).execSql("insert into Customer values (1, 'Alice'), (2, 'Bob'), (3, 'Zoe')");
        definition.selectList().add("All", "select Id, Name from Customer order by Id");
        definition.selectList().add("Some", "select Id, Name from Customer where Id <> 2 order by Id")
                .addFilter("Name", "Name", DataFieldType.String);
        definition.selectList().add("Broken", "select Id, Name from MissingTable")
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
            form.setModule("missing" + name);
            assertThrows(NoSuchElementException.class, () -> DataFormContext.create(name, module));
            var other = new ModuleDef();
            other.setName(form.module());
            DataRegistry.modules().add(other);
            try {
                assertThrows(IllegalArgumentException.class, () -> DataFormContext.create(name, module));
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
        var privateForm = new FormDef();
        privateForm.setName(name);
        privateForm.setModule(definition.name());
        var privateModule = new ModuleDef();
        privateModule.setName(definition.name());
        var finder = new IRegistryItemFinder() {
            /** Supplies only the requested form. */
            public FormDef findForm(String key) {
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
