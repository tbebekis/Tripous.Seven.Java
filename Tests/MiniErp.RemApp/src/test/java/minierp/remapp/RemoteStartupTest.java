/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.io.IOException;
import java.lang.reflect.Type;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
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
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;
import tripous.Json;
import tripous.SysConfig;
import tripous.Texts;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the JavaFX connection flow against an isolated HTTPS service. */
class RemoteStartupTest extends StartupFixture {
    private static final List<String> STARTUP = List.of("App.GetStringResources", "Settings.Load", "App.GetDesktopRegistry");

    /** Records the startup sequence and rejects only the requested operation. */
    @ControllerAdvice
    static class StartupOperations extends RequestBodyAdviceAdapter {
        final List<String> names = new CopyOnWriteArrayList<>();
        volatile String reject;
        volatile boolean delayResources;
        volatile Runnable beforeCalculation;
        final CompletableFuture<Void> entered = new CompletableFuture<>();
        final CompletableFuture<Void> release = new CompletableFuture<>();

        //  ● Requests
        /** Inspects only the remote operations endpoint. */
        @Override
        public boolean supports(MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) {
            return parameter.getMethod() != null && "operations".equals(parameter.getMethod().getName());
        }
        /** Leaves authentication and all other operation handlers intact. */
        @Override
        public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter parameter, Type type,
                                    Class<? extends HttpMessageConverter<?>> converter) {
            if (body instanceof byte[] bytes && Json.deserialize(new String(bytes, StandardCharsets.UTF_8), Object.class)
                    instanceof Map<?, ?> request && request.get("OperationName") instanceof String name) {
                names.add(name);
                var pause = beforeCalculation;
                if (pause != null && name.equals("Document.Calculate"))
                    pause.run();
                if (delayResources && name.equals("App.GetStringResources")) {
                    entered.complete(null);
                    release.orTimeout(10, TimeUnit.SECONDS).join();
                }
                if (name.equals(reject))
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
            }
            return body;
        }
    }

    /** Injects a failed session check or pauses a login on this test server only. */
    static final class SessionFilter implements Filter {
        final AtomicInteger logouts = new AtomicInteger();
        final CompletableFuture<Void> entered = new CompletableFuture<>();
        final CompletableFuture<Void> release = new CompletableFuture<>();
        volatile boolean forwarded;
        volatile boolean rejectStartup;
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
            if (rejectStartup && path.equals("/api/startup") && http.getHeader("Authorization") != null) {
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
        assertEquals("Ρυθμίσεις Εφαρμογής", Texts.L("applicationsettings"));
        assertEquals("Fallback", Texts.L("UnknownKey", "Fallback"));
        assertEquals("Fallback", Texts.L("en-US", "ApplicationSettings", "Fallback"));
        stop(app, next);
        assertEquals(2, filter.logouts.get());
    }
    /** Cancels startup before an outstanding response can advance to the next step. */
    private void cancelPending(App app, String password, CompletableFuture<Void> entered,
                               CompletableFuture<Void> release) throws Exception {
        var closing = start(app);
        login(window(LoginDialog.class), password, false);
        try {
            entered.get(5, TimeUnit.SECONDS);
            fx(() -> {
                closing.close();
                return null;
            });
        } finally {
            release.complete(null);
        }
        stop(app, closing);
    }
    /** Checks session cleanup on rejection, cancellation and late responses. */
    private void verifyCleanup(App app, String password, SessionFilter filter, SqlStore store, String active,
                               StartupOperations operations, RemoteConnectionSettings settings) throws Exception {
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
        // A replacement server must load the whole workspace before it replaces the saved address.
        URI address = settings.load();
        URI previous = address.resolve("previous/");
        settings.save(previous);
        for (String name : STARTUP) {
            operations.names.clear();
            operations.reject = name;
            var rejected = start(app);
            click(window(MessageBox.class), "Close");
            submit(previous.toString(), address.toString());
            login(window(LoginDialog.class), password, true);
            var error = window(MessageBox.class);
            int count = STARTUP.indexOf(name) + 1;
            assertEquals(STARTUP.subList(0, count), operations.names);
            String component = switch (name) {
                case "App.GetStringResources" -> "string resources";
                case "Settings.Load" -> "settings";
                default -> "desktop registry";
            };
            assertEquals("Could not load the Mini ERP " + component + ".",
                    fx(() -> ((TextArea) error.getScene().lookup(".text-area")).getText()));
            assertSame(rejected, fx(Ui::mainWindow));
            if (count == 1)
                assertNull(Texts.current());
            else
                assertEquals("Ρυθμίσεις Εφαρμογής", Texts.L("ApplicationSettings"));
            click(error, "Close");
            until(() -> !rejected.isShowing() ? Boolean.TRUE : null);
            stop(app, rejected);
            assertEquals(previous, settings.load());
            assertEquals(3 + count, filter.logouts.get());
            assertEquals(0, store.integerResult(active, -1));
        }
        settings.save(address);
        operations.reject = null;
        operations.names.clear();
        operations.delayResources = true;
        cancelPending(app, password, operations.entered, operations.release);
        assertEquals(List.of("App.GetStringResources"), operations.names);
        assertEquals(7, filter.logouts.get());
        assertEquals(0, store.integerResult(active, -1));

        operations.delayResources = false;
        filter.delayLogin = true;
        cancelPending(app, password, filter.entered, filter.release);
        assertEquals(8, filter.logouts.get());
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
        host.addPrimarySources(Set.of(SessionFilter.class, StartupOperations.class));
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
            var operations = server.getBean(StartupOperations.class);
            assertEquals(STARTUP, operations.names);
            assertNotNull(Texts.current());
            var settings = new RemoteConnectionSettings(address);
            assertEquals(URI.create(address), settings.load());
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            String active = "select count(*) from AppUserSession where RevokedAt is null";
            assertEquals(1, store.integerResult(active, -1));
            stop(app, initial);
            assertEquals(0, store.integerResult(active, -1));

            changeServerAndRetry(app, address, password, filter);
            verifyCleanup(app, password, filter, store, active, operations, settings);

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
