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
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import tripous.Json;
import tripous.UserContext;
import tripous.webdesk.AjaxOperations;
import tripous.webdesk.WebDeskAjaxController;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real form authentication, session cookies and CSRF on the WebDesk endpoint. */
class WebDeskAjaxTest {
    private static final String echo = """
            {"Id":"1","OperationName":"Test.Echo","ClientType":"Desktop","Params":{"Message":"Αθήνα <b>&"}}
            """;
    private static final Pattern hiddenToken = Pattern.compile("name=\"__RequestVerificationToken\"[^>]*value=\"([^\"]+)\"");

    //  ● HTTP
    /** Reads the hidden token from the generated login form or the signed-in JTE view. */
    private static String token(HttpClient client, URI uri) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, result.statusCode());
        var matcher = hiddenToken.matcher(result.body());
        assertTrue(matcher.find());
        return matcher.group(1);
    }
    /** Submits the browser's form fields without following redirects. */
    private static HttpResponse<String> submit(HttpClient client, URI uri, String token, String fields) throws Exception {
        String body = fields + "__RequestVerificationToken=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
    /** Requires each Ajax response to carry the expected status and disallow caching. */
    private static String ajax(HttpClient client, URI root, String token, String body, int expected) throws Exception {
        var request = HttpRequest.newBuilder(root.resolve("Ajax/Execute")).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("RequestVerificationToken", token);
        }
        var result = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, result.statusCode(), body);
        assertTrue(result.headers().firstValue("Cache-Control").orElseThrow().contains("no-store"));
        assertTrue(result.headers().firstValue("Location").isEmpty());
        if (expected == 200) {
            assertTrue(result.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
        }
        return result.body();
    }
    /** Checks ID repair, client type override, authenticated user and failure redaction. */
    private static void checkContract(HttpClient client, URI root, String csrf) throws Exception {
        var success = Json.deserialize(ajax(client, root, csrf, echo, 200), Map.class);
        assertEquals(true, success.get("IsSuccess"));
        var packet = (Map<?, ?>) success.get("Packet");
        assertEquals("Web", packet.get("ClientType"));
        assertEquals("demo", packet.get("User"));
        assertEquals("Αθήνα <b>&", packet.get("Message"));
        assertNotNull(UUID.fromString((String) packet.get("Id")));
        String guid = UUID.randomUUID().toString();
        String hex = "{0x12345678,0x1234,0x5678,{0x12,0x34,0x56,0x78,0x12,0x34,0x56,0x78}}";
        for (String id : new String[]{guid, guid.replace("-", ""), "{" + guid + "}", "(" + guid + ")", hex}) {
            String result = ajax(client, root, csrf, echo.replace("\"1\"", "\"" + id + "\""), 200);
            assertTrue(result.contains(id));
        }
        String missingId = ajax(client, root, csrf, "{\"OperationName\":\"Test.Echo\"}", 200);
        var repaired = (Map<?, ?>) Json.deserialize(missingId, Map.class).get("Packet");
        assertNotNull(UUID.fromString((String) repaired.get("Id")));
        String failed = ajax(client, root, csrf, "{\"OperationName\":\"Test.Fail\"}", 200);
        assertEquals(Map.of("IsSuccess", false, "ErrorText", "The data operation could not be completed."),
                Json.deserialize(failed, Map.class));
        assertEquals("", ajax(client, root, csrf, "{\"OperationName\":\"Test.Deny\"}", 403));
        ajax(client, root, csrf, "{\"OperationName\":\"Unknown\"}", 404);
        for (String invalid : new String[]{"", "{", "null", "{}", "{\"OperationName\":\"  \"}"}) {
            ajax(client, root, csrf, invalid, 400);
        }
    }

    /** Extracts the same successful packet as tp.AjaxRequest.Execute. */
    private static Map<?, ?> packet(HttpClient client, URI root, String csrf, String body) throws Exception {
        var result = Json.deserialize(ajax(client, root, csrf, body, 200), Map.class);
        assertEquals(true, result.get("IsSuccess"));
        return (Map<?, ?>) result.get("Packet");
    }
    /** Verifies the complete navigation payload and the authorized precompiled partial view. */
    private static void checkWorkspace(HttpClient client, URI root, String csrf) throws Exception {
        String commands = "{\"OperationName\":\"App.GetCommands\"}";
        ajax(client, root, null, commands, 403);
        assertEquals(List.of(Map.of("Name", "Dashboard", "Title", "Dashboard", "Group", "Workspace",
                "ImageFileName", "find.png", "PlaceIn", 4, "FormName", "Dashboard", "DisplayMode", "TabPage")),
                packet(client, root, csrf, commands).get("Commands"));
        String forms = "{\"OperationName\":\"App.GetWebForms\"}";
        assertEquals(List.of(Map.of("Name", "Dashboard", "Title", "Dashboard", "Group", "Workspace")),
                packet(client, root, csrf, forms).get("WebForms"));
        String open = """
                {"OperationName":"App.GetWebForm","Params":{"WebFormName":"dashboard"}}
                """;
        var form = (Map<?, ?>) packet(client, root, csrf, open).get("Form");
        assertEquals("Dashboard", form.get("Name"));
        assertEquals(true, form.get("IsCustom"));
        assertEquals("<section>Dashboard <strong>Default</strong></section>", form.get("Html").toString().strip());
        for (String name : List.of("Settings", "Missing", " ")) {
            assertEquals("", ajax(client, root, csrf, open.replace("dashboard", name), 403));
        }
    }

    //  ● Authentication
    /** A host session without a Tripous user cannot invoke operations. */
    @Test
    void rejectsMissingUser() throws Exception {
        var controller = new WebDeskAjaxController((view, model, data) -> "", new AjaxOperations()) {
            /** Simulates an expired application session. */
            @Override
            protected UserContext getUserContext() {
                return new UserContext(null);
            }
        };
        assertEquals(403, controller.execute(echo).getStatusCode().value());
    }
    /** Checks both deployments with independent sessions and tokens across login and logout. */
    @ParameterizedTest
    @ValueSource(strings = {"", "/minicrm"})
    void checksSession(String path) throws Exception {
        try (var host = SpringApplication.run(WebTestHost.class, "--server.servlet.context-path=" + path);
             var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
             var other = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            int port = host.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            URI root = URI.create("http://127.0.0.1:" + port + path + "/");
            URI login = root.resolve("login");
            ajax(client, root, null, echo, 401);
            String before = token(client, login);
            ajax(client, root, before, echo, 401);
            assertEquals(403, submit(client, login, "invalid", "username=demo&password=demo&").statusCode());
            var rejected = submit(client, login, before, "username=demo&password=wrong&");
            assertTrue(rejected.headers().firstValue("Location").orElseThrow().endsWith("/login?error"));
            var signedIn = submit(client, login, token(client, login), "username=demo&password=demo&");
            assertEquals(302, signedIn.statusCode());
            assertTrue(signedIn.headers().firstValue("Location").orElseThrow().endsWith(path + "/workspace"));
            String csrf = token(client, root.resolve("workspace"));
            ajax(client, root, null, echo, 403);
            ajax(client, root, "invalid", echo, 403);
            ajax(client, root, before, echo, 403);
            ajax(client, root, token(other, login), echo, 403);
            checkContract(client, root, csrf);
            checkWorkspace(client, root, csrf);
            assertEquals(403, submit(client, root.resolve("logout"), "invalid", "").statusCode());
            assertEquals(302, submit(client, root.resolve("logout"), csrf, "").statusCode());
            ajax(client, root, csrf, echo, 401);
        }
    }
}
