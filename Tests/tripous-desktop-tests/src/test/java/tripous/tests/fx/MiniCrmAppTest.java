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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import minicrm.app.App;
import minicrm.app.CrmAppUsersForm;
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
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.SqlParams;
import tripous.data.SystemSchema;
import tripous.desktop.fx.ChangePasswordDialog;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.ItemStructureFactBoxControl;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.ResourceTranslationsForm;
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
        submit(type, password, "tester");
    }
    /** Supplies a specific user for access checks. */
    private static void submit(Class<? extends Stage> type, String password, String user) throws Exception {
        awaitFx(() -> action(find(type)) != null || find(MessageBox.class) != null, type.getSimpleName());
        var dialog = onFx(() -> {
            Stage stage = find(type);
            assertNotNull(stage, type.getSimpleName());
            var scene = stage.getScene();
            if (password != null) {
                for (var field : scene.getRoot().lookupAll(".text-field")) {
                    if (field instanceof TextField text) {
                        text.setText(text instanceof PasswordField ? password : user);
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
    //  ● Workspace
    /** Dispatches through the same command registry as the toolbar and the tree. */
    private static Object execute(String name) throws Exception {
        return onFx(() -> AppHost.executeAsync(name)).toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Checks the actual window transition and the filtered navigation. */
    private static void workspace(boolean admin) throws Exception {
        awaitFx(() -> AppHost.contentHandler() != null || find(MessageBox.class) != null, "Workspace startup");
        onFx(() -> {
            assertNull(find(MessageBox.class));
            assertNull(AppHost.startupMainWindow());
            assertSame(AppHost.mainWindow(), Ui.mainWindow());
            assertTrue(AppHost.mainWindow().isShowing());
            assertInstanceOf(CommandTreeViewForm.class, AppHost.sideBarHandler().pager().getTabs().getFirst().getContent());
            assertEquals(admin, AppHost.canExecute("SysAppUsers"));
            assertEquals(admin, AppHost.canExecute("StringResources"));
            assertEquals(admin, AppHost.canExecute("ConnectionInfo"));
            assertEquals(admin, AppHost.toolBarCommands().stream().anyMatch(d -> d.name().equals("LogSql")));
            assertTrue(AppHost.canExecute("Customer"));
            assertTrue(AppHost.canExecute("ChangePassword"));
            return null;
        });
    }
    /** Opens the session forms and reselects an existing customer without replacing its source. */
    private static void forms() throws Exception {
        var customer = assertInstanceOf(DataForm.class, execute("Customer"));
        awaitFx(() -> customer.isSetupDone() && !customer.isListEmpty(), "Customer list");
        assertInstanceOf(DesktopSessionRegistry.class, customer.dataFormContext().registryFinder());
        assertSame(AppHost.commandContext(), customer.module().userContext());
        assertEquals(ItemStructureFactBoxControl.class.getName(),
                customer.moduleDef().factBoxes().get("Structure").desktopControlClassName());
        for (String name : new String[]{"ActivityType", "Contact", "Activity", "SysLang", "SysLog", "SysNumberSeries", "SysAppUsers"}) {
            var form = assertInstanceOf(DataForm.class, execute(name));
            awaitFx(form::isSetupDone, name);
            if (name.equals("SysAppUsers")) {
                assertInstanceOf(CrmAppUsersForm.class, form);
            }
        }
        var resources = assertInstanceOf(ResourceTranslationsForm.class, execute("StringResources"));
        awaitFx(resources::isSetupDone, "Translations");
        assertSame(customer, execute("customer"));
        onFx(() -> {
            assertTrue(customer.isSelectedForm());
            assertEquals(9, AppHost.contentHandler().pager().getTabs().size());
            assertTrue(customer.closeForm());
            return null;
        });
        assertNotSame(customer, execute("Customer"));
        assertNull(onFx(() -> find(MessageBox.class)));
    }
    /** Verifies revocation through the profile editor and the personal password command. */
    private static void password(boolean reset) throws Exception {
        var context = AppHost.commandContext();
        var user = context.currentUser();
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var store = AppHost.store();
        store.execSql("insert into AppUserSession (Id,AppUserId,CreatedAt,ExpiresAt,RefreshTokenVersion)"
                + " values (:Id,:User,:StartTime,:EndTime,1)", new SqlParams().add("Id", user.id())
                .add("User", user.id()).add("StartTime", now).add("EndTime", now.plusDays(1)));
        if (reset) {
            var form = assertInstanceOf(CrmAppUsersForm.class, execute("SysAppUsers"));
            awaitFx(() -> form.canExecute(DataFormAction.Edit), "Edit profile");
            onFx(() -> form.execute(DataFormAction.Edit)).toCompletableFuture().get(10, TimeUnit.SECONDS);
            onFx(() -> {
                assertEquals(user.id(), form.currentRow().get("Id"));
                var home = form.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                        .filter(button -> button.getContextMenu() != null && button.getContextMenu().getItems().stream()
                                .anyMatch(item -> "Change Password".equals(item.getText()))).findFirst().orElseThrow();
                home.fire();
                var menu = home.getContextMenu();
                menu.hide();
                menu.getItems().stream().filter(item -> "Change Password".equals(item.getText()))
                        .findFirst().orElseThrow().fire();
                return null;
            });
        } else {
            onFx(() -> AppHost.executeAsync("ChangePassword"));
        }
        awaitFx(() -> action(find(ChangePasswordDialog.class)) != null, "Password prompt");
        onFx(() -> {
            if (!reset) {
                AccountDialogsTest.editor("Current Password").setText("sample-test-2!");
            }
            AccountDialogsTest.editor("New Password").setText("replacement-3!");
            AccountDialogsTest.editor("Confirm Password").setText("replacement-3!");
            AccountDialogsTest.click(true);
            return null;
        });
        awaitFx(() -> find(MessageBox.class) != null, "Password confirmation");
        onFx(() -> {
            var dialog = find(MessageBox.class);
            assertTrue(((TextArea) dialog.getScene().lookup(".text-area")).getText().contains("Password changed"));
            action(dialog).fire();
            return null;
        });
        assertEquals(1, store.integerResult("select count(*) from AppUserSession where RevokedAt is not null"
                + " and AppUserId = :Id", 0, new SqlParams().add("Id", user.id())));
        var accounts = new AppUserAccounts(Db.getDefaultConnectionInfo());
        assertNotNull(accounts.authenticate(user.userName(), "replacement-3!"));
        if (reset) {
            accounts.changePassword(context, "replacement-3!", "sample-test-1!");
        }
    }
    /** Checks the actual session after the account dialogs complete. */
    private static void exercise(String scenario, boolean development) throws Exception {
        if (scenario.equals("duplicate") || scenario.equals("sensitive")) {
            awaitFx(() -> action(find(MessageBox.class)) != null, "Startup error");
            onFx(() -> {
                var dialog = find(MessageBox.class);
                String message = ((TextArea) dialog.getScene().lookup(".text-area")).getText();
                assertFalse(message.contains("synthetic-value"));
                assertTrue(message.contains(scenario.equals("duplicate")
                        ? "Duplicate database connection name: Demo" : "sensitive details omitted"));
                assertEquals(development, message.contains("DbConnections.checkNames("));
                action(dialog).fire();
                return null;
            });
            awaitFx(() -> !Ui.mainWindow().isShowing(), "Failed startup still open");
            return;
        }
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
            awaitFx(() -> action(find(DbConnectionEditDialog.class)) != null, "Pending connection setup");
            StartupConnections.edit();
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
        } else if (scenario.equals("standard")) {
            submit(LoginDialog.class, "sample-test-2!", "second");
            workspace(false);
            assertEquals("second", AppHost.commandContext().currentUser().userName());
            password(false);
            execute("Logout");
            assertFalse(onFx(() -> AppHost.mainWindow().isShowing()));
            return;
        } else if (!development || scenario.equals("required") || scenario.equals("multiple")) {
            submit(LoginDialog.class, "incorrect");
            submit(LoginDialog.class, "sample-test-1!");
        }
        workspace(true);
        if (scenario.equals("first")) {
            forms();
            var dialog = onFx(() -> AppHost.executeAsync("ApplicationSettings"));
            submit(ConfigDialog.class, null);
            dialog.toCompletableFuture().get(10, TimeUnit.SECONDS);
            password(true);
        }
        var context = AppHost.commandContext();
        assertTrue(context.currentUser().isGod());
        assertEquals("tester", context.currentUser().userName());
        assertEquals(SystemSchema.DEFAULT_COMPANY_ID, context.companyId());
        assertEquals(development, DataRegistry.configProperties().containsName("UseUsers"));
        if (scenario.equals("restart")) {
            new AppUserAccounts(Db.getDefaultConnectionInfo()).createUser(context, "second", "Second", "sample-test-2!");
        }
        if (scenario.equals("named")) {
            Config.setValue("UseUsers", "true", ConfigScope.System, context);
        }
    }

    //  ● Tests
    /** Exercises both ordinary and sensitive failure messages through the actual startup dialog. */
    @Test
    void startupDiagnostics() throws Exception {
        var connections = new DbConnections();
        var info = new DbConnectionInfo();
        info.setName("Demo");
        connections.list().add(info);
        connections.list().add(info);
        connections.save(folder.resolve(DbConfig.connectionsFileName()));
        launch("duplicate", "");
        info.setName("User ID=test;Pwd=synthetic-value");
        connections.save(folder.resolve(DbConfig.connectionsFileName()));
        launch("sensitive", "");
    }
    /** Checks first run, subsequent authentication, retry and exhaustion. */
    @Test
    void startup() throws Exception {
        launch("cancel", "");
        assertFalse(Files.exists(folder.resolve(DbConfig.connectionsFileName())));
        StartupConnections.prepare(folder);
        launch("first", "");
        StartupConnections.verify(folder, "mini-crm.db3");
        launch("reject", "missing");
        launch("restart", "");
        if (Boolean.getBoolean("minicrm.development")) {
            launch("multiple", "");
            launch("named", "tester");
        }
        launch("required", "tester");
        launch("standard", "");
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
