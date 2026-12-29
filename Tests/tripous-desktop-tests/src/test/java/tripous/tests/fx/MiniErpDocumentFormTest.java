/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.common.TradeStatus;
import minierp.desktop.DocumentDataForm;
import minierp.lib.Registry;
import minierp.lib.SampleData;
import minierp.lib.SalesOrderDataModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.UserContext;
import tripous.data.*;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a local sales order through the shared document toolbar and a private SQLite database. */
class MiniErpDocumentFormTest extends FxTest {
    /** Holds the confirmation open so that another edit can arrive before the answer. */
    private static class OrderForm extends DocumentDataForm {
        private CompletableFuture<Boolean> answer;

        //  ● Commands
        /** Supplies the sales order command title. */
        @Override
        protected String postCommandTitle() {
            return "Post Sales Order";
        }
        /** Records each question without opening a native window. */
        @Override
        protected CompletionStage<Boolean> confirm(String message) {
            answer = new CompletableFuture<>();
            return answer;
        }
        /** Exercises the same button as a user. */
        void post() {
            btnPost.fire();
        }
        /** A pointer press must leave partial or invalid input in the active date editor. */
        void checkPendingDate() {
            var picker = (DatePicker) itemPage.itemBinder().fieldBindings().stream()
                    .filter(field -> field.fieldName().equals("TradeDate")).findFirst().orElseThrow().control();
            var value = currentRow().get("TradeDate");
            picker.requestFocus();
            assertSame(picker, getScene().getFocusOwner());
            for (String text : List.of("12/", "99/99/")) {
                picker.getEditor().setText(text);
                EditableGridTest.click(btnPost);
                assertSame(picker, getScene().getFocusOwner());
                assertEquals(text, picker.getEditor().getText());
                assertEquals(value, currentRow().get("TradeDate"));
                assertFalse(module().hasChanges());
                assertNull(answer);
            }
            // Refreshing commands during typing must not leave Post disabled after Escape.
            updateUi();
            picker.cancelEdit();
            assertFalse(btnPost.isDisabled());
            EditableGridTest.click(btnPost);
            assertNotNull(answer);
            answer.complete(false);
            answer = null;
        }
        /** Permission changes and a reloaded work row both invalidate an earlier confirmation. */
        void checkConfirmation() throws SQLException {
            post();
            dataFormContext().setForceReadOnly(true);
            answer.complete(true);
            dataFormContext().setForceReadOnly(false);
            assertEquals(TradeStatus.Draft, ((SalesOrderDataModule) module()).status());
            post();
            assertNotNull(answer);
            assertFalse(answer.isDone());
            var original = currentRow();
            assertTrue(module().edit(module().id()));
            assertNotSame(original, currentRow());
            answer.complete(true);
            assertEquals(TradeStatus.Draft, ((SalesOrderDataModule) module()).status());
            answer = null;
        }
        /** A live detail editor must block posting even before it writes to the row. */
        void checkPendingLine() {
            var grid = itemPage.getDetailInfo("TradeLine").grid();
            var column = grid.getColumns().stream().filter(item -> "Quantity".equals(item.getId())).findFirst().orElseThrow();
            grid.scrollToColumn(column);
            grid.getSelectionModel().clearAndSelect(0, column);
            var row = grid.getItems().getFirst();
            var editor = EditableGridTest.editor(grid, grid.getVisibleLeafIndex(column), TextField.class);
            editor.setText("invalid");
            post();
            assertNull(answer);
            EditableGridTest.click(btnPost);
            assertNull(answer);
            assertNotNull(grid.getEditingCell());
            assertEquals("invalid", editor.getText());
            assertFalse(module().hasChanges());
            editor.setText("7");
            post();
            assertNull(answer);
            assertFalse(module().hasChanges());
            EditableGridTest.click(btnPost);
            assertNull(answer);
            assertTrue(module().hasChanges());
            assertEquals(0, new BigDecimal("7").compareTo((BigDecimal) row.get("Quantity")));
            var id = module().id();
            module().cancel();
            executeEdit(id).toCompletableFuture().join();
            assertNotEquals(0, new BigDecimal("7").compareTo((BigDecimal) grid.getItems().getFirst().get("Quantity")));
        }
        /** Selects a real line before invoking the product snapshot command. */
        void editName() {
            itemPage.getDetailInfo("TradeLine").grid().getSelectionModel().select(0);
            var items = toolBar.panel().getItems();
            ((Button) items.get(items.indexOf(btnPost) + 1)).fire();
        }
        /** Opens a delivery note prepared by the posted order. */
        CompletionStage<Void> deliver() {
            return openTransformedDocument("SalesDeliveryNote", "Sales Delivery Note",
                    ((SalesOrderDataModule) module())::createDeliveryNote);
        }
        /** Only the detail grid renders lookup and locator editors in place of their keys. */
        void checkIdColumns() {
            var lines = itemPage.getDetailInfo("TradeLine").grid();
            for (boolean show : List.of(false, true, false)) {
                if (idColumnsVisible() != show) {
                    btnToggleIds.fire();
                }
                for (String id : List.of("Id", "DocumentTypeId", "TradeTypeId", "TradeStatusId", "PersonId",
                        "WarehouseId", "CurrencyId")) {
                    var column = grid.getColumns().stream().filter(c -> id.equals(c.getId())).findFirst().orElseThrow();
                    assertEquals(show, column.isVisible(), id);
                }
                for (String name : List.of("DocumentType__Name", "TradeType", "TradeStatus", "Warehouse__Name", "Currency__Code")) {
                    assertTrue(grid.getVisibleLeafColumns().stream().anyMatch(c -> name.equals(c.getId())), name);
                }
                for (String name : List.of("LineTypeId", "ProductCode")) {
                    assertTrue(lines.getVisibleLeafColumns().stream().anyMatch(c -> name.equals(c.getId())), name);
                }
            }
        }
        /** Checks the command order and initial draft policy. */
        void checkDraft() {
            var items = toolBar.panel().getItems();
            assertSame(btnPost, items.get(items.indexOf(btnSave) + 1));
            assertFalse(btnPost.isDisabled());
            assertFalse(itemPage.isReadOnly());
        }
        /** Verifies that a posted document cannot be saved or posted again. */
        void checkPosted() {
            assertTrue(btnPost.isDisabled());
            assertTrue(btnSave.isDisabled());
            assertTrue(itemPage.isReadOnly());
            assertTrue(listIsDirty());
        }
    }

    //  ● Posting
    /** Dismisses the posting notification on the test toolkit. */
    private static void hideMessages() {
        for (var window : List.copyOf(Window.getWindows())) {
            if (window instanceof MessageBox || window instanceof InputBox || window instanceof AppFormDialog) {
                window.hide();
            }
        }
    }
    /** Unsaved editor text must block posting both before and after the confirmation. */
    @Test
    void postDraft(@TempDir Path directory) throws Exception {
        var info = new DbConnectionInfo();
        info.setName("ERP" + UUID.randomUUID().toString().substring(0, 8));
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + directory.resolve("orders.db"));
        String previous = DbConfig.defaultConnectionName();
        Db.connections().add(info);
        try {
            DbConfig.setDefaultConnectionName(info.name());
            SystemSchema.register(info.name()).execute();
            Registry.registerSchemas(info.name()).execute();
            var user = new AppUserAccounts(info).createFirstAdministrator("tester", "First User", UUID.randomUUID() + "Aa1!");
            SampleData.load(info, user.id());
            Registry.registerDescriptors();
            DataRegistry.modules().forEach(module -> module.setConnectionName(info.name()));
            DesktopRegistry.addForm("SalesOrder", "SalesOrder", "Sales");
            DesktopRegistry.addForm("SalesDeliveryNote", "SalesDeliveryNote", "Sales");
            var store = new SqlStore(info);
            String id = store.stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'");
            var context = new UserContext(user, store.stringResult("select CompanyId from Warehouse where Code='WH-000001'"));
            try (var order = (SalesOrderDataModule) DataRegistry.modules().get("SalesOrder").create(context)) {
                var form = onFx(OrderForm::new);
                var stage = onFx(Stage::new);
                try {
                    onFx(() -> {
                        stage.setScene(new Scene(form, 1100, 720));
                        var opening = DataFormContext.create("SalesOrder", order).setStartAction(DataFormAction.Edit).setRowId(id);
                        form.setup(opening).toCompletableFuture().join();
                        stage.show();
                        return null;
                    });
                    onFx(() -> {
                        form.checkDraft();
                        form.checkPendingDate();
                        form.checkConfirmation();
                        form.checkPendingLine();
                        form.editName();
                        return null;
                    });
                    var refreshed = onFx(() -> {
                        var input = Window.getWindows().stream().filter(InputBox.class::isInstance)
                                .map(InputBox.class::cast).findFirst().orElseThrow();
                        var root = input.getScene().getRoot();
                        ((TextInputControl) root.lookup(".text-field")).setText("Custom product name");
                        root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                                .filter(Button::isDefaultButton).findFirst().orElseThrow().fire();
                        var line = form.itemPage().getDetailInfo("TradeLine").grid().getSelectionModel().getSelectedItem();
                        assertEquals("Custom product name", line.get("ProductName"));
                        form.execute(DataFormAction.Save).toCompletableFuture().join();
                        form.checkDraft();
                        var editor = (TextInputControl) form.itemPage().itemBinder().fieldBindings().stream()
                                .filter(field -> field.fieldName().equals("Remarks")).findFirst().orElseThrow().control();
                        String original = editor.getText();
                        editor.setText("Pending");
                        assertFalse(order.hasChanges());
                        form.post();
                        assertNull(form.answer);
                        editor.setText(original);
                        form.post();
                        assertNotNull(form.answer);
                        editor.setText("Changed during confirmation");
                        form.answer.complete(true);
                        assertEquals(TradeStatus.Draft, order.status());
                        assertEquals("Changed during confirmation", editor.getText());
                        form.execute(DataFormAction.Save).toCompletableFuture().join();
                        assertEquals("Changed during confirmation", form.currentRow().get("Remarks"));
                        form.checkDraft();
                        form.post();
                        form.answer.complete(true);
                        assertEquals(TradeStatus.Posted, order.status());
                        assertNotEquals("DRAFT-SO-SAMPLE-001", order.currentRow().get("Code"));
                        form.checkPosted();
                        hideMessages();
                        var result = form.deliver();
                        form.answer.complete(true);
                        var dialog = Window.getWindows().stream().filter(AppFormDialog.class::isInstance)
                                .map(AppFormDialog.class::cast).findFirst().orElseThrow();
                        var target = (DataForm) dialog.context().form();
                        assertEquals(DataFormState.Insert, target.formState());
                        assertEquals(2, target.module().getTable("TradeLine").rowCount());
                        target.setModalResult(ModalResult.Cancel);
                        return result;
                    });
                    refreshed.toCompletableFuture().get(10, TimeUnit.SECONDS);
                    onFx(() -> {
                        form.checkPosted();
                        form.execute(DataFormAction.List).toCompletableFuture().join();
                        form.checkIdColumns();
                        assertEquals("Posted", form.listCurrentRow().get("TradeStatus"));
                        assertFalse(form.canExecute(DataFormAction.Delete));
                        return null;
                    });
                } finally {
                    onFx(() -> {
                        hideMessages();
                        form.closeForm();
                        stage.hide();
                        return null;
                    });
                }
            }
        } finally {
            DesktopRegistry.forms().remove(DesktopRegistry.forms().find("SalesDeliveryNote"));
            DesktopRegistry.forms().remove(DesktopRegistry.forms().find("SalesOrder"));
            DataRegistry.modules().clear();
            DataRegistry.locators().clear();
            DataRegistry.lookups().clear();
            DataRegistry.codeProviders().clear();
            DataRegistry.selectViews().clear();
            DataRegistry.configProperties().clear();
            DbConfig.setDefaultConnectionName(previous);
            Db.connections().remove(info.name());
            DbSchemas.remove(info.name());
        }
    }
}
