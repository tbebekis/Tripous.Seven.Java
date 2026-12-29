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
import java.nio.file.Files;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLContext;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.stage.Window;
import minierp.remapp.apphost.AppHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the JavaFX connection flow against an isolated HTTPS service. */
class RemoteStartupTest extends StartupFixture {
    /** Injects a failed session check or pauses a login on this test server only. */
    static final class SessionFilter implements Filter {
        final AtomicInteger logouts = new AtomicInteger();
        final CompletableFuture<Void> entered = new CompletableFuture<>();
        final CompletableFuture<Void> release = new CompletableFuture<>();
        volatile boolean forwarded;
        volatile boolean rejectStartup;
        volatile boolean rejectRegistry;
        volatile boolean delayLogin;

        //  ● Requests
        /** Leaves all session creation and revocation to the real endpoints. */
        @Override
        public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var http = (HttpServletRequest) request;
            String path = http.getRequestURI();
            if (path.equals("/api/logout"))
                logouts.incrementAndGet();
            if (rejectRegistry && path.equals("/api/operations")
                    || rejectStartup && path.equals("/api/startup") && http.getHeader("Authorization") != null) {
                ((HttpServletResponse) response).setStatus(503);
                return;
            }
            if (delayLogin && path.equals("/api/login")) {
                entered.complete(null);
                release.orTimeout(10, TimeUnit.SECONDS).join();
            }
            if (forwarded) {
                request = new HttpServletRequestWrapper(http) {
                    /** Simulates an indirect request for the server's setup permission check. */
                    @Override
                    public String getHeader(String name) {
                        return "Forwarded".equalsIgnoreCase(name) ? "for=127.0.0.1" : super.getHeader(name);
                    }
                };
            }
            chain.doFilter(request, response);
        }
    }

    //  ● Setup
    /** A local address alone does not grant setup permissions. */
    private void deniedSetup(App app, String address, SessionFilter filter) throws Exception {
        filter.forwarded = true;
        var owner = start(app);
        submit("https://localhost:8543/", address);
        var error = window(MessageBox.class);
        assertEquals("Complete setup on the Mini ERP Web API host.",
                fx(() -> ((TextArea) error.getScene().lookup(".text-area")).getText()));
        click(error, "Close");
        until(() -> !owner.isShowing() ? Boolean.TRUE : null);
        stop(app, owner);
        filter.forwarded = false;
    }
    /** Blocks the suggested SQLite file once and retries with the same startup owner. */
    private void retryDatabaseSetup() throws Exception {
        var owner = window(StartupMainWindow.class);
        var database = window(DbConnectionEditDialog.class);
        var blocked = Files.createDirectory(folder.resolve("mini-erp-sample.db3"));
        click(database, "OK");
        var error = window(MessageBox.class);
        assertFalse(Files.exists(folder.resolve("mini-erp-sample.db3.connections.json")));
        Files.delete(blocked);
        fx(() -> {
            assertEquals("Could not prepare the Mini ERP database on the API host.",
                    ((TextArea) error.getScene().lookup(".text-area")).getText());
            press(error, "Close");
            return null;
        });
        until(() -> !owner.isShowing() || Window.getWindows().stream().anyMatch(DbConnectionEditDialog.class::isInstance)
                ? Boolean.TRUE : null);
        assertTrue(fx(owner::isShowing), "Failed database setup closed the startup window");
        assertSame(owner, fx(Ui::mainWindow));
        assertNotSame(database, window(DbConnectionEditDialog.class));
    }

    //  ● Authentication
    /** Preserves the selected culture across a rejected password and checks it on the server. */
    private void changeServerAndRetry(App app, String address, String password, SessionFilter filter) throws Exception {
        var next = start(app);
        var login = window(LoginDialog.class);
        var client = fx(AppHost::api);
        click(login, "Change Server");
        click(window(InputBox.class), "Cancel");
        var resumed = window(LoginDialog.class);
        assertSame(client, fx(AppHost::api));
        click(resumed, "Change Server");
        submit(address, address + "other/");
        click(window(MessageBox.class), "Close");
        submit(address + "other/", address);
        var attempt = window(LoginDialog.class);
        assertNotSame(client, fx(AppHost::api));
        login(attempt, "wrong", true);
        until(() -> !attempt.isShowing() ? Boolean.TRUE : null);
        var retry = window(LoginDialog.class);
        fx(() -> {
            assertEquals("tester", editor(retry, "User Name").getText());
            assertTrue(editor(retry, "Password").getText().isEmpty());
            assertEquals("el-GR", ((ComboBox<?>) retry.getScene().lookup(".combo-box")).getValue());
            return null;
        });
        login(retry, password, false);
        ready(next);
        var request = new RemoteRequest();
        request.setClientType(RemoteClientType.Desktop);
        request.setOperationName("App.GetStringResources");
        request.setId(UUID.randomUUID().toString());
        var resources = fx(AppHost::api).executeAsync(request).toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals("el-GR", resources.get("CultureCode"));
        stop(app, next);
        assertEquals(2, filter.logouts.get());
    }
    /** Confirms cancellation, a rejected startup check and a late login each have the expected logout count. */
    private void verifyCleanup(App app, String password, SessionFilter filter, SqlStore store, String active) throws Exception {
        var abort = start(app);
        click(window(LoginDialog.class), "Cancel");
        until(() -> !abort.isShowing() ? Boolean.TRUE : null);
        stop(app, abort);
        assertEquals(2, filter.logouts.get());

        filter.rejectStartup = true;
        var failed = start(app);
        login(window(LoginDialog.class), password, false);
        click(window(MessageBox.class), "Close");
        until(() -> !failed.isShowing() ? Boolean.TRUE : null);
        stop(app, failed);
        assertEquals(3, filter.logouts.get());
        assertEquals(0, store.integerResult(active, -1));

        filter.rejectStartup = false;
        filter.rejectRegistry = true;
        var rejected = start(app);
        login(window(LoginDialog.class), password, false);
        var error = window(MessageBox.class);
        assertEquals("Could not load the Mini ERP desktop registry.",
                fx(() -> ((TextArea) error.getScene().lookup(".text-area")).getText()));
        assertSame(rejected, fx(Ui::mainWindow));
        click(error, "Close");
        until(() -> !rejected.isShowing() ? Boolean.TRUE : null);
        stop(app, rejected);
        assertEquals(4, filter.logouts.get());
        assertEquals(0, store.integerResult(active, -1));

        filter.rejectRegistry = false;
        filter.delayLogin = true;
        var closing = start(app);
        login(window(LoginDialog.class), password, false);
        filter.entered.get(5, TimeUnit.SECONDS);
        fx(() -> {
            closing.close();
            return null;
        });
        filter.release.complete(null);
        stop(app, closing);
        assertEquals(5, filter.logouts.get());
        assertEquals(0, store.integerResult(active, -1));
    }

    //  ● Connection
    /** Exercises installation, sign-in retries, server changes and session cleanup during cancellation. */
    @Test
    @Timeout(75)
    void startup() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        var host = host(path);
        host.addPrimarySources(Set.of(SessionFilter.class));
        try (var server = host.run("--minierp.load-sample-data=true")) {
            var filter = server.getBean(SessionFilter.class);
            String address = "https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/";
            var app = new App();
            var owner = start(app);
            submit("https://localhost:8543/", "http://localhost/");
            submit("http://localhost/", address + "missing/");
            var error = window(MessageBox.class);
            click(error, "Close");
            submit(address + "missing/", address);
            click(window(DbConnectionEditDialog.class), "Cancel");
            until(() -> !owner.isShowing() ? Boolean.TRUE : null);
            stop(app, owner);
            var cancelled = start(app);
            click(window(InputBox.class), "Cancel");
            until(() -> !cancelled.isShowing() ? Boolean.TRUE : null);
            stop(app, cancelled);

            deniedSetup(app, address, filter);
            var setup = start(app);
            submit("https://localhost:8543/", address);
            retryDatabaseSetup();
            var database = window(DbConnectionEditDialog.class);
            assertFalse(fx(() -> database.getScene().getRoot().lookupAll(".button").stream()
                    .anyMatch(node -> node instanceof Button button && "Test Connection".equals(button.getText()))));
            click(database, "OK");
            click(window(FirstRunDialog.class), "Cancel");
            until(() -> !setup.isShowing() ? Boolean.TRUE : null);
            stop(app, setup);
            deniedSetup(app, address, filter);
            var initial = start(app);
            submit("https://localhost:8543/", address);
            String password = UUID.randomUUID().toString();
            var first = window(FirstRunDialog.class);
            assertFalse(Files.exists(folder.resolve("connection.json")));
            fx(() -> {
                editor(first, "Full Name").setText("First User");
                editor(first, "User Name").setText("tester");
                editor(first, "Password").setText(password);
                editor(first, "Confirm Password").setText(password);
                press(first, "OK");
                return null;
            });
            ready(initial);
            var settings = new RemoteConnectionSettings(address);
            assertEquals(URI.create(address), settings.load());
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            String active = "select count(*) from AppUserSession where RevokedAt is null";
            assertEquals(1, store.integerResult(active, -1));
            stop(app, initial);
            assertEquals(0, store.integerResult(active, -1));

            changeServerAndRetry(app, address, password, filter);
            verifyCleanup(app, password, filter, store, active);

            try (var socket = new ServerSocket(0, 2, InetAddress.ofLiteral("127.0.0.1"))) {
                socket.setSoTimeout(5000);
                settings.save(URI.create("https://127.0.0.1:" + socket.getLocalPort()));
                var pending = start(app);
                try (var peer = socket.accept()) {
                    peer.setSoTimeout(5000);
                    assertTrue(peer.getInputStream().read() >= 0);
                    stop(app, pending);
                    assertDoesNotThrow(() -> peer.getInputStream().readAllBytes());
                }
            }
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
