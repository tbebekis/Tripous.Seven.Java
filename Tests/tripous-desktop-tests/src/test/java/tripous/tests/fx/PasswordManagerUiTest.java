/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import passwordmanager.App;
import passwordmanager.CreateMasterPasswordDialog;
import passwordmanager.MainWindow;
import passwordmanager.UnlockVaultDialog;
import passwordmanager.apphost.AppHost;
import passwordmanager.services.CredentialTransferService;
import passwordmanager.services.VaultService;
import tripous.SysConfig;
import tripous.data.Config;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real password manager windows with isolated demo databases. */
class PasswordManagerUiTest {
    //  ● Process isolation
    /** Gives each launch its own toolkit and registries. */
    private void launch(Path folder, String scenario) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                Session.class.getName(), folder.toString(), scenario).inheritIO().start();
        try {
            assertTrue(process.waitFor(50, TimeUnit.SECONDS), scenario);
            assertEquals(0, process.exitValue(), scenario);
        } finally {
            process.destroyForcibly();
        }
    }

    //  ● Scenarios
    /** Reopens the same vault with an independent JVM. */
    @Test
    void workspace(@TempDir Path folder) throws Exception {
        launch(folder, "first");
        assertTrue(Files.size(folder.resolve("password-manager.db3")) > 0);
        String saved = StartupConnections.addReport(folder);
        launch(folder, "restart");
        assertEquals(saved, Files.readString(folder.resolve("DbConnections.json")));
    }
    /** Cancelling setup must leave a usable uninitialized database. */
    @Test
    void cancelSetup(@TempDir Path folder) throws Exception {
        launch(folder, "cancel");
        launch(folder, "retry");
    }

    /** Drives a single application session. */
    public static final class Session {
        private static final String master = "DemoOnly123";

        //  ● Windows
        /** Waits for the requested stage or reports unexpected startup errors. */
        private static <T extends Stage> T window(Class<T> type) throws Exception {
            FxTest.awaitFx(() -> Window.getWindows().stream().anyMatch(stage ->
                    type.isInstance(stage) || stage instanceof MessageBox), type.getName());
            return FxTest.onFx(() -> {
                for (var stage : Window.getWindows()) {
                    if (stage instanceof MessageBox && type != MessageBox.class) {
                        fail(((TextArea) stage.getScene().lookup(".text-area")).getText());
                    }
                }
                return Window.getWindows().stream().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
            });
        }
        /** Checks the owner and selects a message box button. */
        private static void answer(Stage owner, String expected, String button) throws Exception {
            var dialog = window(MessageBox.class);
            FxTest.onFx(() -> {
                assertSame(owner, dialog.getOwner());
                String text = ((TextArea) dialog.getScene().lookup(".text-area")).getText();
                assertTrue(text.contains(expected), text);
                dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                        .map(Button.class::cast).filter(btn -> button.equals(btn.getText())).findFirst().orElseThrow().fire();
                return null;
            });
        }
        /** Exercises the same FXML controls as a user. */
        private static void submit(Stage dialog, String password, String confirmation) throws Exception {
            FxTest.onFx(() -> {
                assertSame(AppHost.startupMainWindow(), dialog.getOwner());
                assertSame(dialog.getOwner(), Ui.mainWindow());
                ((PasswordField) dialog.getScene().lookup("#edtPassword")).setText(password);
                if (confirmation != null) {
                    ((PasswordField) dialog.getScene().lookup("#edtConfirm")).setText(confirmation);
                }
                ((Button) dialog.getScene().lookup("#btnOK")).fire();
                return null;
            });
        }
        /** Waits for validation to finish before retrying. */
        private static void message(Stage dialog, String expected) throws Exception {
            FxTest.awaitFx(() -> ((Label) dialog.getScene().lookup("#lblMessage")).getText().contains(expected), expected);
            assertFalse(VaultService.isUnlocked());
        }
        /** Cancels the current dialog using the actual button. */
        private static void cancel(Stage dialog) throws Exception {
            FxTest.onFx(() -> {
                ((Button) dialog.getScene().lookup("#btnCancel")).fire();
                return null;
            });
        }
        /** Waits for the generated form and verifies its host. */
        private static DataForm credentials() throws Exception {
            var main = window(MainWindow.class);
            FxTest.awaitFx(() -> AppHost.contentHandler().findAppForm("Credential") instanceof DataForm form
                    && form.isFormInitialized(), "Credential form");
            return FxTest.onFx(() -> {
                assertTrue(VaultService.isUnlocked());
                assertFalse(AppHost.startupMainWindow().isShowing());
                assertSame(main, Ui.mainWindow());
                assertEquals(13, AppHost.toolBarCommands().size());
                assertTrue(AppHost.canExecute("Generate Password"));
                return (DataForm) AppHost.contentHandler().findAppForm("Credential");
            });
        }

        //  ● Commands
        /** Opens a command dialog and cancels it through the window manager. */
        private static void checkDialog(String name, Class<? extends Stage> type) throws Exception {
            var action = FxTest.onFx(() -> AppHost.executeAsync(name));
            var dialog = window(type);
            FxTest.onFx(() -> {
                assertSame(AppHost.mainWindow(), dialog.getOwner());
                if (type == DbConnectionEditDialog.class) {
                    assertTrue(dialog.getScene().getWidth() >= 560, "Connection editor width");
                    assertTrue(dialog.getScene().getHeight() >= 540, "Connection editor height");
                }
                dialog.close();
                return null;
            });
            action.toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        /** Saves disposable input through generated controls. */
        private static void insert(DataForm form) throws Exception {
            FxTest.onFx(() -> {
                form.execute(DataFormAction.Insert).toCompletableFuture().join();
                for (var field : form.itemPage().context().topTableUiInfo().fieldList()) {
                    switch (field.fieldName()) {
                        case "Title" -> ((TextField) field.control()).setText("Example");
                        case "Password" -> ((TextArea) field.control()).setText("v1:demo");
                        case "Notes" -> ((TextArea) field.control()).setText("Demo only");
                    }
                }
                form.execute(DataFormAction.Save).toCompletableFuture().join();
                assertEquals("v1:demo", form.currentRow().get("Password"));
                assertFalse(form.module().hasChanges());
                form.execute(DataFormAction.List).toCompletableFuture().join();
                AppHost.executeAsync("Categories").toCompletableFuture().join();
                assertNotNull(AppHost.contentHandler().findAppForm("Category"));
                return null;
            });
        }
        /** Checks cancellation, confirmed replacement and disposal of obsolete tabs. */
        private static void transfer(DataForm form) throws Exception {
            var main = AppHost.mainWindow();
            var export = FxTest.onFx(() -> AppHost.executeAsync("Export"));
            answer(main, "exported", "Close");
            export.toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertFalse(Files.readString(CredentialTransferService.getExportFilePath()).contains("Example"));
            AppHost.store().execSql("update Credential set Title='Changed'");
            var no = FxTest.onFx(() -> AppHost.executeAsync("Import"));
            answer(main, "replaces", "No");
            no.toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals("Changed", AppHost.store().selectResult("select Title from Credential"));
            Path path = CredentialTransferService.getExportFilePath();
            String original = Files.readString(path);
            Files.writeString(path, "null");
            var invalid = FxTest.onFx(() -> AppHost.executeAsync("Import"));
            answer(main, "replaces", "Yes");
            answer(main, "authenticated", "Close");
            invalid.toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertFalse(form.isDisposed());
            assertEquals("Changed", AppHost.store().selectResult("select Title from Credential"));
            Files.writeString(path, original);
            var yes = FxTest.onFx(() -> AppHost.executeAsync("Import"));
            answer(main, "replaces", "Yes");
            answer(main, "imported: 1", "Close");
            yes.toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertTrue(form.isDisposed());
            assertEquals("Example", AppHost.store().selectResult("select Title from Credential"));
            FxTest.onFx(() -> AppHost.executeAsync("Credentials")).toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        /** Exercises both outcomes of a lock and the lifetime of the old workspace. */
        private static void lock(boolean resume) throws Exception {
            var form = credentials();
            var previous = AppHost.mainWindow();
            var action = FxTest.onFx(() -> AppHost.executeAsync("Lock"));
            var dialog = window(UnlockVaultDialog.class);
            assertFalse(VaultService.isUnlocked());
            assertNull(AppHost.mainWindow());
            assertNull(AppHost.contentHandler());
            assertFalse(AppHost.canExecute("Credentials"));
            assertTrue(form.isDisposed());
            if (resume) {
                submit(dialog, "wrong", null);
                message(dialog, "Invalid");
                submit(dialog, master, null);
                var reopened = credentials();
                assertNotSame(previous, AppHost.mainWindow());
                FxTest.onFx(() -> {
                    assertEquals(1, reopened.module().listTable().rowCount());
                    reopened.execute(DataFormAction.Edit).toCompletableFuture().join();
                    assertEquals("v1:demo", reopened.currentRow().get("Password"));
                    return null;
                });
            } else {
                cancel(dialog);
            }
            action.toCompletableFuture().get(10, TimeUnit.SECONDS);
        }

        //  ● Entry point
        /** Checks the first run, cancellation, lock cycle and persistent application settings. */
        public static void main(String[] args) throws Exception {
            SysConfig.setAppFolderPath(Path.of(args[0]));
            Platform.startup(() -> Platform.setImplicitExit(false));
            var app = new App();
            try {
                FxTest.onFx(() -> {
                    app.start(new Stage());
                    return null;
                });
                var startup = AppHost.startupMainWindow();
                if (args[1].equals("restart")) {
                    submit(window(UnlockVaultDialog.class), master, null);
                    window(MainWindow.class);
                    FxTest.onFx(() -> {
                        assertNull(AppHost.contentHandler().findAppForm("Credential"));
                        AppHost.executeAsync("Credentials").toCompletableFuture().join();
                        return null;
                    });
                    credentials();
                    FxTest.onFx(() -> AppHost.executeAsync("Exit")).toCompletableFuture().get(10, TimeUnit.SECONDS);
                } else {
                    if (!args[1].equals("retry")) {
                        answer(startup, "default SQLite", "Close");
                        answer(startup, "empty database", "Close");
                    }
                    var dialog = window(CreateMasterPasswordDialog.class);
                    if (args[1].equals("first")) {
                        submit(dialog, master, "different");
                        message(dialog, "match");
                        submit(dialog, "abc", "abc");
                        message(dialog, "at least");
                        submit(dialog, master, master);
                        var form = credentials();
                        checkDialog("Application Settings", ConfigDialog.class);
                        checkDialog("ConnectionInfo", DbConnectionEditDialog.class);
                        insert(form);
                        transfer(form);
                        lock(true);
                        Config.setApplicationValue("PasswordManager.AutoOpenCredentialList", "false");
                        lock(false);
                    } else {
                        cancel(dialog);
                    }
                }
                FxTest.awaitFx(() -> Window.getWindows().isEmpty(), "Application exit");
                assertFalse(VaultService.isUnlocked());
            } finally {
                FxTest.onFx(() -> {
                    app.stop();
                    return null;
                });
                Platform.exit();
            }
        }
    }
}
