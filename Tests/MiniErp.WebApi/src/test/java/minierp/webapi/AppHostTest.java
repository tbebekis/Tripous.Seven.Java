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
import java.nio.file.Files;
import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tripous.SysConfig;
import tripous.data.DbServerType;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the HTTPS host without relying on a developer's certificate or database. */
class AppHostTest extends ApiTestHost {
    //  ● Configuration
    /** Rejects insecure startup and ambiguous application settings before initializing services. */
    @Test
    void rejectsInvalidSettings() {
        var environment = new MockEnvironment().withProperty("server.ssl.enabled", "false");
        assertThrows(IllegalStateException.class, () -> new AppHost(environment));
        environment.setProperty("server.ssl.enabled", "true");
        environment.setActiveProfiles("development", "production");
        assertThrows(IllegalStateException.class, () -> new AppHost(environment));
    }

    //  ● HTTPS
    /** Checks the status and cache policy on the wire. */
    private static String get(HttpClient client, URI uri, int status) throws Exception {
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(status, result.statusCode());
        assertEquals("no-store", result.headers().firstValue("Cache-Control").orElseThrow());
        return result.body();
    }
    /** Verifies readiness before installation and reads the log after Spring has closed the listener. */
    @Test
    void servesHttpsAndLogsLifecycle() throws Exception {
        var path = folder.resolve("test.p12");
        var context = tls(path);
        SysConfig.setAppFolderPath(folder);
        try (var server = host(path).run();
             var client = HttpClient.newBuilder().sslContext(context).connectTimeout(Duration.ofSeconds(5)).build()) {
            String port = server.getEnvironment().getRequiredProperty("local.server.port");
            var home = URI.create("https://127.0.0.1:" + port + "/");
            String html = get(client, home, 200);
            assertTrue(html.contains("Mini ERP Web API"));
            assertTrue(html.contains(home.toString()));
            assertTrue(get(client, home.resolve("/health/ready"), 204).isEmpty());
            assertTrue(html.contains("Database setup required"));
            get(client, home.resolve("/api/operations"), 503);
            var database = server.getBean(AppDb.class);
            database.createDatabase(DbServerType.Sqlite, "Data Source=" + folder.resolve("web.db3"));
            assertTrue(get(client, home, 200).contains("Administrator setup required"));
            get(client, home.resolve("/api/operations"), 503);
            assertTrue(database.createFirstAccount("owner", "First Owner", UUID.randomUUID().toString()).isGod());
            assertTrue(get(client, home, 200).contains("<h2>Ready</h2>"));
        } finally {
            SysConfig.setAppFolderPath(null);
        }
        try (var files = Files.list(folder.resolve("Logs"))) {
            var log = files.filter(p -> p.toString().endsWith("MiniErp.WebApi.log")).findFirst().orElseThrow();
            String text = Files.readString(log);
            assertTrue(text.contains("The HTTPS service is ready."));
            assertTrue(text.contains("The HTTPS service is stopping."));
        }
    }
}
