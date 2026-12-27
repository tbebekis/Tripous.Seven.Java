/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import minicrm.desktop.MainWindow;
import minicrm.remapp.apphost.AppHost;
import minicrm.remclient.WebApiClient;
import minicrm.webapi.ApiTestHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.CommandDef;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.data.DataRegistry;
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
    private static void close(App app, String user) throws Exception {
        var main = window(MainWindow.class);
        fx(() -> {
            assertSame(main, Ui.mainWindow());
            assertTrue(main.getTitle().contains(user));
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

    //  ● Workspace
    /** Executes a leaf using the real sidebar toolbar. */
    @SuppressWarnings("unchecked")
    private static void select(MainWindow main, String name) {
        var tree = (TreeView<CommandDef>) main.getScene().lookup(".tree-view");
        var groups = tree.getRoot().getChildren();
        assertEquals("CRM", groups.getLast().getValue().name());
        var item = groups.stream().flatMap(group -> group.getChildren().stream())
                .filter(row -> name.equals(row.getValue().name())).findFirst().orElseThrow();
        item.getParent().setExpanded(true);
        tree.getSelectionModel().select(item);
        main.getScene().lookup("#pagerSideBar").lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && button.getTooltip() != null
                        && "Execute".equals(button.getTooltip().getText()))
                .map(Button.class::cast).findFirst().orElseThrow().fire();
    }
    /** Waits for the toolbar selection and the applied JavaFX palette to agree. */
    private static ComboBox<?> theme(MainWindow main, String name) throws Exception {
        return until(() -> main.getScene().lookup("#cboTheme") instanceof ComboBox<?> selector
                && name.equals(selector.getValue()) && !selector.isDisabled()
                && main.getScene().getStylesheets().getFirst().endsWith("/" + name.toLowerCase(java.util.Locale.ROOT) + ".css")
                ? selector : null);
    }
    /** Changes the next address independently of the current HTTP session. */
    private void nextServer(ConfigDialog dialog, String address) throws Exception {
        fx(() -> {
            press(dialog, "Web API Address");
            return null;
        });
        var prompt = window(InputBox.class);
        fx(() -> {
            ((TextField) prompt.getScene().lookup(".text-field")).setText(address);
            press(prompt, "OK");
            return null;
        });
        var message = window(MessageBox.class);
        assertTrue(Files.readString(folder.resolve("connection.json")).contains(address));
        fx(() -> {
            press(message, "Close");
            return null;
        });
        window(ConfigDialog.class);
    }
    /** Verifies toolbar persistence, rejection, the JSON dialog and separate connection preferences. */
    @SuppressWarnings("unchecked")
    private void settings(String address) throws Exception {
        var main = window(MainWindow.class);
        var selector = (ComboBox<String>) theme(main, "Dark");
        fx(() -> {
            selector.setValue("Forest");
            assertTrue(selector.isDisabled());
            return null;
        });
        theme(main, "Forest");
        fx(() -> {
            selector.setValue("Unknown");
            return null;
        });
        var error = window(MessageBox.class);
        fx(() -> {
            assertEquals("Forest", selector.getValue());
            press(error, "Close");
            return null;
        });
        theme(main, "Forest");
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var dialog = window(ConfigDialog.class);
        var editor = fx(() -> (ComboBox<String>) dialog.getScene().getRoot().lookupAll(".combo-box").stream()
                .filter(node -> Ui.THEME.equals(node.getId())).findFirst().orElseThrow());
        fx(() -> {
            assertEquals("Forest", editor.getValue());
            editor.setValue("Invalid");
            press(dialog, "OK");
            return null;
        });
        until(() -> dialog.getScene().getRoot().lookupAll(".label").stream()
                .anyMatch(node -> node instanceof Label label && "Invalid theme.".equals(label.getText()))
                ? Boolean.TRUE : null);
        fx(() -> {
            assertTrue(dialog.isShowing());
            assertEquals("Forest", selector.getValue());
            editor.setValue("Coffee");
            return null;
        });
        nextServer(dialog, address + "next/");
        fx(() -> {
            press(dialog, "OK");
            return null;
        });
        until(() -> dialog.isShowing() ? null : Boolean.TRUE);
        theme(main, "Coffee");
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var reopened = window(ConfigDialog.class);
        nextServer(reopened, address);
        fx(() -> {
            press(reopened, "Cancel");
            return null;
        });
        until(() -> reopened.isShowing() ? null : Boolean.TRUE);
    }
    /** Checks duplicate suppression, session bindings, references and server diagnostics. */
    private static void workspace() throws Exception {
        var main = window(MainWindow.class);
        until(() -> main.getScene().lookup(".tree-view") instanceof TreeView<?> tree
                && !tree.getRoot().getChildren().isEmpty() ? tree : null);
        var pager = fx(() -> {
            select(main, "Customer");
            select(main, "Customer");
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        var form = until(() -> !pager.getTabs().isEmpty() && pager.getTabs().getFirst().getContent()
                instanceof DataForm data && data.isInListState() ? data : null);
        var reference = fx(() -> {
            assertEquals(1, pager.getTabs().size());
            var context = form.dataFormContext();
            assertInstanceOf(RemoteFormDataModule.class, context.dataSource());
            var registry = assertInstanceOf(DesktopSessionRegistry.class, context.registryFinder());
            assertSame(registry.findModule("Customer"), form.moduleDef());
            assertEquals(ItemStructureFactBoxControl.class.getName(),
                    form.moduleDef().factBoxes().get("Structure").desktopControlClassName());
            return context.referenceDataSourceFactory().apply("Contact");
        });
        assertInstanceOf(RemoteFormDataModule.class, reference.toCompletableFuture().get(10, TimeUnit.SECONDS));
        for (String name : new String[] {"Activity", "Contact", "ActivityType", "SysNumberSeries", "SysLang", "SysLog"}) {
            fx(() -> {
                select(main, name);
                return null;
            });
            until(() -> pager.getSelectionModel().getSelectedItem().getContent() instanceof DataForm selected
                    && selected.formDef().name().equals(name) && selected.isInListState() ? selected : null);
        }
        fx(() -> {
            assertEquals(7, pager.getTabs().size());
            select(main, "Customer");
            assertSame(form, pager.getSelectionModel().getSelectedItem().getContent());
            return null;
        });
        fx(() -> form.execute(DataFormAction.Insert)).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals(DataFormState.Insert, form.formState());
            assertTrue(form.itemPage().hasFactBoxPane());
            select(main, "ConnectionInfo");
            return null;
        });
        var info = until(() -> Window.getWindows().stream().filter(DbConnectionEditDialog.class::isInstance)
                .map(DbConnectionEditDialog.class::cast).findFirst().orElse(null));
        fx(() -> {
            press(info, "Close");
            return null;
        });
        for (boolean enabled : new boolean[] {true, false}) {
            fx(() -> {
                main.getScene().lookup("#pnlToolBar").lookupAll(".toggle-button").stream()
                        .filter(node -> node.getUserData() instanceof CommandDef command && "LogSql".equals(command.name()))
                        .map(ToggleButton.class::cast).findFirst().orElseThrow().fire();
                return null;
            });
            until(() -> AppHost.api().includeSqlLog() == enabled ? Boolean.TRUE : null);
        }
    }

    //  ● Account administration
    /** Opens the real Home menu so the form rechecks the selected page and user. */
    private static void home(RemoteAppUsersForm form, String caption) {
        var button = form.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(item -> item.getContextMenu() != null && item.getContextMenu().getItems().stream()
                        .anyMatch(command -> caption.equals(command.getText()))).findFirst().orElseThrow();
        button.fire();
        var menu = button.getContextMenu();
        var item = menu.getItems().stream().filter(command -> caption.equals(command.getText()))
                .findFirst().orElseThrow();
        assertFalse(item.isDisable());
        menu.hide();
        item.fire();
    }
    /** Submits an administrative reset or a personal password change. */
    private static void passwordDialog(String current, String replacement, boolean success) throws Exception {
        var prompt = window(ChangePasswordDialog.class);
        fx(() -> {
            if (current != null)
                editor(prompt, "Current Password").setText(current);
            editor(prompt, "New Password").setText(replacement);
            editor(prompt, "Confirm Password").setText(replacement);
            press(prompt, "OK");
            return null;
        });
        var result = window(MessageBox.class);
        fx(() -> {
            var text = ((TextArea) result.getScene().lookup(".text-area")).getText();
            assertEquals(success, "Password changed.".equals(text));
            assertFalse(text.contains(replacement));
            press(result, "Close");
            return null;
        });
        until(() -> result.isShowing() ? null : Boolean.TRUE);
    }
    /** Confirms server-side revocation while the other client still holds its access token. */
    private static void assertRevoked(WebApiClient probe) {
        var rejection = assertThrows(ExecutionException.class,
                () -> probe.getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(rejection.getCause().getMessage().contains("HTTP 401"));
    }
    /** Creates and resets a profile through a remote form with no local DataModule. */
    private static String createAndReset(WebApiClient probe) throws Exception {
        var main = window(MainWindow.class);
        var pager = fx(() -> {
            select(main, "SysAppUsers");
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        var users = until(() -> pager.getSelectionModel().getSelectedItem().getContent() instanceof RemoteAppUsersForm form
                && form.isInListState() && form.canExecute(DataFormAction.Home) ? form : null);
        fx(() -> {
            assertNull(users.module());
            assertFalse(users.canExecute(DataFormAction.Insert));
            assertFalse(users.canExecute(DataFormAction.Delete));
            home(users, "Create User");
            return null;
        });
        String original = UUID.randomUUID().toString();
        var create = window(FirstRunDialog.class);
        fx(() -> {
            editor(create, "Full Name").setText("Regular User");
            editor(create, "User Name").setText("regular");
            editor(create, "Password").setText(original);
            editor(create, "Confirm Password").setText(original);
            press(create, "OK");
            return null;
        });
        var row = until(() -> users.canExecute(DataFormAction.Home)
                ? users.dataFormContext().dataSource().listTable().findRow("UserName", "regular") : null);
        assertTrue(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
        fx(() -> {
            users.dataFormContext().dataSource().listTable().setCurrentRow(row);
            return users.execute(DataFormAction.Edit);
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals("regular", users.currentRow().get("UserName"));
            home(users, "Change Password");
            return null;
        });
        String password = " " + UUID.randomUUID() + " ";
        passwordDialog(null, password, true);
        assertRevoked(probe);
        assertFalse(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
        return password;
    }
    /** Confirms that a new session cannot inherit administrative commands or forms. */
    private static void regularWorkspace(App app, WebApiClient probe) throws Exception {
        String password = createAndReset(probe);
        close(app, "tester");
        start(app);
        var login = window(LoginDialog.class);
        fx(() -> {
            editor(login, "User Name").setText("regular");
            editor(login, "Password").setText(password);
            press(login, "OK");
            return null;
        });
        var main = window(MainWindow.class);
        theme(main, "Dark");
        until(() -> main.getScene().lookup(".tree-view") instanceof TreeView<?> tree
                && !tree.getRoot().getChildren().isEmpty() ? tree : null);
        fx(() -> {
            var tree = (TreeView<?>) main.getScene().lookup(".tree-view");
            var names = tree.getRoot().getChildren().stream().flatMap(group -> group.getChildren().stream())
                    .map(item -> ((CommandDef) item.getValue()).name()).toList();
            assertTrue(names.contains("Customer"));
            assertFalse(names.contains("ConnectionInfo"));
            assertFalse(names.contains("SysLog"));
            assertFalse(names.contains("SysAppUsers"));
            assertTrue(main.getScene().lookup("#pnlToolBar").lookupAll(".toggle-button").stream()
                    .noneMatch(node -> node.getUserData() instanceof CommandDef command && "LogSql".equals(command.name())));
            return null;
        });
        assertTrue(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
        String replacement = UUID.randomUUID().toString();
        for (boolean valid : new boolean[] {false, true}) {
            fx(() -> {
                select(main, "ChangePassword");
                return null;
            });
            passwordDialog(valid ? password : password.trim(), replacement, valid);
            if (!valid)
                assertEquals(StartupStep.Ready, probe.getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        }
        assertRevoked(probe);
        assertEquals(StartupStep.Ready,
                fx(AppHost::api).getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        close(app, "regular");
        assertFalse(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
        assertTrue(probe.signInAsync("regular", replacement).toCompletableFuture().get(10, TimeUnit.SECONDS));
        probe.signOutAsync().toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Breaks only the test server registry and checks revocation after successful authentication. */
    private static void failedRegistry(App app, String password) throws Exception {
        var modules = DataRegistry.modules();
        int index = modules.indexOfName("Activity");
        var activity = modules.remove(index);
        try {
            start(app);
            var login = window(LoginDialog.class);
            fx(() -> {
                editor(login, "User Name").setText("tester");
                editor(login, "Password").setText(password);
                press(login, "OK");
                return null;
            });
            var error = window(MessageBox.class);
            fx(() -> {
                assertInstanceOf(StartupMainWindow.class, Ui.mainWindow());
                assertTrue(((TextArea) error.getScene().lookup(".text-area")).getText().contains("desktop registry"));
                press(error, "Close");
                return null;
            });
            until(() -> Window.getWindows().isEmpty() ? Boolean.TRUE : null);
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
            fx(() -> {
                app.stop();
                return null;
            });
        } finally {
            modules.add(index, activity);
        }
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
            settings(address);
            workspace();
            try (var http = HttpClient.newHttpClient()) {
                regularWorkspace(app, new WebApiClient(http, URI.create(address)));
            }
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
            theme(window(MainWindow.class), "Coffee");
            close(app, "tester");
            assertEquals("el-GR", Files.readString(folder.resolve("LoginCulture.txt")));

            failedRegistry(app, password);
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
