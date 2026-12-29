/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tripous.SysConfig;
import tripous.data.AppUserAccounts;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlStores;
import tripous.data.SystemSchema;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;
import tripous.samples.DesktopDemo;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.tests.fx.FxTest.*;

/** Exercises both published desktop hosts in isolated application processes. */
class DesktopDemoTest {
    private static final String enabled = "{\"DesktopDemo\":{\"Enabled\":true}}";
    private static final String changed = "Changed-demo-1!";
    @TempDir Path folder;

    //  ● Marker
    /** Only an explicit Boolean true enables provisioning. Invalid JSON must stop startup. */
    @Test
    void marker() throws IOException {
        var file = folder.resolve("desktop-demo.json");
        String previous = System.setProperty("jpackage.app-path", folder.resolve("Demo").toString());
        try {
            assertFalse(DesktopDemo.isEnabled(getClass()));
            for (String value : new String[]{"{}", enabled.replace("true", "false"), enabled.replace("true", "\"true\""),
                    enabled.replace("true", "1"), enabled.replace("Enabled", "enabled")}) {
                Files.writeString(file, value);
                assertFalse(DesktopDemo.isEnabled(getClass()));
            }
            Files.writeString(file, enabled);
            assertTrue(DesktopDemo.isEnabled(getClass()));
            Files.writeString(file, "{");
            assertThrows(IOException.class, () -> DesktopDemo.isEnabled(getClass()));
        } finally {
            if (previous == null) {
                System.clearProperty("jpackage.app-path");
            } else {
                System.setProperty("jpackage.app-path", previous);
            }
        }
    }

    //  ● Process isolation
    /** Supplies a launcher location and deliberately conflicting connection and debug settings. */
    private void launch(String app, String scenario) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-Djpackage.app-path=" + folder.resolve(app),
                "-Duser.home=" + folder, "-cp", System.getProperty("java.class.path"),
                DesktopDemoTest.class.getName(), app, scenario);
        builder.environment().put("XDG_CONFIG_HOME", folder.toString());
        builder.environment().put("APPDATA", folder.toString());
        String prefix = app.equals("MiniCrm") ? "TRIPOUS_MINI_CRM_" : "TRIPOUS_MINI_ERP_";
        builder.environment().put(prefix + "JAVA_CONNECTION", folder.resolve("external.db").toString());
        builder.environment().put(prefix + "DEBUG_USER", "admin");
        var log = folder.resolve("startup.log");
        var process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(40, TimeUnit.SECONDS), scenario);
            assertEquals(0, process.exitValue(), scenario + " " + Files.readString(log));
        } finally {
            process.destroyForcibly();
        }
    }
    /** Verifies independent folders, ignored connection files and preservation of a changed password. */
    @ParameterizedTest
    @ValueSource(strings = {"MiniCrm", "MiniErp"})
    void firstLaunchAndRestart(String app) throws Exception {
        Files.writeString(folder.resolve("desktop-demo.json"), enabled);
        var config = System.getProperty("os.name").startsWith("Mac") ? folder.resolve("Library/Application Support") : folder;
        var demo = Files.createDirectories(config.resolve("Tripous." + app + ".Java.Demo"));
        var file = demo.resolve(DbConfig.connectionsFileName());
        Files.writeString(file, "{");
        launch(app, "first");
        launch(app, "restart");
        assertEquals("{", Files.readString(file));
        assertFalse(Files.exists(folder.resolve("external.db")));
        assertFalse(Files.exists(config.resolve("Tripous." + app + ".Java")));
        assertFalse(Files.exists(config.resolve("Tripous." + app + ".Java.Development")));
    }

    /** Recovers after account creation without replacing the existing administrator. */
    @Test
    void resumeErp() throws Exception {
        Files.writeString(folder.resolve("desktop-demo.json"), enabled);
        launch("MiniErp", "prepare");
        launch("MiniErp", "inactive");
        launch("MiniErp", "resume");
    }

    //  ● Interrupted installation
    /** Leaves an existing database with a disabled administrator and no sample records. */
    private static void prepare() throws Exception {
        SysConfig.setAppName("Tripous.MiniErp.Java.Demo");
        var folder = Files.createDirectories(SysConfig.appFolderPath());
        var info = new DbConnectionInfo();
        info.setName(DbConfig.defaultConnectionName());
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString("Database=" + folder.resolve("mini-erp.db3"));
        Db.connections().add(info);
        SystemSchema.register(info.name()).execute();
        minierp.lib.Registry.registerSchemas(info.name()).execute();
        new AppUserAccounts(info).createFirstAdministrator("admin", "Existing Administrator", changed);
        SqlStores.createDefaultSqlStore().execSql("update SYS_APP_USER set IsActive = 0");
    }
    /** Requires an eligible audit user and restores the account for the next launch. */
    private static void inactive() throws Exception {
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Missing active administrator");
        onFx(() -> {
            var box = Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow();
            assertTrue(((TextArea) box.getScene().lookup(".text-area")).getText().contains("active administrator"));
            box.hide();
            return null;
        });
        awaitFx(() -> !Ui.mainWindow().isShowing(), "Failed startup still open");
        assertTrue(minierp.lib.SampleData.isPending(Db.getDefaultConnectionInfo()));
        assertEquals(1, SqlStores.createDefaultSqlStore().execSql("update SYS_APP_USER set IsActive = 1"));
    }

    //  ● Real application
    /** Requires interactive authentication on both starts, including development builds. */
    private static void signIn(boolean crm, boolean first) throws Exception {
        awaitFx(() -> Window.getWindows().stream().filter(LoginDialog.class::isInstance)
                .flatMap(window -> window.getScene().getRoot().lookupAll(".button").stream())
                .anyMatch(node -> node instanceof Button button && button.isDefaultButton() && !button.isDisabled()),
                "Demo sign-in");
        onFx(() -> {
            var login = Window.getWindows().stream().filter(LoginDialog.class::isInstance).findFirst().orElseThrow();
            var root = login.getScene().getRoot();
            for (var field : root.lookupAll(".text-field")) {
                if (field instanceof TextField text) {
                    text.setText(text instanceof PasswordField ? (first ? "tripous" : changed) : "admin");
                }
            }
            root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(Button::isDefaultButton).findFirst().orElseThrow().fire();
            return null;
        });
        awaitFx(() -> (crm ? minicrm.app.apphost.AppHost.contentHandler() != null
                : minierp.app.apphost.AppHost.contentHandler() != null)
                || Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "Demo workspace");
        onFx(() -> {
            for (var window : Window.getWindows()) {
                if (window instanceof MessageBox) {
                    fail("Unexpected message during demo sign-in");
                }
            }
            return null;
        });
        var context = crm ? minicrm.app.apphost.AppHost.commandContext() : minierp.app.apphost.AppHost.commandContext();
        assertTrue(context.currentUser().isGod());
        var info = Db.getDefaultConnectionInfo();
        assertEquals(DbServerType.Sqlite, info.dbServerType());
        assertTrue(Files.exists(SysConfig.appFolderPath().resolve(crm ? "mini-crm.db3" : "mini-erp.db3")));
        var store = SqlStores.createDefaultSqlStore();
        assertEquals(1, store.integerResult("select count(*) from SYS_APP_USER", 0));
        if (crm) {
            assertEquals(2, store.integerResult("select count(*) from Customer", 0));
        } else {
            assertFalse(minierp.lib.SampleData.isPending(info));
            assertEquals(context.currentUser().id(), store.stringResult("select CreatedBy from Trade where Code='DRAFT-SO-SAMPLE-001'"));
        }
        if (first) {
            new AppUserAccounts(info).changePassword(context, "tripous", changed);
        }
        assertFalse(onFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance)));
    }
    /** Runs one application without sharing its registries or JavaFX toolkit. */
    public static void main(String[] args) throws Exception {
        boolean crm = args[0].equals("MiniCrm");
        if (args[1].equals("prepare")) {
            prepare();
            return;
        }
        Application app = crm ? new minicrm.app.App() : new minierp.app.App();
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            onFx(() -> {
                app.start(new Stage());
                return null;
            });
            if (args[1].equals("inactive")) {
                inactive();
            } else {
                signIn(crm, args[1].equals("first"));
            }
            assertEquals("Tripous." + args[0] + ".Java.Demo", SysConfig.appName());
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
