/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import minicrm.desktop.MainWindow;
import minicrm.remapp.apphost.AppHost;
import minicrm.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the remote startup dialogs on a private HTTPS host with disposable settings. */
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
    /** Locates an account editor by the label associated with it. */
    private static TextField editor(Stage stage, String caption) {
        return stage.getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast)
                .filter(label -> caption.equals(label.getText())).map(Label::getLabelFor)
                .map(TextField.class::cast).findFirst().orElseThrow();
    }
    /** Opens the startup owner without launching a second JavaFX runtime. */
    private static void start(App app) throws Exception {
        fx(() -> {
            app.start(new Stage());
            assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
            return null;
        });
    }
    /** Requests normal close and checks that logout reached the server first. */
    private static void close(App app) throws Exception {
        var main = window(MainWindow.class);
        fx(() -> {
            assertSame(main, Ui.mainWindow());
            assertTrue(main.getTitle().contains("tester"));
            main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
            return null;
        });
        until(() -> main.isShowing() ? null : Boolean.TRUE);
        var store = new SqlStore(Db.getDefaultConnectionInfo());
        assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
        fx(() -> {
            app.stop();
            return null;
        });
    }

    //  ● Startup
    /** Drives installation, first sign-in, server selection, rejection, retry and normal logout. */
    @Test
    @Timeout(90)
    void startup() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        try (var server = host(path).run()) {
            var address = "https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/";
            var app = new App();
            start(app);
            var prompt = window(InputBox.class);
            fx(() -> {
                ((TextField) prompt.getScene().lookup(".text-field")).setText(address + "missing/");
                press(prompt, "OK");
                return null;
            });
            var unavailable = window(MessageBox.class);
            fx(() -> {
                press(unavailable, "Close");
                return null;
            });
            var corrected = window(InputBox.class);
            fx(() -> {
                ((TextField) corrected.getScene().lookup(".text-field")).setText(address);
                press(corrected, "OK");
                return null;
            });
            var database = window(DbConnectionEditDialog.class);
            fx(() -> {
                assertTrue(database.getScene().getRoot().lookupAll(".button").stream()
                        .noneMatch(node -> node instanceof Button button && "Test Connection".equals(button.getText())));
                press(database, "OK");
                return null;
            });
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
            close(app);
            assertTrue(Files.readString(folder.resolve("connection.json")).contains(address));

            start(app);
            var login = window(LoginDialog.class);
            fx(() -> {
                press(login, "Change Server");
                return null;
            });
            var change = window(InputBox.class);
            fx(() -> {
                assertEquals(address, ((TextField) change.getScene().lookup(".text-field")).getText());
                press(change, "OK");
                return null;
            });
            var attempt = window(LoginDialog.class);
            fx(() -> {
                editor(attempt, "User Name").setText("tester");
                editor(attempt, "Password").setText("wrong");
                press(attempt, "OK");
                return null;
            });
            until(() -> attempt.isShowing() ? null : Boolean.TRUE);
            var retry = window(LoginDialog.class);
            fx(() -> {
                assertNotSame(attempt, retry);
                assertEquals("tester", editor(retry, "User Name").getText());
                assertTrue(editor(retry, "Password").getText().isEmpty());
                editor(retry, "Password").setText(password);
                var languages = (ComboBox<?>) retry.getScene().lookup(".combo-box");
                languages.getSelectionModel().select(languages.getItems().indexOf("el-GR"));
                press(retry, "OK");
                return null;
            });
            close(app);
            assertEquals("el-GR", Files.readString(folder.resolve("LoginCulture.txt")));

            start(app);
            var restored = window(LoginDialog.class);
            fx(() -> {
                assertEquals("el-GR", ((ComboBox<?>) restored.getScene().lookup(".combo-box")).getValue());
                press(restored, "Cancel");
                return null;
            });
            until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
            fx(() -> {
                app.stop();
                return null;
            });
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
