/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import minierp.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlStore;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the client against the real Mini ERP API with a controllable client clock. */
class WebApiClientTest extends ApiTestHost {
    //  ● Requests
    /** Builds a new desktop request with its own correlation ID. */
    private static RemoteRequest request(String name) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setClientType(RemoteClientType.Desktop);
        request.setOperationName(name);
        request.setParam("ModuleName", "SalesOrder");
        return request;
    }
    /** Waits for an operation on the test thread. */
    private static <T> T await(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }
    /** Checks that the client requires a new sign-in without contacting the server. */
    private static void signedOut(WebApiClient api) {
        var error = assertThrows(CompletionException.class, () -> await(api.getStartupInfo(true)));
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }

    //  ● HTTPS
    /** Bounds connection attempts even when the peer never completes the TLS handshake. */
    @Test
    @Timeout(10)
    void readiness() throws Exception {
        try (var socket = new ServerSocket(0, 2, InetAddress.ofLiteral("127.0.0.1"));
             var http = HttpClient.newHttpClient();
             var redirects = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            var root = URI.create("https://127.0.0.1:" + socket.getLocalPort());
            assertThrows(IllegalArgumentException.class, () -> new WebApiClient(http, URI.create("http://localhost/")));
            assertThrows(IllegalArgumentException.class, () -> new WebApiClient(redirects, root));
            var api = new WebApiClient(http, root);
            var timeout = assertThrows(CompletionException.class,
                    () -> await(api.waitUntilReadyAsync(Duration.ofMillis(300))));
            assertInstanceOf(TimeoutException.class, timeout.getCause());
            var pending = api.waitUntilReadyAsync(Duration.ofMinutes(1)).toCompletableFuture();
            assertTrue(pending.cancel(true));
        }
    }
    /** Verifies setup, authentication, diagnostics and single-use refresh tokens. */
    @Test
    @Timeout(60)
    void session() throws Exception {
        var path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        try (var server = host(path).run();
             var http = HttpClient.newBuilder().sslContext(context).build()) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port"));
            var clock = new AtomicLong();
            var statements = new ArrayList<String>();
            var api = new WebApiClient(http, root, statements::add, clock::get);
            await(api.waitUntilReadyAsync(Duration.ofSeconds(5)));
            assertEquals(StartupStep.RequiresConnectionSetup, await(api.getStartupInfo(false)).step());
            var connection = new DbConnectionInfo();
            connection.setDbServerType(DbServerType.Sqlite);
            connection.setConnectionString("Data Source=" + folder.resolve("client.db3"));
            await(api.setUpDatabase(connection));
            assertEquals(StartupStep.RequiresFirstRun, await(api.getStartupInfo(false)).step());
            String password = UUID.randomUUID().toString();
            assertTrue(await(api.createFirstAccountAsync("tester", "Δοκιμή", password)));
            assertEquals(StartupStep.Ready, await(api.getStartupInfo(true)).step());
            var other = new WebApiClient(http, root);
            assertFalse(await(other.createFirstAccountAsync("second", "Another", password)));
            signedOut(other);
            await(api.signOutAsync());
            signedOut(api);
            var startup = await(api.getStartupInfo(false));
            assertEquals(StartupStep.RequiresLogin, startup.step());
            String culture = startup.supportedCultures()[0];
            assertFalse(await(api.signInAsync("tester", "wrong")));
            assertTrue(await(api.signInAsync("tester", password, culture)));
            assertEquals(culture, await(api.executeAsync(request("App.GetStringResources"))).get("CultureCode"));
            assertEquals(false, await(api.executeAsync(request("Unknown"))).get("IsSuccess"));
            assertEquals(true, await(api.executeAsync(request("App.ToggleLogSql"))).get("Enabled"));
            var quiet = request("DataModule.SelectList");
            quiet.setParam("IncludeSqlLog", false);
            assertTrue(await(api.executeAsync(quiet)).containsKey("Table"));
            assertTrue(statements.isEmpty());
            api.setIncludeSqlLog(true);
            assertTrue(await(api.executeAsync(quiet)).containsKey("Table"));
            assertFalse(statements.isEmpty());
            assertEquals(false, await(api.executeAsync(request("App.ToggleLogSql"))).get("Enabled"));

            var store = new SqlStore(Db.getDefaultConnectionInfo());
            String version = "select RefreshTokenVersion from AppUserSession where RevokedAt is null";
            assertEquals(1, store.integerResult(version, -1));
            clock.set(Duration.ofMinutes(15).toNanos());
            var pending = new ArrayList<CompletableFuture<?>>();
            for (int i = 0; i < 8; i++)
                pending.add(api.getStartupInfo(true).thenAccept(info -> assertEquals(StartupStep.Ready, info.step()))
                        .toCompletableFuture());
            await(CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)));
            assertEquals(2, store.integerResult(version, -1));
            store.execSql("update AppUserSession set RevokedAt = CreatedAt where RevokedAt is null");
            clock.addAndGet(Duration.ofMinutes(15).toNanos());
            var failure = assertThrows(CompletionException.class, () -> await(api.getStartupInfo(true)));
            assertInstanceOf(IOException.class, failure.getCause());
            signedOut(api);
            assertTrue(await(api.signInAsync("tester", password)));
            clock.addAndGet(Duration.ofMinutes(15).toNanos());
            await(api.signOutAsync());
            assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
            signedOut(api);

            assertTrue(await(api.signInAsync("tester", password)));
            http.shutdown();
            assertThrows(CompletionException.class, () -> await(api.signOutAsync()));
            signedOut(api);
        } finally {
            SysConfig.setAppFolderPath(null);
        }
    }
}
