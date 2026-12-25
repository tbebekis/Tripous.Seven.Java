/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletionException;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataRow;
import tripous.data.DataTableEvent;
import tripous.data.IDataModule;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.data.SelectDef;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DataFormState;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the data form layout and listener lifetime with a private remote registry. */
public class DataFormTest extends FxTest {
    private final ModuleDef definition = new ModuleDef();
    private final FormDef form = new FormDef();
    private final MemTable tblOrders = new MemTable("Orders");
    private final MemTable tblLines = new MemTable("Lines");
    private final MemTable tblList = new MemTable("List");
    private CompletableFuture<Integer> response;
    private DataFormContext opening;
    private Probe probe;

    /** Supplies an opening-specific registry without publishing the definitions. */
    private class Finder implements IRegistryItemFinder {
        //  ● Definitions
        /** Returns the private form registration. */
        @Override
        public FormDef findForm(String name) {
            return form.name().equalsIgnoreCase(name) ? form : null;
        }
        /** Returns its private module. */
        @Override
        public ModuleDef findModule(String name) {
            return definition.name().equalsIgnoreCase(name) ? definition : null;
        }
        /** No lookup is needed here. */
        @Override
        public LookupDef findLookup(String name) {
            return null;
        }
        /** No locator is needed here. */
        @Override
        public LocatorDef findLocator(String name) {
            return null;
        }
    }

    /** Records initialization and completed work row changes. */
    public static class Probe extends DataForm {
        private final List<String> calls = new ArrayList<>();
        private final List<DataTableEvent> changes = new ArrayList<>();
        private final List<DataFormAction> actions = new ArrayList<>();
        private CompletableFuture<Void> pending;
        private boolean veto;
        private boolean useListSource;

        //  ● Initialization
        /** Creates the standard buttons before custom additions. */
        @Override
        protected boolean createToolBar() {
            calls.add("toolbar");
            return super.createToolBar();
        }
        /** Creates the secondary toolbar. */
        @Override
        protected void createSelectListToolBar() {
            calls.add("select");
            super.createSelectListToolBar();
        }
        /** Records the order in which the item page is initialized. */
        @Override
        protected void createItemPanel() throws SQLException {
            calls.add("item");
            super.createItemPanel();
        }
        /** Counts only notifications that reach this form. */
        @Override
        protected void itemRowChanged(DataTableEvent event) {
            super.itemRowChanged(event);
            changes.add(event);
        }

        //  ● Commands
        /** Supplies the operations of later stages without touching a database. */
        @Override
        protected boolean supportsAction(DataFormAction action) {
            return true;
        }
        /** Allows a test to veto an otherwise available action. */
        @Override
        protected boolean executing(DataFormAction action) {
            return veto;
        }
        /** Simulates item transitions and a delayed remote refresh. */
        @Override
        protected CompletionStage<Void> executeCore(DataFormAction action) {
            actions.add(action);
            if (useListSource) {
                return super.executeCore(action);
            }
            switch (action) {
                case Edit -> setFormState(DataFormState.Edit);
                case Insert -> setFormState(DataFormState.Insert);
                case Cancel -> setFormState(DataFormState.List);
                case RefreshList -> {
                    return pending;
                }
                case List -> setFormState(DataFormState.List);
                case Find, ToggleIds -> {
                    return super.executeCore(action);
                }
                default -> { }
            }
            return CompletableFuture.completedStage(null);
        }
        /** Verifies thread affinity even after worker completion. */
        @Override
        protected void executed(DataFormAction action) {
            assertTrue(Platform.isFxApplicationThread());
            super.executed(action);
        }
        /** Routes a keystroke through the form handler. */
        boolean key(KeyCode code, boolean control) {
            return processKeyDown(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, control, false, false));
        }
        /** Supplies a selected list row. */
        void selectRow() {
            grid.getItems().add(currentRow());
            grid.getSelectionModel().selectFirst();
        }
        /** Exercises toolbar and keyboard state changes. */
        void checkActions() {
            assertEquals(DataFormState.List, formState());
            assertTrue(btnEdit.isDisabled());
            assertFalse(key(KeyCode.ENTER, true));
            selectRow();
            assertFalse(btnDelete.isDisabled());
            btnDelete.setDisable(true);
            execute(DataFormAction.Delete);
            assertFalse(key(KeyCode.DELETE, true));
            assertEquals(DataFormAction.List, lastAction());
            btnDelete.setDisable(false);
            assertTrue(key(KeyCode.DELETE, true));
            assertEquals(DataFormAction.Delete, lastAction());
            btnFind.fire();
            assertTrue(filtersSideBarVisible());
            assertTrue(key(KeyCode.F, true));
            assertFalse(filtersSideBarVisible());
            var colId = new TableColumn<DataRow, Integer>();
            colId.setId("CustomerID");
            grid.getColumns().add(colId);
            btnToggleIds.fire();
            assertTrue(idColumnsVisible());
            assertTrue(btnToggleIds.isSelected());
            btnToggleIds.fire();
            assertFalse(colId.isVisible());
            assertTrue(key(KeyCode.ENTER, true));
            assertEquals(DataFormState.Edit, formState());
            assertTrue(pnlItem.isManaged());
            assertFalse(pnlList.isManaged());
            assertFalse(btnRefresh.isDisabled());
            assertTrue(btnFind.isDisabled());
            assertTrue(key(KeyCode.S, true));
            assertEquals(DataFormAction.Save, lastAction());
            assertFalse(btnInsert.isDisabled());
            currentRow().set("Title", "Changed");
            assertTrue(btnInsert.isDisabled());
            assertFalse(key(KeyCode.INSERT, true));
            assertTrue(key(KeyCode.ESCAPE, false));
            assertEquals(DataFormState.List, formState());
            assertTrue(key(KeyCode.F5, false));
            assertEquals(DataFormAction.List, lastAction());
        }
        /** Checks the read-only policy in both panels. */
        void checkReadOnly() {
            selectRow();
            assertFalse(btnDelete.isManaged());
            assertFalse(btnInsert.isVisible());
            assertFalse(btnSave.isManaged());
            assertFalse(key(KeyCode.DELETE, true));
            execute(DataFormAction.Delete);
            btnEdit.fire();
            assertEquals(DataFormState.Edit, formState());
            assertFalse(key(KeyCode.S, true));
            execute(DataFormAction.Save);
            execute(DataFormAction.Insert);
            assertEquals(List.of(DataFormAction.List, DataFormAction.Edit), actions);
        }

        /** Simulates a pending post-save target distinct from the current list selection. */
        void changeQuery() {
            listTargetId = 1;
            cboSelectList.getSelectionModel().select(1);
        }
        /** A failed first query cannot supply presentation metadata for a preloaded table. */
        void checkInitialFailure() {
            assertTrue(listIsDirty());
            assertEquals("Title", grid.getColumns().stream()
                    .filter(column -> "Title".equals(column.getId())).findFirst().orElseThrow().getText());
        }
        /** Checks the grid and view after a failed reload. */
        void checkRestored() {
            assertFalse(isDisabled());
            assertTrue(listIsDirty());
            assertEquals(2, grid.getItems().size());
            assertEquals(2, getCurrentListId());
            assertEquals(1, listTargetId);
            assertEquals(1, cboSelectList.getSelectionModel().getSelectedIndex());
            assertEquals("Previous", grid.getColumns().stream()
                    .filter(column -> "Title".equals(column.getId())).findFirst().orElseThrow().getText());
            assertSame(listCurrentRow(), dataFormContext().dataSource().listTable().currentRow());
        }
        /** Checks that late results cannot reconnect a detached view. */
        void checkDetached() {
            assertTrue(grid.getItems().isEmpty());
            assertTrue(grid.getColumns().isEmpty());
        }

        //  ● Layout checks
        /** Verifies toolbar construction, initial layout and sidebar behavior. */
        void checkLayout() {
            assertEquals(List.of("toolbar", "select", "item"), calls);
            assertSame(toolBar.panel(), getTop());
            assertEquals(13, toolBar.getButtons().size());
            assertEquals(5, toolBar.getControls().stream().filter(Separator.class::isInstance).count());
            assertEquals(List.of(btnHome, btnList, btnRefreshList, btnFind, btnToggleIds, btnInsert, btnEdit,
                    btnDelete, btnRefresh, btnSave, btnCancel, btnOK, btnClose), toolBar.getButtons());
            assertEquals(List.of(mnuToggleFactBoxPane, mnuCopyFactBox), btnHome.getContextMenu().getItems());
            assertSame(selectListToolBar.panel(), pnlSideBar.getTop());
            assertEquals(List.of(cboSelectList, btnExecute, btnClearFilter), selectListToolBar.getControls());
            assertEquals(2, cboSelectList.getItems().size());
            assertSame(moduleDef().selectList().get(0), cboSelectList.getValue());
            assertNotNull(filterPanelHandler);
            assertTrue(listIsDirty());
            assertFalse(grid.isEditable());
            assertEquals(List.of(pnlList, pnlItem), ((StackPane) getCenter()).getChildren());
            assertSame(itemPage(), pnlItem.getChildren().getFirst());
            assertFalse(pnlItem.isVisible());
            assertFalse(pnlItem.isManaged());
            assertTrue(pnlList.isVisible());
            assertFalse(filtersSideBarVisible());
            assertEquals(List.of(grid), pnlList.getItems());
            setFiltersSideBarVisible(true);
            setFiltersSideBarVisible(true);
            assertEquals(List.of(pnlSideBar, grid), pnlList.getItems());
            setFiltersSideBarVisible(false);
            assertEquals(List.of(grid), pnlList.getItems());
            assertFalse(createToolBar());
            createSelectListToolBar();
            assertEquals(3, selectListToolBar.getControls().size());
        }
        /** Checks the settings that suppress both optional panels. */
        void checkSuppressed() {
            assertNull(btnHome.getContextMenu());
            assertTrue(btnHome.isDisabled());
            setFiltersSideBarVisible(true);
            assertFalse(filtersSideBarVisible());
            assertEquals(List.of(grid), pnlList.getItems());
        }
    }

    /** Confirms that custom pages can consult their host during binding. */
    public static class CustomPage extends ItemPage {
        /** Checks attachment before building the layout. */
        @Override
        public void bind() throws SQLException {
            assertSame(this, dataForm().itemPage());
            assertSame(dataForm().formDef(), formDef());
            super.bind();
        }
    }

    /** Simulates an application editor failing after it has subscribed. */
    public static class BrokenPage extends ItemPage {
        /** Fails after binding the item controls. */
        @Override
        public void bind() throws SQLException {
            super.bind();
            throw new SQLException("Editor failed");
        }
    }

    //  ● Fixture
    /** Provides a working item tree without a local DataModule or network access. */
    @BeforeEach
    void prepare() throws Exception {
        TypeStore.register(Probe.class);
        TypeStore.register(CustomPage.class);
        TypeStore.register(BrokenPage.class);
        definition.setName("OrderModule");
        definition.table().setName("Orders");
        definition.table().addString("Title");
        definition.table().addDetail("Lines", "Id", "OrderId").setUiVisible(false);
        definition.selectList().add("All", "select * from Orders");
        definition.selectList().add("Open", "select * from Orders where Closed = 0");
        form.setName("OrderForm");
        form.setModule(definition.name()).setClassName(Probe.class.getName()).setItemClassName(CustomPage.class.getName());
        tblOrders.addColumn(new DataColumn<>("Id", Integer.class));
        tblOrders.addColumn(new DataColumn<>("Title", String.class));
        tblOrders.loadRow(1, "First");
        tblLines.addColumn(new DataColumn<>("OrderId", Integer.class));
        tblLines.setMasterField("Id");
        tblLines.setDetailField("OrderId");
        tblOrders.addDetail(tblLines);
        tblList.addColumn(new DataColumn<>("Id", Integer.class));
        tblList.addColumn(new DataColumn<>("Title", String.class));
        tblList.loadRow(1, "First");
        tblList.loadRow(2, "Second");
        var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                new Class<?>[] { IDataModule.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "itemTable" -> tblOrders;
                    case "listTable" -> tblList;
                    case "getListFilterDefinitions" -> ((SelectDef) args[0]).filterDefs();
                    case "listSelectAsync" -> response;
                    case "hasChanges" -> tblOrders.hasChangesAll();
                    case "getTable" -> tblOrders.name().equals(args[0]) ? tblOrders : tblLines;
                    default -> throw new AssertionError(method.getName());
                });
        opening = DataFormContext.createWithDataSource(form.name(), source, null, new Finder());
        probe = onFx(() -> (Probe) opening.createForm());
    }
    /** Closes the form before releasing the borrowed work tables. */
    @AfterEach
    void release() throws Exception {
        onFx(() -> {
            probe.closeForm();
            tblList.close();
            tblLines.close();
            tblOrders.close();
            return null;
        });
    }

    //  ● Openings
    /** A repeated setup does not recreate controls or register duplicate listeners. */
    @Test
    void opensOnce() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try {
                stage.setScene(new Scene(probe, 900, 600));
                opening.setForceReadOnly(true);
                probe.setup(opening).toCompletableFuture().join();
                stage.show();
                probe.setup(opening).toCompletableFuture().join();
                probe.checkLayout();
                var page = assertInstanceOf(CustomPage.class, probe.itemPage());
                assertSame(opening.registryFinder(), page.context().registryFinder());
                assertNull(probe.module());
                assertTrue(page.isReadOnly());
                assertThrows(TripousDesktopException.class, () -> page.setDataForm(probe));
                assertThrows(IllegalStateException.class, () -> page.setFormDef(form));
                probe.changes.clear();
                tblOrders.currentRow().set("Title", "Changed");
                tblLines.addRow(1);
                assertEquals(1, probe.changes.stream().filter(e -> e.kind() == DataTableEvent.Kind.ColumnChanged).count());
                assertTrue(probe.changes.stream().anyMatch(e -> e.tbl() == tblLines));
                probe.closeForm();
                assertNull(page.dataForm());
                assertFalse(page.isBindingDone());
                probe.changes.clear();
                tblOrders.currentRow().set("Title", "After close");
                tblLines.addRow(1);
                assertTrue(probe.changes.isEmpty());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Suppresses optional controls and applies the registered read-only policy. */
    @Test
    void suppressesOptionalPanels() throws Exception {
        onFx(() -> {
            boolean previous = Ui.settings().showDataFormFactBoxPane();
            try {
                Ui.settings().setShowDataFormFactBoxPane(false);
                definition.setSingleSelect(true);
                form.setReadOnly(true);
                probe.setup(opening).toCompletableFuture().join();
                probe.checkSuppressed();
                assertFalse(probe.isEditableForm());
                assertTrue(probe.itemPage().isReadOnly());
            } finally {
                Ui.settings().setShowDataFormFactBoxPane(previous);
            }
            return null;
        });
    }
    /** A filter can hide every row without emptying the underlying list table. */
    @Test
    void reportsListStateAndTableRows() throws Exception {
        onFx(() -> {
            assertFalse(probe.isInListState());
            assertTrue(probe.isListEmpty());
            probe.useListSource = true;
            response = CompletableFuture.completedFuture(2);
            probe.setup(opening).toCompletableFuture().join();
            assertTrue(probe.isInListState());
            assertTrue(probe.isEditableForm());
            assertFalse(probe.isListEmpty());
            tblList.setUserRowFilter("Id > 10");
            assertEquals(0, tblList.dataView().count());
            assertNull(probe.listCurrentRow());
            assertFalse(probe.isListEmpty());
            tblList.clear();
            assertTrue(probe.isListEmpty());
            assertTrue(probe.isInListState());
            return null;
        });
    }
    /** Exercises list selection, toolbar clicks, shortcuts and dirty item restrictions. */
    @Test
    void routesActions() throws Exception {
        onFx(() -> {
            probe.setup(opening).toCompletableFuture().join();
            probe.checkActions();
            return null;
        });
    }
    /** Permits viewing an item without permitting direct writes. */
    @Test
    void guardsDirectWrites() throws Exception {
        onFx(() -> {
            opening.setForceReadOnly(true);
            probe.setup(opening).toCompletableFuture().join();
            assertFalse(probe.isEditableForm());
            probe.checkReadOnly();
            return null;
        });
    }
    /** Rejects a forbidden startup before calling the operation. */
    @Test
    void rejectsStartup() throws Exception {
        onFx(() -> {
            for (var action : List.of(DataFormAction.List, DataFormAction.Insert, DataFormAction.Edit)) {
                var context = DataFormContext.createWithDataSource(form.name(), opening.dataSource(), null, new Finder());
                context.setStartAction(action).setRowId(1).setInvalidActions(EnumSet.of(action));
                var other = new Probe();
                assertThrows(CompletionException.class, () -> other.setup(context).toCompletableFuture().join());
                assertTrue(other.actions.isEmpty());
                assertTrue(other.isDisposed());
            }
            opening.setForceReadOnly(true).setStartAction(DataFormAction.Insert);
            assertThrows(CompletionException.class, () -> probe.setup(opening).toCompletableFuture().join());
            assertTrue(probe.actions.isEmpty());
            return null;
        });
    }
    /** An explicit key allows viewing without a list selection. */
    @Test
    void opensById() throws Exception {
        onFx(() -> {
            opening.setStartAction(DataFormAction.Edit).setRowId(1).setForceReadOnly(true);
            probe.setup(opening).toCompletableFuture().join();
            assertEquals(DataFormState.Edit, probe.formState());
            assertFalse(probe.isInListState());
            assertFalse(probe.canExecute(DataFormAction.Save));
            assertTrue(probe.canExecute(DataFormAction.Refresh));
            return null;
        });
    }
    /** Tests modal routing, excluded actions and a veto without false completion. */
    @Test
    void checksModalPolicy() throws Exception {
        onFx(() -> {
            opening.setInvalidActions(EnumSet.of(DataFormAction.Cancel, DataFormAction.Find))
                    .setDisplayMode(FormDisplayMode.Dialog);
            probe.setup(opening).toCompletableFuture().join();
            assertFalse(probe.key(KeyCode.ESCAPE, false));
            assertFalse(probe.key(KeyCode.F, true));
            probe.execute(DataFormAction.Find);
            assertFalse(probe.filtersSideBarVisible());
            assertFalse(probe.canExecute(DataFormAction.Close));
            assertTrue(probe.key(KeyCode.ENTER, true));
            assertEquals(DataFormAction.Ok, probe.lastAction());
            probe.veto = true;
            probe.execute(DataFormAction.Insert);
            assertEquals(DataFormAction.Ok, probe.lastAction());
            probe.veto = false;
            assertTrue(probe.key(KeyCode.INSERT, true));
            assertEquals(DataFormState.Insert, probe.formState());
            assertFalse(probe.isInListState());
            assertFalse(probe.canExecute(DataFormAction.Refresh));
            assertFalse(probe.canExecute(DataFormAction.Ok));
            return null;
        });
    }
    /** A pending remote operation rejects reentry and releases the form even on failure. */
    @Test
    void unlocksAfterCompletion() throws Exception {
        var result = onFx(() -> {
            probe.setup(opening).toCompletableFuture().join();
            probe.pending = new CompletableFuture<>();
            var stage = probe.execute(DataFormAction.RefreshList);
            assertTrue(probe.isDisabled());
            probe.execute(DataFormAction.ToggleIds);
            assertFalse(probe.key(KeyCode.F5, false));
            assertEquals(List.of(DataFormAction.List, DataFormAction.RefreshList), probe.actions);
            return stage;
        });
        probe.pending.completeExceptionally(new IllegalStateException("Refresh failed"));
        assertThrows(CompletionException.class, () -> result.toCompletableFuture().join());
        onFx(() -> {
            assertFalse(probe.isDisabled());
            assertEquals(DataFormAction.List, probe.lastAction());
            probe.pending = CompletableFuture.completedFuture(null);
            assertTrue(probe.key(KeyCode.F5, true));
            assertEquals(DataFormAction.RefreshList, probe.lastAction());
            return null;
        });
    }
    /** Rebinds surviving rows on failure and ignores a late successful refresh after close. */
    @Test
    void restoresRemoteList() throws Exception {
        definition.selectList().get(0).displayLabels().put("Title", "Previous");
        definition.selectList().get(1).displayLabels().put("Title", "Requested");
        var failed = onFx(() -> {
            probe.useListSource = true;
            response = CompletableFuture.completedFuture(2);
            probe.setup(opening).toCompletableFuture().join();
            assertFalse(probe.listIsDirty());
            tblList.dataView().moveTo(1);
            assertEquals(2, probe.listCurrentRow().get("Id"));
            probe.changeQuery();
            response = new CompletableFuture<>();
            var stage = probe.execute(DataFormAction.RefreshList);
            assertTrue(probe.isDisabled());
            probe.checkDetached();
            return stage;
        });
        response.completeExceptionally(new SQLException("List failed"));
        var failure = assertThrows(CompletionException.class, () -> failed.toCompletableFuture().join());
        assertEquals("List failed", failure.getCause().getMessage());
        var retry = onFx(() -> {
            probe.checkRestored();
            response = new CompletableFuture<>();
            return probe.execute(DataFormAction.List);
        });
        response.complete(2);
        retry.toCompletableFuture().join();
        var late = onFx(() -> {
            assertFalse(probe.listIsDirty());
            assertEquals(1, probe.listCurrentRow().get("Id"));
            response = new CompletableFuture<>();
            var stage = probe.execute(DataFormAction.RefreshList);
            assertTrue(probe.closeForm());
            return stage;
        });
        response.complete(2);
        late.toCompletableFuture().join();
        onFx(() -> {
            probe.checkDetached();
            return null;
        });
    }
    /** Retains the source metadata when the first request fails before replacing the list. */
    @Test
    void rejectsFailedInitialMetadata() throws Exception {
        definition.selectList().get(0).displayLabels().put("Title", "Failed");
        opening.setStartAction(DataFormAction.None);
        onFx(() -> {
            probe.useListSource = true;
            probe.setup(opening).toCompletableFuture().join();
            response = CompletableFuture.failedFuture(new SQLException("First request failed"));
            assertThrows(CompletionException.class, () -> probe.execute(DataFormAction.List).toCompletableFuture().join());
            probe.checkInitialFailure();
            return null;
        });
    }
    /** Cleans up subscriptions even when a custom page fails partway through startup. */
    @Test
    void releasesAfterFailure() throws Exception {
        onFx(() -> {
            form.setItemClassName(BrokenPage.class.getName());
            var failure = assertThrows(CompletionException.class, () -> probe.setup(opening).toCompletableFuture().join());
            assertEquals("Editor failed", failure.getCause().getMessage());
            assertTrue(probe.isDisposed());
            assertFalse(probe.itemPage().isBindingDone());
            probe.changes.clear();
            tblLines.addRow(1);
            assertTrue(probe.changes.isEmpty());
            return null;
        });
    }
}
