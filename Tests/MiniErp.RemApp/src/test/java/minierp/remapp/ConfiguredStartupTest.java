/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.util.UUID;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises a server-provided database and concurrent first-account creation. */
class ConfiguredStartupTest extends StartupFixture {
    //  ● Installation
    /** Confirms the configured path before setup and returns to login after a competing first run. */
    @Test
    @Timeout(60)
    void configuredDatabase() throws Exception {
        var path = folder.resolve("test.p12");
        var database = folder.resolve("configured.db3");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        try (var server = host(path).run("--minierp.connection-string=Data Source=" + database);
             var http = HttpClient.newHttpClient()) {
            String address = "https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/";
            var app = new App();
            var declined = start(app);
            submit("https://localhost:8543/", address);
            var prompt = window(MessageBox.class);
            assertEquals("Do you want to set up the configured database?",
                    fx(() -> ((TextArea) prompt.getScene().lookup(".text-area")).getText()));
            click(prompt, "No");
            until(() -> !declined.isShowing() ? Boolean.TRUE : null);
            stop(app, declined);
            assertFalse(Files.exists(database));

            var owner = start(app);
            submit("https://localhost:8543/", address);
            click(window(MessageBox.class), "Yes");
            var first = window(FirstRunDialog.class);
            assertTrue(Files.isRegularFile(database));
            var other = new WebApiClient(http, URI.create(address));
            String password = UUID.randomUUID().toString();
            assertTrue(other.createFirstAccountAsync("tester", "First User", password).toCompletableFuture().join());
            other.signOutAsync().toCompletableFuture().join();
            fx(() -> {
                String alternate = UUID.randomUUID().toString();
                editor(first, "Full Name").setText("Second User");
                editor(first, "User Name").setText("second");
                editor(first, "Password").setText(alternate);
                editor(first, "Confirm Password").setText(alternate);
                press(first, "OK");
                return null;
            });
            var login = window(LoginDialog.class);
            assertEquals("second", fx(() -> editor(login, "User Name").getText()));
            assertTrue(fx(() -> editor(login, "Password").getText().isEmpty()));
            assertFalse(Files.exists(folder.resolve("connection.json")));
            login(login, password, false);
            ready(owner);
            stop(app, owner);
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
