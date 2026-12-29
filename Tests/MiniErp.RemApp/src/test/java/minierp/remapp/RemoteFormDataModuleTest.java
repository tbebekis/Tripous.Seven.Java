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
import java.net.http.HttpClient;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import javafx.stage.Window;
import minierp.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.Json;
import tripous.SysConfig;
import tripous.TypeStore;
import tripous.data.*;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.desktop.fx.MessageBox;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop working tables against a private HTTPS host with an isolated database. */
class RemoteFormDataModuleTest extends ApiTestHost {
    //  ● Fixture
    /** Performs a UI action and waits only on the test thread. */
    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Starts a remote operation on the application thread and allows JavaFX to handle its result. */
    private static <T> T run(Callable<CompletionStage<T>> action) throws Exception {
        return fx(action).toCompletableFuture().get(15, TimeUnit.SECONDS);
    }
    /** Loads the definitions that a desktop client actually receives. */
    private static DesktopSessionRegistry registry(WebApiClient api) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setClientType(RemoteClientType.Desktop);
        request.setOperationName("App.GetDesktopRegistry");
        var result = api.executeAsync(request).toCompletableFuture().join();
        assertEquals(true, result.get("IsSuccess"));
        return DesktopSessionRegistry.loadJson(Json.serialize(result.get("Registry")));
    }

    //  ● Integration
    /** Keeps the server and JavaFX isolated in this test's own JVM. */
    @Test
    @Timeout(180)
    void remoteForms() throws Exception {
        var path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        try (var server = host(path).run("--minierp.load-sample-data=true");
             var http = HttpClient.newBuilder().sslContext(context).build()) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port"));
            var api = new WebApiClient(http, root);
            var connection = new DbConnectionInfo();
            connection.setDbServerType(DbServerType.Sqlite);
            connection.setConnectionString("Data Source=" + folder.resolve("remote.db3"));
            run(() -> api.setUpDatabase(connection));
            assertTrue(run(() -> api.createFirstAccountAsync("tester", "Test Account", UUID.randomUUID().toString())));
            var registry = registry(api);
            assertEquals(72, registry.forms().size());
            for (var form : registry.forms()) {
                var definition = registry.findModule(form.module());
                var client = new DataModuleRemClient(api, definition.name(), registry);
                var source = fx(() -> new RemoteFormDataModule(client, definition));
                run(() -> source.loadLookupsAsync(definition));
                run(() -> source.listSelectAsync(definition.selectList().getFirst(), null));
                assertEquals(definition.name(), source.listTable().name());
            }
            documents(api, registry);
            stockCount(api, registry);
            concurrency(api);
            run(api::signOutAsync);
        } finally {
            Platform.exit();
            SysConfig.setAppFolderPath(null);
        }
    }
    /** Creates the same working tree as the form factory. */
    private RemoteFormDataModule source(WebApiClient api, DesktopSessionRegistry registry, String name) throws Exception {
        var client = new DataModuleRemClient(api, name, registry);
        return (RemoteFormDataModule) run(() -> RemoteFormDataModule.createAsync(client, registry.findModule(name)));
    }
    /** Verifies stale previews, saved lines, posting and a transformed insert. */
    private void documents(WebApiClient api, DesktopSessionRegistry registry) throws Exception {
        var source = source(api, registry, "SalesOrder");
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        String id = store.stringResult("select Id from Trade where Code='DRAFT-SO-SAMPLE-001'");
        run(() -> source.editAsync(id));
        var tblLines = source.getTable("tradeline");
        var row = tblLines.rows().getFirst();
        var field = registry.findModule("SalesOrder").table().details().get("TradeLine").fields().get("ProductId");
        var search = new LocatorRequest();
        search.setContext(LocatorContext.fromRow(registry.findLocator("Product"), row));
        search.setKeyValue(row.get("ProductId"));
        try (var result = run(() -> source.searchLocatorAsync(field, search))) {
            assertEquals(1, result.count());
        }
        assertFalse(run(() -> source.loadFactBoxesAsync(id)).isEmpty());
        run(() -> {
            row.set("UnitPrice", BigDecimal.TEN);
            var pending = source.calculateAsync(() -> true);
            row.set("UnitPrice", BigDecimal.valueOf(100));
            return pending;
        });
        assertSame(row, tblLines.rows().getFirst());
        assertEquals(BigDecimal.valueOf(100), row.get("UnitPrice"));
        run(() -> source.calculateAsync(() -> false));
        assertSame(row, tblLines.rows().getFirst());
        run(() -> source.calculateAsync(() -> true));
        var calculated = tblLines.rows().getFirst();
        assertNotSame(row, calculated);
        var gross = ((BigDecimal) calculated.get("Quantity")).multiply(BigDecimal.valueOf(100));
        assertEquals(0, gross.compareTo((BigDecimal) calculated.get("GrossAmount")));
        run(source::commitAsync);
        assertFalse(source.hasChanges());
        assertEquals(id, source.lastCommittedId());
        assertFalse(run(() -> source.postAsync(id)).isBlank());
        var draft = run(() -> source.transformAsync(id, "SalesDeliveryNote"));
        var delivery = source(api, registry, "SalesDeliveryNote");
        run(() -> {
            delivery.setInitialDraft(draft);
            return delivery.insertAsync();
        });
        assertEquals(tblLines.rowCount(), delivery.getTable("TradeLine").rowCount());
        run(delivery::commitAsync);
        assertNotNull(delivery.lastCommittedId());
        run(delivery::insertAsync);
        assertEquals(0, delivery.getTable("TradeLine").rowCount());
    }
    /** Compares stock quantities and costs independently of the transport scale. */
    private static void amount(DataRow row, String name, int expected) {
        assertEquals(0, BigDecimal.valueOf(expected).compareTo((BigDecimal) row.get(name)), name);
    }
    /** Requires a fresh server snapshot without losing the physical count. */
    private static void cleared(DataRow row, int counted) {
        assertNull(row.get("UnitOfMeasureId"));
        for (String field : new String[] {"SystemQuantity", "UnitCost", "DifferenceQuantity", "DifferenceCostAmount"})
            amount(row, field, 0);
        amount(row, "CountedQuantity", counted);
    }
    /** Checks parent inheritance and invalidation on both product and warehouse edits. */
    private void stockCount(WebApiClient api, DesktopSessionRegistry registry) throws Exception {
        var source = source(api, registry, "StockCount");
        var field = registry.findModule("StockCount").table().fields().get("WarehouseId");
        assertFalse(source.getLookup(field).getList().isEmpty());
        assertNotSame(source.getLookup(field), run(() -> source.reloadLookupAsync(field)));
        run(source::insertAsync);
        var parent = source.itemTable().currentRow();
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        String warehouse = store.stringResult("select Id from Warehouse where Code='WH-000001'");
        String product = store.stringResult("select Id from Product where Code='000001'");
        fx(() -> {
            parent.set("WarehouseId", warehouse);
            return null;
        });
        var tblLines = source.getTable("StockCountLine");
        var added = run(() -> source.addDetailAsync(tblLines));
        assertEquals(parent.get("Id"), added.get("StockCountId"));
        String otherWarehouse = store.stringResult("select Id from Warehouse where Code='WH-000002'");
        String beans = store.stringResult("select Id from Product where Code='000002'");
        String other = store.stringResult("select Id from Product where Code='000003'");
        assertNotNull(other);
        var second = run(() -> source.addDetailAsync(tblLines));
        run(() -> {
            added.set("ProductId", product);
            added.set("CountedQuantity", BigDecimal.valueOf(98));
            second.set("ProductId", beans);
            second.set("CountedQuantity", BigDecimal.TWO);
            return source.calculateAsync(() -> true);
        });
        run(() -> {
            var first = tblLines.rows().getFirst();
            var last = tblLines.rows().getLast();
            amount(first, "SystemQuantity", 100);
            amount(first, "UnitCost", 175);
            amount(first, "DifferenceQuantity", -2);
            amount(first, "DifferenceCostAmount", -350);
            assertNotNull(last.get("UnitOfMeasureId"));
            last.fromObject(Map.of("DisplayOrder", 42, "ProductId", other));
            cleared(last, 2);
            assertNotNull(first.get("UnitOfMeasureId"));
            amount(first, "DifferenceCostAmount", -350);
            return source.calculateAsync(() -> true);
        });
        run(() -> {
            assertEquals("000003", tblLines.rows().getLast().get("ProductCode"));
            assertNotNull(tblLines.rows().getLast().get("UnitOfMeasureId"));
            source.itemTable().currentRow().set("WarehouseId", otherWarehouse);
            cleared(tblLines.rows().getFirst(), 98);
            cleared(tblLines.rows().getLast(), 2);
            return source.calculateAsync(() -> true);
        });
        fx(() -> {
            var first = tblLines.rows().getFirst();
            amount(first, "SystemQuantity", 10);
            amount(first, "DifferenceQuantity", 88);
            assertNotNull(first.get("UnitOfMeasureId"));
            assertNotNull(tblLines.rows().getLast().get("UnitOfMeasureId"));
            source.cancel();
            return null;
        });
        assertFalse(source.hasChanges());
    }
    /** Adds versioning only to the disposable test schema and opens two competing forms. */
    private void concurrency(WebApiClient api) throws Exception {
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        store.execSql("alter table Country add Stamp text");
        var server = DataRegistry.modules().get("Country");
        server.table().addString("Stamp", 36);
        server.setRowVersionFieldName("Stamp").setRequireRowVersionOnDelete(true);
        var registry = registry(api);
        var module = registry.findModule("Country");
        var client = new DataModuleRemClient(api, "Country", registry);
        var one = fx(() -> new RemoteFormDataModule(client, module));
        var two = fx(() -> new RemoteFormDataModule(client, module));
        run(one::insertAsync);
        fx(() -> {
            one.itemTable().currentRow().set("Name", "Original");
            one.itemTable().currentRow().set("Code", "TEST");
            one.itemTable().currentRow().set("Iso2", "XX");
            return null;
        });
        run(one::commitAsync);
        Object id = one.lastCommittedId();
        var select = module.selectList().getFirst();
        var filters = one.getListFilterDefinitions(select);
        filters.get("Name").setValue("Original");
        assertNull(select.filterDefs().get("Name").value());
        assertEquals(1, run(() -> one.listSelectAsync(select, filters)));
        TypeStore.register(RemoteDataForm.class);
        registry.findForm("Country").setClassName(RemoteDataForm.class.getName());
        var context = fx(() -> DataFormContext.createWithDataSource("Country", two, null, registry)
                .setStartAction(DataFormAction.Edit).setRowId(id));
        var form = fx(() -> (RemoteDataForm) context.createForm());
        run(() -> form.setup(context));
        String old = (String) two.itemTable().currentRow().get("Stamp");
        assertNotNull(old);
        fx(() -> {
            one.itemTable().currentRow().set("Name", "Winner");
            two.itemTable().currentRow().set("Name", "Pending");
            return null;
        });
        run(one::commitAsync);
        var conflict = assertThrows(ExecutionException.class, () -> run(two::commitAsync));
        assertInstanceOf(RemoteCommitException.class, conflict.getCause());
        assertTrue(conflict.getCause().getMessage().contains("changed or deleted"), conflict::getMessage);
        assertTrue(two.hasChanges());
        assertEquals("Pending", two.itemTable().currentRow().get("Name"));
        var saving = fx(() -> form.execute(DataFormAction.Save)).toCompletableFuture();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        MessageBox dialog;
        do {
            dialog = fx(() -> Window.getWindows().stream().filter(MessageBox.class::isInstance)
                    .map(MessageBox.class::cast).findFirst().orElse(null));
            if (dialog == null)
                Thread.sleep(25);
        } while (dialog == null && !saving.isDone() && System.nanoTime() < deadline);
        var error = assertInstanceOf(MessageBox.class, dialog);
        fx(() -> {
            assertEquals("Error", error.getTitle());
            var edtMessage = (TextArea) error.getScene().lookup(".text-area");
            assertEquals(conflict.getCause().getMessage(), edtMessage.getText());
            error.close();
            return null;
        });
        saving.get(5, TimeUnit.SECONDS);
        fx(() -> {
            assertTrue(two.hasChanges());
            assertEquals("Pending", two.itemTable().currentRow().get("Name"));
            two.cancel();
            form.closeForm();
            return null;
        });
        var stale = assertThrows(ExecutionException.class, () -> run(() -> two.deleteAsync(id, old)));
        assertTrue(stale.getCause().getMessage().contains("changed or deleted"), stale::getMessage);
        assertEquals(1, store.integerResult("select count(*) from Country where Name = 'Winner'", -1));
        String current = (String) one.itemTable().currentRow().get("Stamp");
        assertNotEquals(old, current);
        run(() -> one.deleteAsync(id, current));
    }
}
