/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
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
        /** A live detail editor must block posting even before it writes to the row. */
        void checkPendingLine() {
            var grid = itemPage.getDetailInfo("TradeLine").grid();
            var column = grid.getColumns().stream().filter(item -> item.isVisible() && item.isEditable()).findFirst().orElseThrow();
            grid.edit(0, column);
            assertNotNull(grid.getEditingCell());
            assertFalse(module().hasChanges());
            post();
            assertNull(answer);
            assertNotNull(grid.getEditingCell());
            grid.edit(-1, null);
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
                try {
                    onFx(() -> {
                        new Scene(form, 1000, 700);
                        var opening = DataFormContext.create("SalesOrder", order).setStartAction(DataFormAction.Edit).setRowId(id);
                        form.setup(opening).toCompletableFuture().join();
                        form.checkDraft();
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
                        assertEquals("Posted", form.listCurrentRow().get("TradeStatus"));
                        assertFalse(form.canExecute(DataFormAction.Delete));
                        return null;
                    });
                } finally {
                    onFx(() -> {
                        hideMessages();
                        form.closeForm();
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
