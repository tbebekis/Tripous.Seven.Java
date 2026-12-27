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
import java.util.EnumSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataFieldType;
import tripous.data.DataModule;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.IDataModule;
import tripous.data.LocatorActions;
import tripous.data.LocatorDef;
import tripous.data.LocatorRequest;
import tripous.data.LocatorResult;
import tripous.data.LocatorResultStatus;
import tripous.data.LookupDef;
import tripous.data.LookupSource;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.data.TableDef;
import tripous.desktop.fx.AppFormDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.IDetailReferenceSource;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.LocatorBox;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.ReferenceMenuActionType;
import tripous.desktop.fx.ReferenceMenuCommandContext;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises actual reference menus and dialogs over SQLite and a deferred source. */
public class ReferenceDialogTest extends FxTest {
    private final String name = "Orders" + UUID.randomUUID();
    private final String child = "Countries" + UUID.randomUUID();
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private final ModuleDef orders = new ModuleDef();
    private final ModuleDef countries = new ModuleDef();
    private final CompletableFuture<IDataModule> factory = new CompletableFuture<>();
    private final CompletableFuture<LookupSource> reload = new CompletableFuture<>();
    private final CompletableFuture<LocatorResult> search = new CompletableFuture<>();
    private TableDef lines;
    private boolean reloadRequested;
    private LocatorRequest request;
    private LookupDef lookup;
    private LocatorDef locator;
    private DataModule parent;
    private DataModule supplied;
    private Stage stage;
    private DataForm form;
    private Page page;
    private final String previousConnection = DbConfig.defaultConnectionName();

    /** Records failures for assertions instead of opening the global error window. */
    public static class Page extends ItemPage {
        private CompletableFuture<?> completion;
        private ReferenceMenuActionType dispatched;
        private ReferenceMenuCommandContext captured;

        //  ● Commands
        /** Keeps the original completion available after the menu is hidden. */
        @Override
        public CompletionStage<?> execute(ReferenceMenuCommandContext command) {
            captured = command;
            completion = super.execute(command).toCompletableFuture();
            return completion.handle((result, failure) -> null);
        }
        /** Records ShowList dispatch before running the standard behavior. */
        @Override
        public CompletionStage<DataFormContext> executeReferenceShowList(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.ShowList;
            return super.executeReferenceShowList(command);
        }
        /** Records Reload dispatch before running the standard behavior. */
        @Override
        public CompletionStage<Void> executeReferenceReload(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.Reload;
            return super.executeReferenceReload(command);
        }
        /** Records View dispatch before running the standard behavior. */
        @Override
        public CompletionStage<DataFormContext> executeReferenceView(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.View;
            return super.executeReferenceView(command);
        }
        /** Records Edit dispatch before running the standard behavior. */
        @Override
        public CompletionStage<DataFormContext> executeReferenceEdit(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.Edit;
            return super.executeReferenceEdit(command);
        }
        /** Records Add dispatch before running the standard behavior. */
        @Override
        public CompletionStage<DataFormContext> executeReferenceAdd(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.Add;
            return super.executeReferenceAdd(command);
        }
        /** Records Clear dispatch before running the standard behavior. */
        @Override
        public CompletionStage<Void> executeReferenceClear(ReferenceMenuCommandContext command) {
            dispatched = ReferenceMenuActionType.Clear;
            return super.executeReferenceClear(command);
        }
    }

    //  ● Fixture
    /** Defines master and detail fields against the same target. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        TypeStore.register(Page.class);
        connection.setName(name);
        connection.setConnectionString("Database=" + directory.resolve("dialogs.db"));
        Db.connections().add(connection);
        DbConfig.setDefaultConnectionName(name);
        var store = new SqlStore(connection);
        store.execSql("create table Country (Id integer primary key, Name text)");
        store.execSql("insert into Country values (1,'First'), (2,'Second')");
        store.execSql("create table Orders (Id integer primary key, CountryId integer)");
        store.execSql("insert into Orders values (10, 1)");
        store.execSql("create table Lines (Id integer primary key, OrderId integer, CountryId integer)");
        store.execSql("insert into Lines values (11, 10, 1)");
        lookup = DataRegistry.addLookup(name).setConnectionName(name).setTableName("Country").setForm(child);
        locator = DataRegistry.addLocator(child).setSource("Country").setForm(child).setAllowedActions(LocatorActions.all());
        locator.add("Id", DataFieldType.Integer);
        locator.addFields("Name");
        locator.addSearchFields("Name");
        locator.addResultFields("Id", "Name");
        locator.addListVisibleFields("Name");
        countries.setName(child);
        countries.setConnectionName(name);
        countries.table().setName("Country");
        countries.table().addIntegerId();
        countries.table().addString("Name");
        orders.setName(name);
        orders.setConnectionName(name);
        orders.table().setName("Orders");
        orders.table().addIntegerId();
        orders.table().addInteger("CountryId").setLookupSource(name);
        lines = orders.table().addDetail("Lines", "Id", "OrderId");
        lines.addIntegerId();
        lines.addInteger("OrderId");
        lines.addInteger("CountryId").setLookupSource(name);
        DataRegistry.modules().add(orders);
        DataRegistry.modules().add(countries);
        DesktopRegistry.addForm(name, name, "Tests").setItemClassName(Page.class.getName());
        DesktopRegistry.addForm(child, child, "Tests");
    }
    /** Forwards item operations and defers the remote reference services. */
    private IDataModule proxy() {
        return (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                new Class<?>[] { IDataModule.class, IDetailReferenceSource.class }, (sender, method, args) -> switch (method.getName()) {
                    case "getLookup" -> lookup.create();
                    case "reloadLookupAsync" -> {
                        reloadRequested = true;
                        yield reload;
                    }
                    case "searchLocatorAsync" -> {
                        request = (LocatorRequest) args[1];
                        yield search;
                    }
                    default -> method.invoke(parent, args);
                });
    }
    /** Opens the parent in Edit with an actual JavaFX scene. */
    private void open(boolean remote) throws Exception {
        parent = orders.create();
        var opening = DataFormContext.createWithDataSource(name, remote ? proxy() : parent)
                .setStartAction(DataFormAction.Edit).setRowId(10);
        if (remote) {
            supplied = countries.create();
            opening.setReferenceDataSourceFactory(ignored -> factory);
        }
        onFx(() -> {
            form = opening.createForm();
            form.setup(opening).toCompletableFuture().join();
            page = (Page) form.itemPage();
            stage = new Stage();
            stage.setScene(new Scene(form, 900, 600));
            stage.show();
            return null;
        });
    }
    /** Finds the displayed child opening. */
    private static DataFormContext dialog() {
        return Window.getWindows().stream().filter(AppFormDialog.class::isInstance)
                .map(window -> (DataFormContext) ((AppFormDialog) window).context()).findFirst().orElse(null);
    }
    /** Runs a menu item on a field or an active grid cell. */
    private void start(ReferenceMenuActionType action, boolean detail) throws Exception {
        onFx(() -> {
            Control caller;
            if (detail) {
                var grid = page.getDetailInfo("Lines").grid();
                grid.getSelectionModel().selectFirst();
                if (lines.findField("CountryId").isLocator()) {
                    var edt = EditableGridTest.editor(grid, 0, TextField.class);
                    caller = (Button) edt.getParent().lookup(".locator-box-menu-button");
                } else {
                    caller = EditableGridTest.editor(grid, 0, ComboBox.class);
                }
            } else {
                var editor = page.context().topTableUiInfo().fieldList().stream()
                        .filter(info -> "CountryId".equals(info.fieldName())).findFirst().orElseThrow().control();
                caller = editor instanceof LocatorBox box ? box.menuButton() : (Control) editor;
            }
            caller.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 1, 1, 1, 1, false, null));
            var item = ReferenceContextMenuTest.item(caller, action);
            assertFalse(item.isDisable());
            page.dispatched = null;
            item.fire();
            caller.getContextMenu().hide();
            assertSame(action, page.dispatched);
            assertNotNull(page.completion);
            return null;
        });
    }
    /** Changes the accepted key independently of the opening key. */
    private DataFormContext chooseSecond() throws Exception {
        awaitFx(() -> dialog() != null, "reference dialog");
        return onFx(() -> {
            var childContext = dialog();
            var data = childContext.dataForm();
            if (data.formState() != DataFormState.List) {
                data.execute(DataFormAction.List).toCompletableFuture().join();
            }
            childContext.dataSource().listTable().dataView().moveTo(1);
            data.execute(DataFormAction.Ok).toCompletableFuture().join();
            assertTrue(data.isDisposed());
            return childContext;
        });
    }
    /** Closes windows and releases the test's own registries and sources. */
    @AfterEach
    void release() throws Exception {
        onFx(() -> {
            if (dialog() != null) {
                dialog().dataForm().closeForm();
            }
            if (form != null) {
                form.closeForm();
            }
            if (stage != null) {
                stage.close();
            }
            return null;
        });
        if (supplied != null) {
            supplied.close();
        }
        if (parent != null) {
            parent.close();
        }
        DesktopRegistry.forms().remove(name);
        DesktopRegistry.forms().remove(child);
        DataRegistry.modules().remove(orders);
        DataRegistry.modules().remove(countries);
        DataRegistry.lookups().remove(lookup);
        DataRegistry.locators().remove(locator);
        DbConfig.setDefaultConnectionName(previousConnection);
        Db.connections().remove(name);
        DbSchemas.remove(name);
    }

    //  ● Reference commands
    /** Direct calls must honor the original menu action, its page and the current key. */
    @Test
    void checksDirectCommands() throws Exception {
        open(false);
        start(ReferenceMenuActionType.Reload, false);
        page.completion.get(5, TimeUnit.SECONDS);
        onFx(() -> {
            var command = page.captured;
            assertTrue(page.canExecute(command));
            try (var other = new ItemPage()) {
                assertFalse(other.canExecute(command));
                other.executeReferenceReload(command).toCompletableFuture().join();
            }
            assertNull(page.executeReferenceShowList(command).toCompletableFuture().join());
            assertNull(page.executeReferenceAdd(command).toCompletableFuture().join());
            assertNull(page.executeReferenceEdit(command).toCompletableFuture().join());
            assertNull(page.executeReferenceView(command).toCompletableFuture().join());
            page.executeReferenceClear(command).toCompletableFuture().join();
            assertEquals(1, parent.currentRow().get("CountryId"));
            assertNull(dialog());
            return null;
        });
        start(ReferenceMenuActionType.Clear, false);
        page.completion.get(5, TimeUnit.SECONDS);
        onFx(() -> {
            assertNull(parent.currentRow().get("CountryId"));
            var command = page.captured;
            parent.currentRow().set("CountryId", 2);
            assertFalse(command.isCurrent());
            page.executeReferenceClear(command).toCompletableFuture().join();
            assertEquals(2, parent.currentRow().get("CountryId"));
            return null;
        });
    }

    //  ● Reference dialogs
    /** The accepted row overrides the original edit key and the temporary module is released. */
    @Test
    void acceptsLocalEdit() throws Exception {
        open(false);
        start(ReferenceMenuActionType.Edit, false);
        var result = chooseSecond();
        assertSame(result, page.completion.get(5, TimeUnit.SECONDS));
        assertEquals(2, parent.currentRow().get("CountryId"));
        assertNull(result.module().itemTable());
    }
    /** The dialog may take focus without cancelling the active lookup cell. */
    @Test
    void acceptsGridEdit() throws Exception {
        open(false);
        start(ReferenceMenuActionType.Edit, true);
        chooseSecond();
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(2, parent.getTable("Lines").currentRow().get("CountryId"));
        assertEquals(1, parent.currentRow().get("CountryId"));
    }
    /** A remote grid keeps its editor until both the opening and the refresh finish. */
    @Test
    void acceptsRemoteGrid() throws Exception {
        open(true);
        start(ReferenceMenuActionType.Edit, true);
        factory.complete(supplied);
        chooseSecond();
        awaitFx(() -> reloadRequested, "lookup reload");
        assertEquals(1, parent.getTable("Lines").currentRow().get("CountryId"));
        reload.complete(lookup.create());
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(2, parent.getTable("Lines").currentRow().get("CountryId"));
        assertNotNull(supplied.itemTable());
    }
    /** A late factory must not show a dialog after editing permission is revoked. */
    @Test
    void skipsStaleOpening() throws Exception {
        open(true);
        start(ReferenceMenuActionType.ShowList, false);
        onFx(() -> {
            page.setReadOnly(true);
            assertFalse(page.canExecute(page.captured));
            var denied = page.executeReferenceShowList(page.captured).toCompletableFuture();
            assertTrue(denied.isDone());
            assertNull(denied.join());
            return null;
        });
        factory.complete(supplied);
        assertNull(page.completion.get(5, TimeUnit.SECONDS));
        assertNull(onFx(ReferenceDialogTest::dialog));
        assertNotNull(supplied.itemTable());
    }
    /** A failed reload never writes the returned key. */
    @Test
    void rejectsFailedReload() throws Exception {
        open(true);
        start(ReferenceMenuActionType.Edit, false);
        factory.complete(supplied);
        chooseSecond();
        reload.completeExceptionally(new IllegalStateException("Reload failed"));
        var failure = assertThrows(ExecutionException.class, () -> page.completion.get(5, TimeUnit.SECONDS));
        assertEquals("Reload failed", failure.getCause().getMessage());
        assertEquals(1, parent.currentRow().get("CountryId"));
        assertNotNull(supplied.itemTable());
    }
    /** A late reload cannot overwrite a key changed during the request. */
    @Test
    void skipsStaleReload() throws Exception {
        open(true);
        start(ReferenceMenuActionType.Edit, false);
        factory.complete(supplied);
        chooseSecond();
        awaitFx(() -> reloadRequested, "lookup reload");
        onFx(() -> {
            parent.currentRow().set("CountryId", 3);
            return null;
        });
        reload.complete(lookup.create());
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(3, parent.currentRow().get("CountryId"));
    }
    /** An Add dialog can be cancelled without posting or leaking the created module. */
    @Test
    void cancelsAdd() throws Exception {
        open(false);
        start(ReferenceMenuActionType.Add, false);
        var childContext = onFx(() -> {
            var result = dialog();
            assertEquals(DataFormState.Insert, result.dataForm().formState());
            result.dataForm().setModalResult(ModalResult.Cancel);
            return result;
        });
        assertSame(childContext, page.completion.get(5, TimeUnit.SECONDS));
        assertEquals(ModalResult.Cancel, childContext.modalResult());
        assertNull(childContext.module().itemTable());
        assertEquals(1, parent.currentRow().get("CountryId"));
    }
    /** View never applies a different selection to the caller. */
    @Test
    void viewsLocator() throws Exception {
        orders.table().findField("CountryId").setLookupSource(null).setLocator(locator.name());
        orders.table().addJoin("CountryId", "Country", "C").addString("Name");
        open(false);
        start(ReferenceMenuActionType.View, false);
        var result = chooseSecond();
        assertTrue(result.forceReadOnly());
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(1, parent.currentRow().get("CountryId"));
    }
    /** Remote View uses its own override and never writes an accepted result back. */
    @Test
    void viewsRemoteLocator() throws Exception {
        orders.table().findField("CountryId").setLookupSource(null).setLocator(locator.name());
        orders.table().addJoin("CountryId", "Country", "C").addString("Name");
        open(true);
        start(ReferenceMenuActionType.View, false);
        factory.complete(supplied);
        var result = chooseSecond();
        assertSame(result, page.completion.get(5, TimeUnit.SECONDS));
        assertTrue(result.forceReadOnly());
        assertEquals(1, parent.currentRow().get("CountryId"));
        assertNull(request);
        assertFalse(reloadRequested);
    }
    /** The grid locator button uses the same mapping and validation as a popup selection. */
    @Test
    void selectsGridLocator() throws Exception {
        lines.findField("CountryId").setLookupSource(null).setLocator(locator.name());
        lines.addJoin("CountryId", "Country", "C").addString("Name");
        open(false);
        start(ReferenceMenuActionType.ShowList, true);
        chooseSecond();
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(2, parent.getTable("Lines").currentRow().get("CountryId"));
        assertEquals("Second", parent.getTable("Lines").currentRow().get("C__Name"));
    }
    /** A view-only locator list resolves its selected row through the remote provider. */
    @Test
    void resolvesLocator() throws Exception {
        locator.addParameter("Order", DataFieldType.Integer, "Id");
        locator.setAllowedActions(EnumSet.of(LocatorActions.ShowList, LocatorActions.View));
        orders.table().findField("CountryId").setLookupSource(null).setLocator(locator.name());
        orders.table().addJoin("CountryId", "Country", "C").addString("Name");
        open(true);
        start(ReferenceMenuActionType.ShowList, false);
        factory.complete(supplied);
        var result = chooseSecond();
        assertTrue(result.forceReadOnly());
        assertTrue(result.invalidActions().contains(DataFormAction.Insert));
        assertTrue(result.invalidActions().contains(DataFormAction.Delete));
        awaitFx(() -> request != null, "key search");
        assertEquals(2, ((Number) request.keyValue()).intValue());
        assertEquals(10, request.context().parameters().get("Order"));
        var match = new LocatorResult();
        var tbl = new MemTable("Country");
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        tbl.loadRow(2, "Second");
        match.setTable(tbl);
        match.setStatus(LocatorResultStatus.SingleResult);
        search.complete(match);
        page.completion.get(5, TimeUnit.SECONDS);
        assertEquals(2, parent.currentRow().get("CountryId"));
        assertEquals("Second", parent.currentRow().get("C__Name"));
    }
}
