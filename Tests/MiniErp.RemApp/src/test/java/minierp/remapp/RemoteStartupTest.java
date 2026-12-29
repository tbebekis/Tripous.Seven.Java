/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Files;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.remapp.apphost.AppHost;
import minierp.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the JavaFX connection flow against an isolated HTTPS service. */
class RemoteStartupTest extends ApiTestHost {
    //  ● JavaFX fixture
    /** Makes assertions and control changes on the JavaFX thread. */
    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
    /** Waits for the next dialog without blocking JavaFX. */
    private static <T> T until(Supplier<T> check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < end) {
            T value = fx(check::get);
            if (value != null)
                return value;
            Thread.sleep(25);
        }
        throw new AssertionError("Unexpected windows: " + fx(() -> Window.getWindows().stream()
                .map(window -> window.getClass().getSimpleName()).toList()));
    }
    /** Retrieves an open window by its concrete type. */
    private static <T extends Stage> T window(Class<T> type) throws Exception {
        return until(() -> Window.getWindows().stream().filter(type::isInstance).map(type::cast)
                .filter(Stage::isShowing)
                .filter(stage -> !(stage instanceof DialogWindow) || stage.getScene().getRoot().lookupAll(".button")
                        .stream().anyMatch(node -> node instanceof Button button && button.isDefaultButton()
                                && !button.isDisabled()))
                .findFirst().orElse(null));
    }
    /** Fires the requested built-in dialog action. */
    private static void press(Stage stage, String text) {
        stage.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> text.equals(button.getText())).findFirst().orElseThrow().fire();
    }
    /** Starts with a separate owner and leaves JavaFX's primary stage unused. */
    private static StartupMainWindow start(App app) throws Exception {
        return fx(() -> {
            var primary = new Stage();
            app.start(primary);
            assertFalse(primary.isShowing());
            return assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
        });
    }
    /** Checks the suggested address and submits the edited value. */
    private static void submit(String expected, String next) throws Exception {
        var prompt = window(InputBox.class);
        fx(() -> {
            var edtAddress = (TextField) prompt.getScene().lookup(".text-field");
            assertEquals(expected, edtAddress.getText());
            edtAddress.setText(next);
            press(prompt, "OK");
            return null;
        });
    }
    /** Waits for both readiness and anonymous startup discovery. */
    private static WebApiClient connected(StartupMainWindow owner, String address) throws Exception {
        return until(() -> {
            var lblStatus = (Label) owner.getScene().lookup("#lblStatus");
            if (!lblStatus.getText().startsWith("Connected to "))
                return null;
            assertTrue(lblStatus.getText().contains(address));
            assertTrue(lblStatus.getText().contains("Database setup is required."));
            return AppHost.api();
        });
    }
    /** Closes the owner and checks that no requests or prompts survive it. */
    private static void stop(App app, StartupMainWindow owner) throws Exception {
        fx(() -> {
            owner.close();
            assertNull(AppHost.api());
            app.stop();
            assertNull(Ui.mainWindow());
            return null;
        });
        until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
    }

    //  ● Connection
    /** Exercises address validation, retry, replacement and cancellation of a pending handshake. */
    @Test
    @Timeout(75)
    void startup() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        try (var server = host(path).run()) {
            String address = "https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/";
            var app = new App();
            var owner = start(app);
            submit("https://localhost:8543/", "http://localhost/");
            submit("http://localhost/", address + "missing/");
            var error = window(MessageBox.class);
            fx(() -> {
                press(error, "Close");
                return null;
            });
            submit(address + "missing/", address);
            var first = connected(owner, address);
            fx(() -> {
                press(owner, "Change Server");
                return null;
            });
            var change = window(InputBox.class);
            fx(() -> {
                press(change, "Cancel");
                return null;
            });
            assertSame(first, connected(owner, address));
            fx(() -> {
                press(owner, "Change Server");
                return null;
            });
            submit(address, address + "other/");
            var unavailable = window(MessageBox.class);
            fx(() -> {
                assertNull(AppHost.api());
                press(unavailable, "Close");
                return null;
            });
            submit(address + "other/", address);
            assertNotSame(first, connected(owner, address));
            assertFalse(Files.exists(folder.resolve("connection.json")));
            stop(app, owner);

            var cancelled = start(app);
            var prompt = window(InputBox.class);
            fx(() -> {
                press(prompt, "Cancel");
                return null;
            });
            until(() -> !cancelled.isShowing() ? Boolean.TRUE : null);
            stop(app, cancelled);

            try (var socket = new ServerSocket(0, 2, InetAddress.ofLiteral("127.0.0.1"))) {
                socket.setSoTimeout(5000);
                var settings = new RemoteConnectionSettings(address);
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
