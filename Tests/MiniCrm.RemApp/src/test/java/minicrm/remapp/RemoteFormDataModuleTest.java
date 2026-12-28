/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minicrm.remclient.WebApiClient;
import minicrm.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.Json;
import tripous.SysConfig;
import tripous.data.*;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop working tables against a private HTTPS host with no visible windows. */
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
    @Timeout(90)
    void remoteForms() throws Exception {
        var path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> { });
        try (var server = host(path).run();
             var http = HttpClient.newBuilder().sslContext(context).build()) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port"));
            var api = new WebApiClient(http, root);
            var connection = new DbConnectionInfo();
            connection.setDbServerType(DbServerType.Sqlite);
            connection.setConnectionString("Data Source=" + folder.resolve("remote.db3"));
            run(() -> api.setUpDatabase(connection));
            assertTrue(run(() -> api.createFirstAccountAsync("tester", "Test Account", UUID.randomUUID().toString())));
            var registry = registry(api);
            for (var form : registry.forms()) {
                var definition = registry.findModule(form.module());
                var client = new DataModuleRemClient(api, definition.name(), registry);
                var source = fx(() -> new RemoteFormDataModule(client, definition));
                run(() -> source.loadLookupsAsync(definition));
                run(() -> source.listSelectAsync(definition.selectList().getFirst(), null));
                assertEquals(definition.name(), source.listTable().name());
            }
            customers(api, registry);
            concurrency(api);
            run(api::signOutAsync);
        } finally {
            Platform.exit();
            SysConfig.setAppFolderPath(null);
        }
    }
    /** Saves new contacts and activities in the same transaction as their parent. */
    private void customers(WebApiClient api, DesktopSessionRegistry registry) throws Exception {
        var module = registry.findModule("Customer");
        var client = new DataModuleRemClient(api, module.name(), registry);
        var source = fx(() -> new RemoteFormDataModule(client, module));
        var select = module.selectList().getFirst();
        var filters = source.getListFilterDefinitions(select);
        filters.get("Name").setValue("Acme");
        assertNull(select.filterDefs().get("Name").value());
        assertEquals(1, run(() -> source.listSelectAsync(select, filters)));
        var definition = module.table().details().get("Activity");
        var field = definition.fields().get("ActivityTypeId");
        run(() -> source.loadLookupsAsync(module));
        var choices = source.getLookup(field);
        assertFalse(choices.getList().isEmpty());
        assertNotSame(choices, run(() -> source.reloadLookupAsync(field)));
        var item = source.itemTable();
        var contacts = source.getTable("Contact");
        var activities = source.getTable("Activity");
        run(source::insertAsync);
        fx(() -> {
            item.currentRow().set("Name", "Remote customer");
            return null;
        });
        var contact = run(() -> source.addDetailAsync(contacts));
        fx(() -> {
            contact.set("FirstName", "Alex");
            contact.set("LastName", "Test");
            return null;
        });
        var activity = run(() -> source.addDetailAsync(activities));
        fx(() -> {
            assertEquals(item.currentRow().get("Id"), activity.get("CustomerId"));
            assertNotNull(activity.get("ActivityDate"));
            assertEquals(1, activity.get("ActivityTypeId"));
            activity.set("Subject", "First call");
            activity.set("ContactId", contact.get("Id"));
            return null;
        });
        assertTrue(source.hasChanges());
        assertThrows(ExecutionException.class, () -> run(source::insertAsync));
        run(source::commitAsync);
        Object id = source.lastCommittedId();
        assertNotNull(id);
        assertSame(item, source.itemTable());
        assertFalse(source.hasChanges());
        assertNotNull(item.currentRow().get("Code"));
        run(() -> source.editAsync(id));
        assertEquals(1, contacts.rowCount());
        assertEquals(1, activities.rowCount());
        assertEquals(contacts.currentRow().get("Id"), activities.currentRow().get("ContactId"));
        var search = new LocatorRequest();
        search.setContext(LocatorContext.fromRow(registry.findLocator("Contact"), activities.currentRow()));
        search.setKeyValue(contacts.currentRow().get("Id"));
        try (var result = run(() -> source.searchLocatorAsync(definition.fields().get("ContactId"), search))) {
            assertEquals(1, result.count());
        }
        assertFalse(run(() -> source.loadFactBoxesAsync(id)).isEmpty());
        fx(() -> {
            contacts.currentRow().set("LastName", "Discard");
            source.cancel();
            return null;
        });
        assertEquals("Test", contacts.currentRow().get("LastName"));
        var pending = fx(() -> {
            var stage = source.addDetailAsync(activities);
            item.setCurrentRowToNull();
            return stage;
        });
        var failure = assertThrows(ExecutionException.class, () -> pending.toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(failure.getCause().getMessage().contains("parent changed"));
        assertEquals(1, activities.rowCount());
        run(() -> source.editAsync(id));
        var removed = fx(() -> {
            var stage = source.addDetailAsync(activities);
            item.deleteRow(item.currentRow());
            return stage;
        });
        var rejected = assertThrows(ExecutionException.class, () -> removed.toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(rejected.getCause().getMessage().contains("parent changed"));
        run(() -> source.editAsync(id));
        fx(() -> {
            activities.deleteRow(activities.currentRow());
            contacts.deleteRow(contacts.currentRow());
            return null;
        });
        run(source::commitAsync);
        assertEquals(0, activities.rowCount());
        assertEquals(0, contacts.rowCount());

        // Simulate a server schema change after the form received its definitions.
        var current = item.currentRow();
        fx(() -> {
            current.set("Name", "Keep pending changes");
            return null;
        });
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        store.execSql("alter table Activity add ExtraField text");
        DataRegistry.modules().get("Customer").table().details().get("Activity").addString("ExtraField", 40);
        var mismatch = assertThrows(ExecutionException.class, () -> run(() -> source.editAsync(id)));
        assertTrue(mismatch.getCause().getMessage().contains("incomplete table: Activity"), mismatch::getMessage);
        assertSame(current, item.currentRow());
        assertEquals("Keep pending changes", current.get("Name"));
        assertTrue(source.hasChanges());
        run(() -> source.deleteAsync(id));
        assertThrows(ExecutionException.class, () -> run(() -> source.editAsync(id)));
    }
    /** Adds versioning only to the disposable test schema and opens two competing forms. */
    private void concurrency(WebApiClient api) throws Exception {
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        store.execSql("alter table Customer add Stamp text");
        var server = DataRegistry.modules().get("Customer");
        server.table().addString("Stamp", 36);
        server.setRowVersionFieldName("Stamp").setRequireRowVersionOnDelete(true);
        var registry = registry(api);
        var module = registry.findModule("Customer");
        var client = new DataModuleRemClient(api, "Customer", registry);
        var one = fx(() -> new RemoteFormDataModule(client, module));
        var two = fx(() -> new RemoteFormDataModule(client, module));
        run(one::insertAsync);
        fx(() -> {
            one.itemTable().currentRow().set("Name", "Original");
            return null;
        });
        run(one::commitAsync);
        Object id = one.lastCommittedId();
        run(() -> two.editAsync(id));
        String old = (String) two.itemTable().currentRow().get("Stamp");
        assertNotNull(old);
        fx(() -> {
            one.itemTable().currentRow().set("Name", "Winner");
            two.itemTable().currentRow().set("Name", "Pending");
            return null;
        });
        run(one::commitAsync);
        var conflict = assertThrows(ExecutionException.class, () -> run(two::commitAsync));
        assertTrue(conflict.getCause().getMessage().contains("changed or deleted"), conflict::getMessage);
        assertTrue(two.hasChanges());
        assertEquals("Pending", two.itemTable().currentRow().get("Name"));
        var stale = assertThrows(ExecutionException.class, () -> run(() -> two.deleteAsync(id, old)));
        assertTrue(stale.getCause().getMessage().contains("changed or deleted"), stale::getMessage);
        assertEquals(1, store.integerResult("select count(*) from Customer where Name = 'Winner'", -1));
        String current = (String) one.itemTable().currentRow().get("Stamp");
        assertNotEquals(old, current);
        run(() -> one.deleteAsync(id, current));
    }
}
