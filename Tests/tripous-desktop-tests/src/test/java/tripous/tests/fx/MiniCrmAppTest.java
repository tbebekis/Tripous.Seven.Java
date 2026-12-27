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
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import minicrm.app.App;
import minicrm.app.apphost.AppHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.SysConfig;
import tripous.data.AppUserAccounts;
import tripous.data.Config;
import tripous.data.ConfigScope;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SystemSchema;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.tests.fx.FxTest.*;

/** Exercises fresh application processes against the same temporary SQLite database. */
class MiniCrmAppTest {
    @TempDir Path folder;

    //  ● Process isolation
    /** Launches with fresh global registries and no inherited application connection. */
    private void launch(String scenario, String debugUser) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                MiniCrmAppTest.class.getName(), folder.toString(), scenario, System.getProperty("minicrm.development", "false"));
        builder.environment().remove("TRIPOUS_MINI_CRM_JAVA_CONNECTION");
        builder.environment().put("TRIPOUS_MINI_CRM_DEBUG_USER", debugUser);
        var log = folder.resolve("startup.log");
        var process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(35, TimeUnit.SECONDS), scenario);
            assertEquals(0, process.exitValue(), scenario + " " + Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }

    //  ● Dialog interaction
    /** Finds the visible dialog of a given type. */
    private static <T extends Stage> T find(Class<T> type) {
        return Window.getWindows().stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }
    /** Waits for the deferred dialog initialization to enable acceptance. */
    private static Button action(Stage stage) {
        return stage == null ? null : stage.getScene().getRoot().lookupAll(".button").stream()
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.isDefaultButton() && !button.isDisabled()).findFirst().orElse(null);
    }
    /** Waits for a dialog and submits its default action. */
    private static void submit(Class<? extends Stage> type, String password) throws Exception {
        awaitFx(() -> action(find(type)) != null || find(MessageBox.class) != null, type.getSimpleName());
        var dialog = onFx(() -> {
            Stage stage = find(type);
            assertNotNull(stage, type.getSimpleName());
            var scene = stage.getScene();
            if (password != null) {
                for (var field : scene.getRoot().lookupAll(".text-field")) {
                    if (field instanceof TextField text) {
                        text.setText(text instanceof PasswordField ? password : "tester");
                    }
                }
            }
            if (stage instanceof MessageBox) {
                assertTrue(((TextArea) scene.lookup(".text-area")).getText().contains("three attempts"));
            }
            action(stage).fire();
            return stage;
        });
        awaitFx(() -> !dialog.isShowing(), "Dialog did not close");
    }
    /** Checks the actual session after the account dialogs complete. */
    private static void exercise(String scenario, boolean development) throws Exception {
        if (scenario.equals("cancel")) {
            awaitFx(() -> action(find(DbConnectionEditDialog.class)) != null, "Connection dialog");
            onFx(() -> {
                find(DbConnectionEditDialog.class).close();
                return null;
            });
            awaitFx(() -> !Ui.mainWindow().isShowing(), "Cancelled startup still open");
            assertNull(AppHost.commandContext());
            return;
        }
        if (scenario.equals("first")) {
            submit(DbConnectionEditDialog.class, null);
            submit(FirstRunDialog.class, "sample-test-1!");
        } else if (scenario.equals("reject")) {
            for (int i = 0; i < 3; i++) {
                submit(LoginDialog.class, "incorrect");
            }
            submit(MessageBox.class, null);
            awaitFx(() -> !Ui.mainWindow().isShowing(), "Startup still open");
            assertNull(AppHost.commandContext());
            return;
        } else if (!development || scenario.equals("required") || scenario.equals("multiple")) {
            submit(LoginDialog.class, "incorrect");
            submit(LoginDialog.class, "sample-test-1!");
        }
        awaitFx(() -> AppHost.commandContext() != null, "No authenticated session");
        var context = AppHost.commandContext();
        assertTrue(context.currentUser().isGod());
        assertEquals("tester", context.currentUser().userName());
        assertEquals(SystemSchema.DEFAULT_COMPANY_ID, context.companyId());
        assertEquals(development, DataRegistry.configProperties().containsName("UseUsers"));
        if (development && scenario.equals("restart")) {
            new AppUserAccounts(Db.getDefaultConnectionInfo()).createUser(context, "second", "Second", "sample-test-2!");
        }
        if (scenario.equals("named")) {
            Config.setValue("UseUsers", "true", ConfigScope.System, context);
        }
    }

    //  ● Tests
    /** Checks first run, subsequent authentication, retry and exhaustion. */
    @Test
    void startup() throws Exception {
        launch("cancel", "");
        assertFalse(Files.exists(folder.resolve(DbConfig.connectionsFileName())));
        launch("first", "");
        assertTrue(Files.exists(folder.resolve(DbConfig.connectionsFileName())));
        launch("reject", "missing");
        launch("restart", "");
        if (Boolean.getBoolean("minicrm.development")) {
            launch("multiple", "");
            launch("named", "tester");
        }
        launch("required", "tester");
    }
    /** Runs one isolated startup using the production host and dialogs. */
    public static void main(String[] args) throws Exception {
        SysConfig.setAppFolderPath(Path.of(args[0]));
        Platform.startup(() -> Platform.setImplicitExit(false));
        var app = new App();
        try {
            onFx(() -> {
                app.start(new Stage());
                return null;
            });
            exercise(args[1], Boolean.parseBoolean(args[2]));
        } finally {
            onFx(() -> {
                if (Ui.mainWindow() instanceof Stage window) {
                    window.close();
                }
                app.stop();
                return null;
            });
            Platform.exit();
        }
    }
}
