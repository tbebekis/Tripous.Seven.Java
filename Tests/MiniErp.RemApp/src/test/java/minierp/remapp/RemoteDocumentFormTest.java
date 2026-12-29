/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextField;
import minierp.common.TradeStatus;
import minierp.desktop.common.MainWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.data.DataRow;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises document commands against an authenticated HTTPS session and temporary SQLite database. */
class RemoteDocumentFormTest extends StartupFixture {
    private RemoteDocumentForm form;
    private RemoteFormDataModule source;
    private RemoteStartupTest.StartupOperations operations;

    //  ● Fixture
    /** Completes a standard command outside the application thread. */
    private void execute(DataFormAction action) throws Exception {
        fx(() -> form.execute(action)).toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
    /** Finds the actual toolbar button by its accessible caption. */
    private Button button(String caption) {
        return form.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(btn -> caption.equals(btn.getAccessibleText())).findFirst().orElseThrow();
    }
    /** Opens the requested document through the authenticated registry. */
    private void open(MainWindow main, String name) throws Exception {
        var pager = fx(() -> {
            select(main, name);
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        form = until(() -> pager.getSelectionModel().getSelectedItem() != null
                && pager.getSelectionModel().getSelectedItem().getContent() instanceof RemoteDocumentForm selected
                && selected.formDef().name().equals(name) && selected.isInListState() ? selected : null);
        source = fx(() -> (RemoteFormDataModule) form.dataFormContext().dataSource());
        assertTrue(fx(() -> button("Post").isDisabled() && button("Recalculate").isDisabled()));
    }

    //  ● Sales order
    /** Changes the line snapshot, rejects unsaved posting and previews the new totals. */
    private void draft() throws Exception {
        fx(() -> {
            var row = source.listTable().findRow("Code", "DRAFT-SO-SAMPLE-001");
            assertNotNull(row);
            source.listTable().setCurrentRow(row);
            return null;
        });
        execute(DataFormAction.Edit);
        var line = fx(() -> {
            var grid = form.itemPage().getDetailInfo("TradeLine").grid();
            grid.getSelectionModel().clearAndSelect(0, grid.getColumns().getFirst());
            assertFalse(button("Post").isDisabled());
            assertTrue(button("Create…").isDisabled());
            button("Edit Product Name").fire();
            return grid.getItems().getFirst();
        });
        var input = window(InputBox.class);
        fx(() -> {
            var edtName = (TextField) input.getScene().lookup(".text-field");
            assertEquals(line.get("ProductName"), edtName.getText());
            edtName.setText("Test product snapshot");
            press(input, "OK");
            return null;
        });
        until(() -> "Test product snapshot".equals(line.get("ProductName")) ? Boolean.TRUE : null);
        fx(() -> {
            line.set("UnitPrice", BigDecimal.TEN);
            button("Post").fire();
            return null;
        });
        click(window(MessageBox.class), "Close");
        assertFalse(operations.names.contains("Document.Post"));
        fx(() -> {
            var btnCalculate = button("Recalculate");
            btnCalculate.requestFocus();
            btnCalculate.fire();
            assertTrue(btnCalculate.isDisabled());
            assertTrue(button("Post").isDisabled());
            return null;
        });
        until(() -> !button("Recalculate").isDisabled() ? Boolean.TRUE : null);
        fx(() -> {
            var preview = source.getTable("TradeLine").rows().getFirst();
            assertNotSame(line, preview);
            var expected = ((BigDecimal) preview.get("Quantity")).multiply(BigDecimal.TEN);
            assertEquals(0, expected.compareTo((BigDecimal) preview.get("GrossAmount")));
            assertTrue(source.hasChanges());
            return null;
        });
        execute(DataFormAction.Save);
        assertEquals("Test product snapshot", fx(() -> source.getTable("TradeLine").rows().getFirst().get("ProductName")));
    }

    //  ● Delayed calculations
    /** Performs a user action after the server receives the preview request. */
    @FunctionalInterface
    private interface PendingAction {
        /** Runs on the test thread, leaving the JavaFX thread available. */
        void run() throws Exception;
    }

    /** Releases exactly one calculation after the competing action has completed. */
    private void delayed(PendingAction action) throws Exception {
        var entered = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        operations.beforeCalculation = () -> {
            entered.complete(null);
            release.orTimeout(20, TimeUnit.SECONDS).join();
        };
        try {
            var pending = fx(() -> {
                button("Recalculate").requestFocus();
                return form.calculate();
            });
            try {
                entered.get(10, TimeUnit.SECONDS);
                action.run();
            } finally {
                release.complete(null);
            }
            pending.toCompletableFuture().get(15, TimeUnit.SECONDS);
        } finally {
            operations.beforeCalculation = null;
        }
    }
    /** Preserves direct input even when the editor has not written to the row yet. */
    private void pendingField(boolean loseFocus) throws Exception {
        var row = fx(form::currentRow);
        var edtRate = fx(() -> (TextField) form.itemPage().itemBinder().fieldBindings().stream()
                .filter(binding -> binding.fieldName().equals("ExchangeRate")).findFirst().orElseThrow().control());
        String original = fx(edtRate::getText);
        String draft = loseFocus ? "invalid" : "987";
        delayed(() -> {
            fx(() -> {
                edtRate.requestFocus();
                return null;
            });
            until(() -> edtRate.isFocused() ? Boolean.TRUE : null);
            fx(() -> {
                edtRate.setText(draft);
                if (loseFocus) {
                    button("Refresh Item").requestFocus();
                    assertFalse(edtRate.isFocused());
                    assertEquals(draft, edtRate.getText());
                }
                assertFalse(source.hasChanges());
                return null;
            });
        });
        fx(() -> {
            assertEquals(draft, edtRate.getText());
            if (loseFocus) {
                button("Recalculate").fire();
                assertFalse(button("Recalculate").isDisabled());
                assertEquals(draft, edtRate.getText());
            }
            assertSame(row, form.currentRow());
            edtRate.setText(original);
            return null;
        });
    }
    /** Keeps a live quantity cell and its unposted text intact. */
    private void pendingQuantity() throws Exception {
        var grid = fx(() -> form.itemPage().getDetailInfo("TradeLine").grid());
        var row = fx(() -> grid.getItems().getFirst());
        delayed(() -> {
            fx(() -> {
                var column = grid.getColumns().stream().filter(col -> "Quantity".equals(col.getId())).findFirst().orElseThrow();
                grid.scrollToColumn(column);
                grid.getSelectionModel().clearAndSelect(0, column);
                grid.edit(0, column);
                return null;
            });
            var edt = until(() -> grid.lookupAll(".table-cell").stream()
                    .filter(node -> node instanceof TableCell<?, ?> cell && cell.isEditing())
                    .map(node -> (TextField) node.lookup(".text-field")).findFirst().orElse(null));
            fx(() -> {
                edt.setText("123");
                assertFalse(source.hasChanges());
                return null;
            });
        });
        fx(() -> {
            assertSame(row, grid.getItems().getFirst());
            assertNotNull(grid.getEditingCell());
            assertTrue(grid.lookupAll(".text-field").stream()
                    .anyMatch(node -> node instanceof TextField edt && "123".equals(edt.getText())));
            grid.edit(-1, null);
            return null;
        });
    }
    /** Discards previews after confirmed cancellation, a reload of the same key and tab disposal. */
    private void stalePreviews(MainWindow main) throws Exception {
        pendingField(false);
        pendingQuantity();
        pendingField(true);
        var row = fx(form::currentRow);
        Object original = fx(() -> row.get("ExternalRef"));
        fx(() -> {
            row.set("ExternalRef", "Discard this change");
            return null;
        });
        delayed(() -> {
            var cancel = fx(() -> form.execute(DataFormAction.Cancel));
            click(window(MessageBox.class), "Yes");
            cancel.toCompletableFuture().get(10, TimeUnit.SECONDS);
        });
        assertSame(row, fx(form::currentRow));
        assertEquals(original, fx(() -> row.get("ExternalRef")));
        assertFalse(fx(source::hasChanges));
        var reloaded = new AtomicReference<DataRow>();
        delayed(() -> {
            execute(DataFormAction.Refresh);
            reloaded.set(fx(form::currentRow));
        });
        var refreshed = fx(form::currentRow);
        assertNotSame(row, refreshed);
        assertSame(reloaded.get(), refreshed);
        delayed(() -> assertTrue(fx(form::closeForm)));
        assertTrue(fx(form::isDisposed));
        assertSame(refreshed, fx(() -> source.itemTable().currentRow()));
        open(main, "SalesOrder");
        execute(DataFormAction.Edit);
    }

    //  ● Posting
    /** Refuses posting while a detail editor is open even before the row is dirty. */
    private void pendingCell() throws Exception {
        var grid = fx(() -> {
            var lines = form.itemPage().getDetailInfo("TradeLine").grid();
            var quantity = lines.getColumns().stream().filter(col -> "Quantity".equals(col.getId())).findFirst().orElseThrow();
            lines.scrollToColumn(quantity);
            lines.getSelectionModel().clearAndSelect(0, quantity);
            lines.edit(0, quantity);
            assertNotNull(lines.getEditingCell());
            assertFalse(source.hasChanges());
            button("Post").fire();
            return lines;
        });
        click(window(MessageBox.class), "Close");
        assertFalse(operations.names.contains("Document.Post"));
        fx(() -> {
            grid.edit(-1, null);
            return null;
        });
    }
    /** Exercises cancellation, rejected posting, retry and the lock after a successful reload. */
    private void post() throws Exception {
        for (String answer : new String[] {"No", "Yes", "Yes"}) {
            fx(() -> {
                button("Post").fire();
                assertTrue(form.isDisabled());
                return null;
            });
            click(window(MessageBox.class), answer);
            if (operations.reject != null)
                click(window(MessageBox.class), "Close");
            until(() -> !form.isDisabled() ? Boolean.TRUE : null);
            if ("No".equals(answer)) {
                assertFalse(operations.names.contains("Document.Post"));
                operations.reject = "Document.Post";
            } else if (operations.reject != null) {
                operations.reject = null;
                assertTrue(fx(() -> form.canExecute(DataFormAction.Save)));
            }
        }
        fx(() -> {
            assertEquals(TradeStatus.Posted.value(), form.currentRow().get("TradeStatusId"));
            assertTrue(form.itemPage().isReadOnly());
            assertFalse(form.itemPage().getDetailInfo("TradeLine").grid().isEditable());
            assertTrue(button("Post").isDisabled());
            assertTrue(button("Edit Product Name").isDisabled());
            assertTrue(button("Recalculate").isDisabled());
            assertFalse(form.canExecute(DataFormAction.Save));
            return null;
        });
        int count = operations.names.size();
        execute(DataFormAction.Save);
        assertFalse(operations.names.subList(count, operations.names.size()).contains("DataModule.Commit"));
    }

    //  ● Transformations
    /** Verifies the ordered actions supplied by the session for each document family. */
    private void menu(MainWindow main, String name, String... captions) throws Exception {
        open(main, name);
        fx(() -> {
            if (captions.length == 0) {
                assertFalse(form.lookupAll(".button").stream().anyMatch(btn -> "Create…".equals(btn.getAccessibleText())));
            } else {
                var btnCreate = button("Create…");
                assertTrue(btnCreate.isDisabled());
                assertEquals(List.of(captions), btnCreate.getContextMenu().getItems().stream().map(MenuItem::getText).toList());
            }
            return null;
        });
    }
    /** Fires the actual menu twice to exercise the guard against a duplicate action. */
    private void createDelivery() throws Exception {
        fx(() -> {
            var btnCreate = button("Create…");
            assertFalse(btnCreate.isDisabled());
            btnCreate.fire();
            var menu = btnCreate.getContextMenu();
            assertTrue(menu.isShowing());
            var item = menu.getItems().getFirst();
            menu.hide();
            item.fire();
            assertTrue(form.isDisabled());
            item.fire();
            return null;
        });
    }
    /** Verifies failure recovery and closes one unsaved and one saved modal delivery. */
    private void deliveries(MainWindow main) throws Exception {
        fx(() -> {
            form.dataFormContext().setForceReadOnly(true);
            form.updateUi();
            assertTrue(button("Create…").isDisabled());
            form.dataFormContext().setForceReadOnly(false);
            form.currentRow().set("Code", "UNSAVED");
            form.updateUi();
            assertTrue(button("Create…").isDisabled());
            source.cancel();
            form.updateUi();
            assertFalse(button("Create…").isDisabled());
            return null;
        });
        operations.reject = "Document.Transform";
        createDelivery();
        click(window(MessageBox.class), "Close");
        operations.reject = null;
        until(() -> !form.isDisabled() ? Boolean.TRUE : null);
        for (boolean save : new boolean[] {false, true}) {
            var order = fx(form::currentRow);
            var orderId = fx(() -> order.get("Id"));
            int start = operations.names.size();
            createDelivery();
            var dialog = window(AppFormDialog.class);
            var delivery = until(() -> dialog.context().form() instanceof RemoteDocumentForm target
                    && target.canExecute(DataFormAction.Save) ? target : null);
            fx(() -> {
                assertSame(main, dialog.ownerWindow());
                assertTrue(form.isDisabled());
                assertEquals("SalesDeliveryNote", delivery.formDef().name());
                assertEquals(DataFormState.Insert, delivery.formState());
                assertNotNull(delivery.dataFormContext().userContext());
                assertSame(form.dataFormContext().userContext(), delivery.dataFormContext().userContext());
                assertSame(form.dataFormContext().referenceDataSourceFactory(),
                        delivery.dataFormContext().referenceDataSourceFactory());
                var target = delivery.dataFormContext().dataSource();
                assertNotSame(source, target);
                assertEquals(source.getTable("TradeLine").rowCount(), target.getTable("TradeLine").rowCount());
                assertTrue(target.hasChanges());
                return null;
            });
            if (save) {
                fx(() -> delivery.execute(DataFormAction.Save)).toCompletableFuture().get(15, TimeUnit.SECONDS);
                assertEquals(DataFormState.Edit, fx(delivery::formState));
                assertNotNull(fx(() -> delivery.dataFormContext().dataSource().lastCommittedId()));
            }
            var cancel = fx(() -> delivery.execute(DataFormAction.Cancel));
            if (!save)
                click(window(MessageBox.class), "Yes");
            cancel.toCompletableFuture().get(15, TimeUnit.SECONDS);
            until(() -> !dialog.isShowing() && !form.isDisabled() ? Boolean.TRUE : null);
            fx(() -> {
                assertNotSame(order, form.currentRow());
                assertEquals(orderId, form.currentRow().get("Id"));
                assertEquals(save ? 1 : 0, operations.names.subList(start, operations.names.size()).stream()
                        .filter("DataModule.Commit"::equals).count());
                assertTrue(form.itemPage().isReadOnly());
                return null;
            });
        }
        assertEquals(3, operations.names.stream().filter("Document.Transform"::equals).count());
    }

    //  ● Stock count
    /** Checks the other status column and the absence of commercial line actions. */
    private void stock(MainWindow main) throws Exception {
        menu(main, "StockCount");
        execute(DataFormAction.Insert);
        fx(() -> {
            assertEquals(TradeStatus.Draft.value(), form.currentRow().get("StatusId"));
            assertFalse(button("Recalculate").isDisabled());
            assertTrue(button("Post").isDisabled());
            assertFalse(form.lookupAll(".button").stream().anyMatch(btn -> "Edit Product Name".equals(btn.getAccessibleText())));
            return null;
        });
        var cancel = fx(() -> form.execute(DataFormAction.Cancel));
        click(window(MessageBox.class), "Yes");
        cancel.toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    //  ● Session
    /** Runs the document editor from an authenticated desktop session. */
    @Test
    @Timeout(90)
    void workspace() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        String password = UUID.randomUUID().toString();
        var application = host(path);
        application.addPrimarySources(Set.of(RemoteStartupTest.StartupOperations.class));
        try (var server = application.run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("documents.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password)) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/");
            new RemoteConnectionSettings(root.toString()).save(root);
            var app = new App();
            var owner = start(app);
            login(window(LoginDialog.class), password, false);
            operations = server.getBean(RemoteStartupTest.StartupOperations.class);
            var main = ready(owner);
            menu(main, "SalesOrder", "Create Delivery Note");
            draft();
            stalePreviews(main);
            pendingCell();
            post();
            deliveries(main);
            menu(main, "SalesDeliveryNote", "Create Invoice", "Create Return");
            menu(main, "SalesInvoice", "Create Receipt", "Create Credit Note", "Create Invoice Cancellation");
            menu(main, "CustomerReceipt", "Create Receipt Cancellation");
            menu(main, "PurchaseOrder", "Create Delivery Note");
            menu(main, "PurchaseDeliveryNote", "Create Invoice", "Create Return");
            menu(main, "PurchaseInvoice", "Create Payment", "Create Credit Note", "Create Invoice Cancellation");
            menu(main, "SupplierPayment", "Create Payment Cancellation");
            menu(main, "StockTrade", "Create Stock Transaction Cancellation");
            menu(main, "JournalEntry");
            stock(main);
            stop(app, owner);
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
