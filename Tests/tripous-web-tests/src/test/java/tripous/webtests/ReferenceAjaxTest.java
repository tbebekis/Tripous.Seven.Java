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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import tripous.AppUser;
import tripous.Json;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.JsonDataTable;
import tripous.data.JsonLocatorDef;
import tripous.data.JsonLocatorMapPlan;
import tripous.remoteops.RemOp;
import tripous.remoteops.RemoteRequest;
import tripous.webdesk.AjaxOperationContext;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.WebDeskRegistry;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.webtests.WebDeskAjaxTest.*;

/** Verifies the WebDesk reference operations with a private customer and city database. */
class ReferenceAjaxTest {
    private final AjaxOperations operations = new AjaxOperations();

    //  ● Fixture
    /** Registers the local handlers in a fresh dispatcher. */
    @BeforeEach
    void prepare() {
        RemOp.initialize();
        operations.registerStandard();
    }
    /** Supplies the authenticated user independently of the request parameters. */
    private static AjaxOperationContext context(UserLevel level) {
        return new AjaxOperationContext(new FragmentController((v, m, d) -> ""),
                new UserContext(AppUser.builder().userLevel(level).build()));
    }
    /** Builds a reference request using case-insensitive names. */
    private static RemoteRequest request(String operation) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setOperationName(operation);
        request.setParam("ModuleName", "customer");
        request.setParam("ReferenceField", "cityid");
        return request;
    }
    /** Reads the detached form target after authorization. */
    private void checkTarget(UserLevel level, String expected) throws Exception {
        var result = operations.execute(request("Locator.GetInfo"), context(level));
        assertTrue(result.isSuccess(), result.errorText());
        var locator = assertInstanceOf(JsonLocatorDef.class, result.findResult("Locator"));
        assertEquals(expected, locator.form());
        assertEquals(expected, locator.webForm());
    }

    //  ● Access
    /** A lookup must be used by a visible field and the browser cannot select its binding. */
    @Test
    void resolvesLookupFromServerDefinitions() throws Exception {
        try (var database = new TestDatabase()) {
            var user = context(UserLevel.User);
            var lookup = request("lookup.getlist");
            for (Object name : new Object[]{null, " ", 42, "Unknown"}) {
                lookup.setParam("LookupName", name);
                assertThrows(SecurityException.class, () -> operations.execute(lookup, user));
            }
            lookup.setParam("LookupName", "CITIES");
            lookup.setParam("ModuleName", "Other");
            lookup.setParam("TableName", "Other");
            lookup.setParam("ReferenceField", "Other");
            var result = operations.execute(lookup, user);
            assertTrue(result.isSuccess(), result.errorText());
            assertEquals("Customer", lookup.findParam("ModuleName"));
            assertEquals("Customer", lookup.findParam("TableName"));
            assertEquals("CityId", lookup.findParam("ReferenceField"));
            var table = DataRegistry.modules().get("Customer").table();
            table.getField("CityId").setLookupSource(null);
            assertThrows(SecurityException.class, () -> operations.execute(lookup, user));
            var detail = table.addDetail("Lines", "Id", "CustomerId");
            detail.addStringId();
            detail.addString("CustomerId");
            detail.addString("Destination").setLookupSource("Cities");
            assertTrue(operations.execute(lookup, user).isSuccess());
            assertEquals("Lines", lookup.findParam("TableName"));
            assertEquals("Destination", lookup.findParam("ReferenceField"));
        }
    }
    /** Both the source module and at least one source form must allow the current user. */
    @Test
    void checksSourcePermissions() throws Exception {
        try (var database = new TestDatabase()) {
            var user = context(UserLevel.User);
            var module = DataRegistry.modules().get("Customer");
            var view = WebDeskRegistry.getForm("CustomerView");
            WebDeskRegistry.getForm("CustomerEdit").setSecurityLevel(UserLevel.Admin);
            for (String operation : List.of("Lookup.GetList", "Locator.GetInfo", "Locator.Execute")) {
                var request = request(operation);
                request.setParam("LookupName", "Cities");
                module.setSecurityLevel(UserLevel.Admin);
                assertThrows(SecurityException.class, () -> operations.execute(request, user));
                module.setSecurityLevel(UserLevel.User);
                view.setSecurityLevel(UserLevel.Admin);
                assertThrows(SecurityException.class, () -> operations.execute(request, user));
                view.setSecurityLevel(UserLevel.User);
            }
        }
    }
    /** Selects the first authorized destination per user without modifying the shared locator. */
    @Test
    void mapsOnlyAccessibleTargets() throws Exception {
        try (var database = new TestDatabase()) {
            checkTarget(UserLevel.User, "CityBrowse");
            checkTarget(UserLevel.Admin, "CityAdmin");
            var target = DataRegistry.modules().get("City");
            target.setSecurityLevel(UserLevel.Admin);
            checkTarget(UserLevel.User, "");
            target.setSecurityLevel(UserLevel.None);
            WebDeskRegistry.getForm("CityBrowse").setSecurityLevel(UserLevel.Admin);
            checkTarget(UserLevel.User, "");
            assertEquals("City", DataRegistry.locators().get("CitySearch").form());
        }
    }

    //  ● HTTP
    /** Submits the three WebDesk operations through the same session and CSRF filters as the browser. */
    @ParameterizedTest
    @ValueSource(strings = {"", "/minicrm"})
    void servesReferences(String path) throws Exception {
        try (var host = SpringApplication.run(WebTestHost.class, "--server.servlet.context-path=" + path,
                "--tripous.test.data=true");
             var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            URI root = URI.create("http://127.0.0.1:" + host.getEnvironment().getRequiredProperty("local.server.port") + path + "/");
            URI login = root.resolve("login");
            var lookup = request("Lookup.GetList");
            lookup.setParam("LookupName", "Cities");
            String body = Json.serialize(lookup);
            ajax(client, root, null, body, 401);
            assertEquals(302, submit(client, login, token(client, login), "username=demo&password=demo&").statusCode());
            String csrf = token(client, root.resolve("workspace"));
            ajax(client, root, null, body, 403);
            ajax(client, root, csrf, body.replace("Cities", "Missing"), 403);
            var choices = packet(client, root, csrf, body);
            var table = Json.deserialize(Json.serialize(choices.get("Table")), JsonDataTable.class);
            assertEquals(2, table.rows().size());
            assertEquals(List.of("Id", "Name"), table.columns().stream().map(column -> column.name()).toList());
            var info = request("Locator.GetInfo");
            var metadata = packet(client, root, csrf, Json.serialize(info));
            var locator = (Map<?, ?>) metadata.get("Locator");
            assertEquals("CityBrowse", locator.get("Form"));
            assertEquals("CityBrowse", locator.get("WebForm"));
            var plan = Json.deserialize(Json.serialize(metadata.get("MapPlan")), JsonLocatorMapPlan.class);
            assertEquals("CityId", plan.referenceField());
            assertEquals("Id", plan.items().getFirst().sourceField());
            assertEquals("CityId", plan.items().getFirst().targetField());
            info.setParam("ModuleName", "Missing");
            ajax(client, root, csrf, Json.serialize(info), 403);
            var search = request("Locator.Execute");
            search.setParam("SearchTerm", "At");
            var many = packet(client, root, csrf, Json.serialize(search));
            assertEquals("MultipleResults", many.get("Status"));
            assertEquals(2, many.get("Count"));
            assertEquals(metadata.get("MapPlan"), many.get("MapPlan"));
            search.setParam("SearchTerm", "Unknown");
            assertEquals("NoResult", packet(client, root, csrf, Json.serialize(search)).get("Status"));
            search.setParam("KeyValue", "ATH");
            var one = packet(client, root, csrf, Json.serialize(search));
            assertEquals("SingleResult", one.get("Status"));
            var result = Json.deserialize(Json.serialize(one.get("Table")), JsonDataTable.class);
            assertArrayEquals(new Object[]{"ATH", "Athens"}, result.rows().getFirst().data());
        }
    }
}
