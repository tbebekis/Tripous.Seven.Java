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
import java.util.List;
import java.util.concurrent.CompletionException;

import javafx.scene.Scene;
import javafx.scene.control.Separator;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.TypeStore;
import tripous.data.DataColumn;
import tripous.data.DataTableEvent;
import tripous.data.IDataModule;
import tripous.data.LocatorDef;
import tripous.data.LookupDef;
import tripous.data.MemTable;
import tripous.data.ModuleDef;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.FormDef;
import tripous.desktop.fx.IRegistryItemFinder;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the data form layout and listener lifetime with a private remote registry. */
public class DataFormTest extends FxTest {
    private final ModuleDef definition = new ModuleDef();
    private final FormDef form = new FormDef();
    private final MemTable tblOrders = new MemTable("Orders");
    private final MemTable tblLines = new MemTable("Lines");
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
            changes.add(event);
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
        var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                new Class<?>[] { IDataModule.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "itemTable" -> tblOrders;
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
                assertThrows(IllegalStateException.class, () -> page.setDataForm(probe));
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
                assertTrue(probe.itemPage().isReadOnly());
            } finally {
                Ui.settings().setShowDataFormFactBoxPane(previous);
            }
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
