/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.webapi;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import tripous.Json;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.samples.web.TokenResponse;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a real embedded HTTPS host with an isolated account, certificate and database. */
class ApiEndpointsTest extends ApiTestHost {
    private static final String SPACES = "\u0085\u00A0\u2007\u202F";
    private URI base;
    private HttpClient client;

    //  ● Requests
    /** Checks status and caching without including response bodies or credentials in assertion messages. */
    private String send(String path, String body, int expected, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(15));
        if (body != null)
            request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0)
            request.headers(headers);
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, response.statusCode(), path);
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""), path);
        return response.body();
    }
    /** Sends a credential only through the HTTP authorization header. */
    private String authorized(String path, String body, int status, String access) throws Exception {
        return send(path, body, status, "Authorization", "Bearer " + access);
    }
    /** Checks the flat response of a registered operation. */
    private Map<?, ?> select(String access, Object include) throws Exception {
        String body = Json.serialize(Map.of("Id", UUID.randomUUID().toString(), "OperationName", "DataModule.SelectList",
                "ClientType", "Desktop", "Params", Map.of("ModuleName", "SalesOrder", "IncludeSqlLog", include)));
        var result = Json.deserialize(authorized("operations", body, 200, access), Map.class);
        assertEquals(true, result.get("IsSuccess"));
        assertTrue(result.containsKey("Table"));
        return result;
    }

    //  ● Scenarios
    /** Checks local setup restrictions, the installation gate and first sign-in. */
    private TokenResponse install(String password) throws Exception {
        assertTrue(send("startup", null, 200).contains("RequiresConnectionSetup"));
        authorized("startup", null, 401, "invalid");
        send("login/cultures", null, 503);
        send("startup/database", "{}", 400);
        String setup = Json.serialize(Map.of("ServerType", "Sqlite", "ConnectionString", "Data Source=" + folder.resolve("test.db3")));
        send("startup/database", setup, 403, "X-Forwarded-For", "127.0.0.1");
        send("startup/database", setup, 204);
        assertTrue(send("startup", null, 200).contains("RequiresFirstRun"));
        send("login", "{}", 503);
        send("startup/first-account", Json.serialize(Map.of("UserName", "tester", "FullName", "Test", "Password", SPACES)), 400);
        send("startup/first-account", Json.serialize(Map.of("UserName", SPACES, "FullName", "Test", "Password", password)), 400);
        String first = Json.serialize(Map.of("UserName", SPACES + "tester", "FullName", "Δοκιμή" + SPACES, "Password", password));
        send("startup/first-account", first, 403, "Forwarded", "for=127.0.0.1");
        send("startup/first-account", "{}", 400);
        var tokens = Json.deserialize(send("startup/first-account", first, 200), TokenResponse.class);
        send("startup/first-account", first, 409);
        assertTrue(send("startup", null, 200).contains("RequiresLogin"));
        assertTrue(authorized("startup", null, 200, tokens.accessToken()).contains("Ready"));
        return tokens;
    }
    /** Checks culture validation, rejected credentials, rotation and logout. */
    private void login(String password) throws Exception {
        var cultures = Json.deserialize(send("login/cultures", null, 200), String[].class);
        assertTrue(cultures.length > 0);
        send("login", "{", 400);
        send("login", "null", 400);
        send("login", "{\"UserName\":\"tester\",\"Password\":1234}", 400);
        send("refresh", "{\"RefreshToken\":false}", 400);
        send("login", "{\"CultureCode\":\"not-supported\"}", 400);
        send("login", "{\"UserName\":\"tester\",\"Password\":\"wrong\"}", 401);
        send("login", Json.serialize(Map.of("UserName", "tester", "Password", "wrong", "CultureCode", SPACES)), 401);
        String input = Json.serialize(Map.of("UserName", "tester" + SPACES, "Password", password, "CultureCode", cultures[0]));
        var tokens = Json.deserialize(send("login", input, 200), TokenResponse.class);
        assertTrue(tokens.expiresIn() > 0 && tokens.expiresIn() <= 900);
        String refresh = Json.serialize(Map.of("RefreshToken", tokens.refreshToken()));
        var next = Json.deserialize(send("refresh", refresh, 200), TokenResponse.class);
        authorized("startup", null, 401, next.refreshToken());
        authorized("logout", "", 204, next.accessToken());
        authorized("logout", "", 401, next.accessToken());
        authorized("startup", null, 401, tokens.accessToken());
        send("refresh", Json.serialize(Map.of("RefreshToken", next.refreshToken())), 401);
    }
    /** Runs all eight API routes on a real TLS socket with hostname verification enabled. */
    @Test
    void https() throws Exception {
        Path path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        try (var server = host(path).run();
             var http = HttpClient.newBuilder().sslContext(context).connectTimeout(Duration.ofSeconds(5)).build()) {
            client = http;
            String port = server.getEnvironment().getRequiredProperty("local.server.port");
            base = URI.create("https://127.0.0.1:" + port + "/api/");
            String password = UUID.randomUUID().toString();
            var tokens = install(password);
            login(password);
            var database = server.getBean(AppDb.class);
            var tasks = server.getBean(ScheduledTaskHolder.class).getScheduledTasks();
            assertEquals(1, tasks.size());
            var scheduled = tasks.iterator().next();
            var task = assertInstanceOf(FixedRateTask.class, scheduled.getTask());
            assertEquals(Duration.ofHours(1), task.getInitialDelayDuration());
            assertEquals(Duration.ofHours(1), task.getIntervalDuration());
            assertNotNull(scheduled.nextExecution());
            var store = new SqlStore(database.getReadyConnection());
            String count = "select count(*) from AppUserSession";
            assertEquals(2, store.integerResult(count, -1));
            task.getRunnable().run();
            assertEquals(1, store.integerResult(count, -1));
            String access = tokens.accessToken();
            send("operations", "{}", 401);
            authorized("operations", "{", 400, access);
            boolean previous = Db.settings().logSqlStatements();
            try {
                Db.settings().setLogSqlStatements(false);
                assertFalse(select(access, true).containsKey("SqlStatements"));
                Db.settings().setLogSqlStatements(true);
                assertFalse(select(access, "true").containsKey("SqlStatements"));
                assertTrue(select(access, true).get("SqlStatements") instanceof List<?> sql && !sql.isEmpty());
            } finally {
                Db.settings().setLogSqlStatements(previous);
            }
            String refresh = Json.serialize(Map.of("RefreshToken", tokens.refreshToken()));
            var rotated = Json.deserialize(send("refresh", refresh, 200), TokenResponse.class);
            authorized("startup", null, 200, rotated.accessToken());
            send("refresh", refresh, 401);
            authorized("startup", null, 401, rotated.accessToken());
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
}
