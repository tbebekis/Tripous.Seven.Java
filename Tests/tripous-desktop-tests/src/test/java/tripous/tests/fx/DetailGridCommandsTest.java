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
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.IDataModule;
import tripous.data.ModuleDef;
import tripous.data.SqlStore;
import tripous.desktop.fx.GridCommand;
import tripous.desktop.fx.GridCommandContext;
import tripous.desktop.fx.ItemPage;
import tripous.desktop.fx.MessageBox;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises detail actions through JavaFX buttons, shortcuts and modal confirmation. */
class DetailGridCommandsTest extends FxTest {
    private final DbConnectionInfo connection = new DbConnectionInfo();
    private final ModuleDef def = new ModuleDef();

    //  ● Fixtures
    /** Defines a local module with two levels of detail. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws SQLException {
        connection.setName("GridActions." + UUID.randomUUID());
        connection.setConnectionString("Database=" + directory.resolve("commands.db"));
        Db.connections().add(connection);
        var store = new SqlStore(connection);
        store.execSql("create table Customer(Id text primary key, Name text)");
        store.execSql("create table Address(Id text primary key, CustomerId text, Qty integer)");
        store.execSql("create table Phone(Id text primary key, AddressId text, Number text)");
        def.setName("Customers");
        def.setConnectionName(connection.name());
        def.table().setName("Customer");
        def.table().addStringId();
        def.table().addString("Name");
        var address = def.table().addDetail("Address", "Id", "CustomerId");
        address.addStringId();
        address.addString("CustomerId", 40);
        address.addInteger("Qty");
        var phone = address.addDetail("Phone", "Id", "AddressId");
        phone.addStringId();
        phone.addString("AddressId", 40);
        phone.addString("Number");
    }
    /** Releases only this test's connection and schema. */
    @AfterEach
    void restore() {
        Db.connections().remove(connection.name());
        DbSchemas.remove(connection.name());
    }
    /** Returns the requested action from the toolbar beside the specified grid. */
    private static Button button(TableView<DataRow> grid, String name) {
        var panel = (BorderPane) grid.getParent();
        var bar = (ToolBar) panel.getTop();
        return bar.getItems().stream().filter(item -> name.equals(item.getId()))
                .map(Button.class::cast).findFirst().orElseThrow();
    }
    /** Sends a command through the actual key filters. */
    private static void press(TableView<DataRow> grid, KeyCode key) {
        grid.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, true, false, false, false));
    }
    /** Answers the one currently visible Tripous dialog. */
    private static void answer(String caption) {
        var dialog = Window.getWindows().stream().filter(MessageBox.class::isInstance)
                .map(MessageBox.class::cast).findFirst().orElseThrow();
        dialog.getScene().getRoot().lookupAll(".button").stream().map(Button.class::cast)
                .filter(btn -> caption.equals(btn.getText())).findFirst().orElseThrow().fire();
    }

    //  ● Local actions
    /** Checks parent availability, inherited keys, independent toolbars and selection after removal. */
    @Test
    void editsNestedRows() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage()) {
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var details = page.context().topTableUiInfo().detailList();
                var gridAddress = details.getFirst().grid();
                var gridPhone = details.getLast().grid();
                var btnAdd = button(gridAddress, "Add");
                var btnDelete = button(gridAddress, "Delete");
                assertNotNull(btnAdd.getGraphic());
                assertNotNull(btnDelete.getGraphic());
                assertTrue(btnAdd.isDisabled());
                assertTrue(btnDelete.isDisabled());
                module.insert();
                assertFalse(btnAdd.isDisabled());
                assertTrue(button(gridPhone, "Add").isDisabled());
                btnAdd.fire();
                var tblAddress = module.getTable("Address");
                var first = tblAddress.currentRow();
                assertEquals(module.id(), first.get("CustomerId"));
                assertSame(first, gridAddress.getSelectionModel().getSelectedItem());
                assertFalse(button(gridPhone, "Add").isDisabled());
                press(gridPhone, KeyCode.INSERT);
                assertEquals(first.get("Id"), module.getTable("Phone").currentRow().get("AddressId"));
                press(gridAddress, KeyCode.INSERT);
                assertEquals(2, tblAddress.rowCount());
                assertTrue(gridPhone.getItems().isEmpty());
                press(gridAddress, KeyCode.DELETE);
                answer("No");
                assertEquals(2, tblAddress.rowCount());
                btnDelete.fire();
                answer("Yes");
                assertEquals(1, tblAddress.rowCount());
                assertSame(first, tblAddress.currentRow());
                assertSame(first, gridAddress.getSelectionModel().getSelectedItem());
                press(gridPhone, KeyCode.DELETE);
                answer("Yes");
                assertTrue(button(gridPhone, "Delete").isDisabled());
                press(gridAddress, KeyCode.DELETE);
                answer("Yes");
                assertNull(tblAddress.currentRow());
                assertTrue(btnDelete.isDisabled());
                assertTrue(button(gridPhone, "Add").isDisabled());
                page.context().close();
                btnAdd.fire();
                press(gridAddress, KeyCode.INSERT);
                assertEquals(0, tblAddress.rowCount());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Invalid drafts veto insertion. Valid drafts are posted before the next row is added. */
    @Test
    void validatesBeforeAdd() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage()) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var grid = page.context().topTableUiInfo().detailList().getFirst().grid();
                button(grid, "Add").fire();
                var original = grid.getItems().getFirst();
                var column = grid.getColumns().stream().filter(col -> col.getId().equals("Qty")).findFirst().orElseThrow();
                var edt = EditableGridTest.editor(grid, grid.getVisibleLeafIndex(column), TextField.class);
                edt.setText("bad");
                assertFalse(page.applyPendingEdits());
                press(grid, KeyCode.INSERT);
                assertEquals(1, grid.getItems().size());
                assertEquals("bad", edt.getText());
                edt.setText("42");
                button(grid, "Add").fire();
                assertEquals(42, original.get("Qty"));
                assertEquals(2, grid.getItems().size());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** A later Yes cannot delete a different selection or modify a closed page. */
    @Test
    void ignoresStaleConfirmation() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage()) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var grid = page.context().topTableUiInfo().detailList().getFirst().grid();
                var tbl = module.getTable("Address");
                press(grid, KeyCode.INSERT);
                press(grid, KeyCode.INSERT);
                press(grid, KeyCode.DELETE);
                tbl.dataView().first();
                answer("Yes");
                assertEquals(2, tbl.rowCount());
                press(grid, KeyCode.DELETE);
                grid.setEditable(false);
                answer("Yes");
                assertEquals(2, tbl.rowCount());
                grid.setEditable(true);
                press(grid, KeyCode.DELETE);
                page.context().close();
                answer("Yes");
                assertEquals(2, tbl.rowCount());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Rechecks the host veto and the actual grid state after a modal confirmation. */
    @Test
    void rechecksDeletePermission() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage() {
                private boolean allowed = true;

                /** Simulates an application permission that changes while the question is open. */
                @Override
                public boolean canExecute(GridCommandContext target) {
                    return allowed && super.canExecute(target);
                }
            }) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var grid = page.getDetailInfo("Address").grid();
                var tbl = module.getTable("Address");
                press(grid, KeyCode.INSERT);
                var row = tbl.currentRow();
                press(grid, KeyCode.DELETE);
                page.allowed = false;
                assertTrue(button(grid, "Delete").isDisabled());
                press(grid, KeyCode.INSERT);
                assertEquals(1, tbl.rowCount());
                answer("Yes");
                assertSame(row, tbl.currentRow());
                page.allowed = true;
                press(grid, KeyCode.DELETE);
                grid.setDisable(true);
                answer("Yes");
                assertTrue(grid.isDisable());
                assertSame(row, tbl.currentRow());
                grid.setDisable(false);
                press(grid, KeyCode.DELETE);
                page.setDisable(true);
                answer("Yes");
                assertSame(row, tbl.currentRow());
                page.setDisable(false);
                press(grid, KeyCode.DELETE);
                page.setReadOnly(true);
                answer("Yes");
                assertSame(row, tbl.currentRow());
                page.setReadOnly(false);
                press(grid, KeyCode.DELETE);
                grid.getParent().setVisible(false);
                answer("Yes");
                assertSame(row, tbl.currentRow());
                grid.getParent().setVisible(true);
                press(grid, KeyCode.DELETE);
                page.setCenter(null);
                answer("Yes");
                assertSame(row, tbl.currentRow());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Replacing the list invalidates confirmation even when the new list selects the same row. */
    @Test
    void rejectsReboundGrid() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage()) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var grid = page.getDetailInfo("Address").grid();
                var tbl = module.getTable("Address");
                press(grid, KeyCode.INSERT);
                var row = tbl.currentRow();
                press(grid, KeyCode.DELETE);
                grid.setItems(FXCollections.observableArrayList(row));
                grid.getSelectionModel().clearAndSelect(0);
                assertSame(row, grid.getSelectionModel().getSelectedItem());
                assertSame(row, tbl.currentRow());
                answer("Yes");
                assertSame(row, tbl.currentRow());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** A filter can remove the original row while another row takes its index. */
    @Test
    void checksVisibilityAndSelectsSuccessor() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage()) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var grid = page.getDetailInfo("Address").grid();
                var tbl = module.getTable("Address");
                for (int i = 1; i <= 3; i++) {
                    press(grid, KeyCode.INSERT);
                    tbl.currentRow().set("Qty", i);
                }
                var middle = grid.getItems().get(1);
                var last = grid.getItems().getLast();
                tbl.trySetCurrentRow(middle);
                press(grid, KeyCode.DELETE);
                grid.getSelectionModel().clearSelection();
                answer("Yes");
                assertEquals(3, tbl.rowCount());
                grid.getSelectionModel().clearAndSelect(1);
                press(grid, KeyCode.DELETE);
                tbl.dataView().setRowFilter("Qty <> 2");
                answer("Yes");
                assertEquals(3, tbl.rowCount());
                tbl.dataView().setRowFilter("");
                tbl.trySetCurrentRow(middle);
                press(grid, KeyCode.DELETE);
                answer("Yes");
                assertEquals(2, tbl.rowCount());
                assertSame(last, tbl.currentRow());
                assertSame(last, grid.getSelectionModel().getSelectedItem());
                press(grid, KeyCode.DELETE);
                tbl.deleteRow(last);
                answer("Yes");
                assertEquals(1, tbl.rowCount());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** A host may omit all commands. Read-only grids reject buttons and shortcuts alike. */
    @Test
    void respectsHostPolicy() throws Exception {
        onFx(() -> {
            try (var module = def.create(); var page = new ItemPage();
                 var custom = new ItemPage() {
                     /** Suppresses toolbar actions. */
                     @Override
                     public List<GridCommand> getGridCommands() {
                         return List.of();
                     }
                 }) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                var grid = page.context().topTableUiInfo().detailList().getFirst().grid();
                grid.setEditable(false);
                assertTrue(button(grid, "Add").isDisabled());
                press(grid, KeyCode.INSERT);
                assertTrue(grid.getItems().isEmpty());
                custom.context().setModule(module);
                custom.bind();
                var other = custom.context().topTableUiInfo().detailList().getFirst().grid();
                assertNull(((BorderPane) other.getParent()).getTop());
                press(other, KeyCode.INSERT);
                assertTrue(other.getItems().isEmpty());
            }
            return null;
        });
    }

    //  ● Application toolbars
    /** Finds nested details without regard to case and customizes only the selected toolbar. */
    @Test
    void customizesNestedToolbar() throws Exception {
        onFx(() -> {
            try (var module = def.create(); var page = new ItemPage()) {
                assertNull(page.findDetailInfo("Address"));
                module.insert();
                page.context().setModule(module);
                var phone = page.getDetailInfo("PHONE");
                assertNull(phone.toolBar());
                assertNull(page.findDetailInfo(null));
                assertNull(page.findDetailInfo("Customer"));
                assertThrows(NoSuchElementException.class, () -> page.getDetailInfo("Unknown"));
                page.bind();
                assertSame(phone, page.findDetailInfo("phone"));
                var bar = phone.toolBar();
                var address = page.getDetailInfo("address");
                assertNotSame(address.toolBar(), bar);
                assertSame(((BorderPane) phone.grid().getParent()).getTop(), bar.panel());
                var btnAdd = button(phone.grid(), "Add");
                var btnDelete = button(phone.grid(), "Delete");
                var clicks = new AtomicInteger();
                var btnExtra = bar.addButton("accept.png", "Check", () -> clicks.incrementAndGet());
                bar.placeControlBefore(btnDelete, btnExtra);
                assertEquals(List.of(btnAdd, btnExtra, btnDelete), bar.getButtons());
                assertEquals(2, address.toolBar().getButtons().size());
                btnExtra.fire();
                assertEquals(1, clicks.get());
                address.toolBar().getButtons().getFirst().fire();
                assertFalse(btnAdd.isDisabled());
                btnAdd.fire();
                assertEquals(1, phone.table().rowCount());
                var nativeBar = bar.panel();
                page.context().close();
                assertNull(page.findDetailInfo("Phone"));
                assertNull(phone.toolBar());
                assertNull(bar.panel());
                assertTrue(nativeBar.getItems().isEmpty());
            }
            return null;
        });
    }
    /** Adding and clearing controls shows and hides a custom-only toolbar on a live page. */
    @Test
    void showsCustomControlsWithoutCommands() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            try (var module = def.create(); var page = new ItemPage() {
                /** Leaves all actions up to the application. */
                @Override
                public List<GridCommand> getGridCommands() {
                    return List.of();
                }
            }) {
                module.insert();
                page.context().setModule(module);
                page.bind();
                stage.setScene(new Scene(page, 850, 810));
                stage.show();
                var info = page.getDetailInfo("Address");
                var host = (BorderPane) info.grid().getParent();
                var bar = info.toolBar();
                assertNotNull(bar);
                assertNull(host.getTop());
                var clicks = new AtomicInteger();
                var btnExtra = bar.addButton("accept.png", "Check", () -> clicks.incrementAndGet());
                var separator = bar.addSeparator();
                var cbo = bar.addComboBox(List.of("A", "B"));
                page.applyCss();
                page.layout();
                assertSame(bar.panel(), host.getTop());
                assertSame(stage.getScene(), btnExtra.getScene());
                assertTrue(btnExtra.getHeight() > 0);
                assertEquals(List.of(btnExtra, separator, cbo), bar.getControls());
                btnExtra.fire();
                assertEquals(1, clicks.get());
                bar.removeAll();
                assertNull(host.getTop());
                bar.addLabel("Status");
                assertSame(bar.panel(), host.getTop());
                assertNull(((BorderPane) page.getDetailInfo("Phone").grid().getParent()).getTop());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Keeps application controls available on hosts that omit the entire grid handler. */
    @Test
    void supportsHandlerFreeDetails() throws Exception {
        onFx(() -> {
            try (var module = def.create(); var page = new ItemPage()) {
                page.context().setModule(module);
                page.context().setGridHandler(null);
                page.bind();
                var detail = page.getDetailInfo("Address");
                var bar = detail.toolBar();
                assertTrue(bar.getButtons().isEmpty());
                bar.addButton("accept.png", "Custom");
                assertSame(bar.panel(), ((BorderPane) detail.grid().getParent()).getTop());
            }
            return null;
        });
    }

    //  ● Asynchronous actions
    /** A failed source reports its error and allows a second attempt. */
    @Test
    void recoversFromFailedAdd() throws Exception {
        onFx(() -> {
            try (var module = def.create(); var page = new ItemPage()) {
                module.insert();
                var attempts = new AtomicInteger();
                var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                        new Class<?>[]{IDataModule.class}, (proxy, method, args) -> {
                            if (method.getName().equals("addDetailAsync") && attempts.incrementAndGet() == 1) {
                                return CompletableFuture.failedFuture(new IllegalStateException("Insertion failed"));
                            }
                            return method.invoke(module, args);
                        });
                page.context().bindDataSource(def, source);
                page.bind();
                var grid = page.context().topTableUiInfo().detailList().getFirst().grid();
                button(grid, "Add").fire();
                answer("Close");
                assertFalse(grid.isDisabled());
                assertTrue(grid.getItems().isEmpty());
                button(grid, "Add").fire();
                assertEquals(1, grid.getItems().size());
                assertEquals(2, attempts.get());
            }
            return null;
        });
    }
    /** Blocks repeated dispatch until an asynchronous source completes on a worker thread. */
    @Test
    void awaitsRemoteAdd() throws Exception {
        var pending = new CompletableFuture<DataRow>();
        var attempts = new AtomicInteger();
        try (var module = def.create()) {
            module.insert();
            var source = (IDataModule) Proxy.newProxyInstance(IDataModule.class.getClassLoader(),
                    new Class<?>[]{IDataModule.class}, (proxy, method, args) -> {
                        if (method.getName().equals("addDetailAsync")) {
                            attempts.incrementAndGet();
                            return pending;
                        }
                        return method.invoke(module, args);
                    });
            var page = onFx(() -> {
                var item = new ItemPage();
                item.context().bindDataSource(def, source);
                item.bind();
                var grid = item.context().topTableUiInfo().detailList().getFirst().grid();
                press(grid, KeyCode.INSERT);
                press(grid, KeyCode.INSERT);
                assertTrue(grid.isDisabled());
                assertEquals(1, attempts.get());
                return item;
            });
            try {
                var row = onFx(() -> module.getTable("Address").addNewRow());
                pending.complete(row);
                awaitFx(() -> !page.context().topTableUiInfo().detailList().getFirst().grid().isDisabled(),
                        "Waiting for asynchronous row selection");
                onFx(() -> {
                    var grid = page.context().topTableUiInfo().detailList().getFirst().grid();
                    assertSame(row, grid.getSelectionModel().getSelectedItem());
                    return null;
                });
            } finally {
                onFx(() -> {
                    page.close();
                    return null;
                });
            }
        }
    }
}
