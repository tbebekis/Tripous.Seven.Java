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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import minierp.common.TradeStatus;
import minierp.desktop.common.MainWindow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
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
    /** Checks the other status column and the absence of commercial line actions. */
    private void stock(MainWindow main) throws Exception {
        open(main, "StockCount");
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
            open(main, "SalesOrder");
            draft();
            pendingCell();
            post();
            for (String name : new String[] {"CustomerReceipt", "StockTrade", "JournalEntry"})
                open(main, name);
            stock(main);
            stop(app, owner);
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
