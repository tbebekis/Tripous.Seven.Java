/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.webtests;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.DataRowState;
import tripous.data.JsonDataModule;
import tripous.data.JsonDataTable;
import tripous.remoteops.RemOp;
import tripous.remoteops.RemoteRequest;
import tripous.webdesk.AjaxOperationContext;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.WebDeskRegistry;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.webtests.WebDeskAjaxTest.*;

/** Verifies the WebDesk data operations against a new SQLite database per host. */
class DataModuleAjaxTest {
    private static final String view = "CustomerView";
    private static final String edit = "CustomerEdit";

    //  ● Requests
    /** Builds a browser request with a separate optional form name. */
    private static String body(String operation, String form, Map<String, ?> values) {
        var params = new LinkedHashMap<String, Object>(values);
        params.put("ModuleName", "Customer");
        if (form != null) {
            params.put("WebFormName", form);
        }
        return Json.serialize(Map.of("OperationName", "DataModule." + operation, "Params", params));
    }
    /** Reads the typed item returned by the browser endpoint. */
    private static JsonDataModule item(Map<?, ?> packet) {
        return Json.deserialize(Json.serialize(packet.get("DataModule")), JsonDataModule.class);
    }
    /** Reads the customer list through the registered read-only view. */
    private static JsonDataTable list(HttpClient client, URI root, String csrf) throws Exception {
        var result = packet(client, root, csrf, body("SelectList", view, Map.of("SelectName", "ByName")));
        assertEquals("ByName", result.get("SelectName"));
        return Json.deserialize(Json.serialize(result.get("Table")), JsonDataTable.class);
    }
    /** Checks access with two forms for the same module before any writes. */
    private static void checkPolicy(HttpClient client, URI root, String csrf) throws Exception {
        ajax(client, root, null, body("Insert", edit, Map.of()), 403);
        ajax(client, root, csrf, body("GetRowDefaults", edit, Map.of()), 404);
        for (String form : List.of("Dashboard", "Unknown")) {
            ajax(client, root, csrf, body("Initialize", form, Map.of()), 403);
        }
        for (String operation : List.of("INSERT", "commit", "Delete")) {
            ajax(client, root, csrf, body(operation, "customerview", Map.of()), 403);
        }
        var initial = item(packet(client, root, csrf, body("Initialize", view, Map.of())));
        assertEquals("Customer", initial.name());
        assertTrue(initial.tables().getFirst().rows().isEmpty());
    }
    /** Creates, reloads, edits and deletes a customer across independent requests. */
    private static void checkCrud(HttpClient client, URI root, String csrf) throws Exception {
        assertTrue(list(client, root, csrf).rows().isEmpty());
        var draft = item(packet(client, root, csrf, body("Insert", null, Map.of())));
        var row = draft.tables().getFirst().rows().getFirst();
        assertEquals("New customer", row.data()[1]);
        row.data()[1] = "Αθήνα";
        var saved = packet(client, root, csrf, body("Commit", edit, Map.of("DataModule", draft)));
        String id = (String) saved.get("Id");
        assertNotNull(id);
        assertEquals("Success", saved.get("TableSetResultStatus"));
        assertEquals("Αθήνα", list(client, root, csrf).rows().getFirst().data()[1]);
        var facts = packet(client, root, csrf, body("GetFactBoxes", view, Map.of("KeyValue", id)));
        assertEquals(1, facts.get("FactBoxCount"));
        var info = (Map<?, ?>) ((List<?>) facts.get("FactBoxes")).getFirst();
        assertEquals(id, ((Map<?, ?>) info.get("Data")).get("Key"));
        var current = item(packet(client, root, csrf, body("Edit", view, Map.of("Id", id))));
        row = current.tables().getFirst().rows().getFirst();
        row.data()[1] = "Updated";
        row.setState(DataRowState.Modified.value());
        var changes = Map.of("DataModule", current);
        ajax(client, root, csrf, body("Commit", view, changes), 403);
        assertEquals("Αθήνα", list(client, root, csrf).rows().getFirst().data()[1]);
        var updated = item(packet(client, root, csrf, body("Commit", "customeredit", changes)));
        var stale = ajax(client, root, csrf, body("Commit", edit, changes), 200);
        assertEquals(Map.of("IsSuccess", false, "ErrorText", "The data operation could not be completed."),
                Json.deserialize(stale, Map.class));
        var version = updated.tables().getFirst().rows().getFirst().data()[2];
        var key = Map.of("Id", id, "ExpectedRowVersion", version);
        ajax(client, root, csrf, body("Delete", view, key), 403);
        assertEquals("Updated", list(client, root, csrf).rows().getFirst().data()[1]);
        assertEquals(true, packet(client, root, csrf, body("Delete", edit, key)).get("Success"));
        assertTrue(list(client, root, csrf).rows().isEmpty());
    }

    //  ● Access
    /** Without a named form, at least one accessible form must permit the requested action. */
    @Test
    void checksModuleAndFormPermissions() throws Exception {
        RemOp.initialize();
        var operations = new AjaxOperations();
        operations.registerStandard();
        var user = new UserContext(AppUser.builder().userLevel(UserLevel.User).build());
        var context = new AjaxOperationContext(new FragmentController((v, m, d) -> ""), user);
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName("DataModule.Insert");
        request.setParam("UserContext", Map.of("UserLevel", "Admin"));
        try (var database = new TestDatabase()) {
            for (String name : List.of("", "Unknown", " ")) {
                request.setParam("ModuleName", name);
                assertThrows(SecurityException.class, () -> operations.execute(request, context));
            }
            request.setParam("ModuleName", "customer");
            var editor = WebDeskRegistry.getForm(edit);
            editor.setSecurityLevel(UserLevel.Admin);
            assertThrows(SecurityException.class, () -> operations.execute(request, context));
            request.setOperationName("DataModule.Initialize");
            assertTrue(operations.execute(request, context).isSuccess());
            request.setParam("WebFormName", edit);
            assertThrows(SecurityException.class, () -> operations.execute(request, context));
            editor.setSecurityLevel(UserLevel.User);
            request.setParam("WebFormName", " ");
            request.setOperationName("DataModule.Insert");
            assertTrue(operations.execute(request, context).isSuccess());
            DataRegistry.modules().get("Customer").setSecurityLevel(UserLevel.Admin);
            assertThrows(SecurityException.class, () -> operations.execute(request, context));
        }
    }

    //  ● HTTP
    /** Exercises all seven operations with the test host's real login and CSRF filters. */
    @ParameterizedTest
    @ValueSource(strings = {"", "/minicrm"})
    void executesDataOperations(String path) throws Exception {
        try (var host = SpringApplication.run(WebTestHost.class, "--server.servlet.context-path=" + path,
                "--tripous.test.data=true");
             var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            int port = host.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            URI root = URI.create("http://127.0.0.1:" + port + path + "/");
            URI login = root.resolve("login");
            ajax(client, root, null, body("Initialize", view, Map.of()), 401);
            assertEquals(302, submit(client, login, token(client, login), "username=demo&password=demo&").statusCode());
            String csrf = token(client, root.resolve("workspace"));
            checkPolicy(client, root, csrf);
            checkCrud(client, root, csrf);
        }
    }
}
