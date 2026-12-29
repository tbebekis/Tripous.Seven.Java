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
import java.util.List;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeView;
import javafx.stage.Stage;
import javafx.stage.Window;
import minierp.app.App;
import minierp.app.apphost.AppHost;
import minierp.desktop.common.AppDashboardForm;
import minierp.desktop.SalesOrderForm;
import minierp.desktop.common.SelectViewForm;
import minierp.lib.AppSettings;
import minierp.lib.SampleData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.CommandDef;
import tripous.Sys;
import tripous.SysConfig;
import tripous.data.AppUserAccounts;
import tripous.data.Config;
import tripous.data.ConfigScope;
import tripous.data.DataRegistry;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.SystemSchema;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;
import static tripous.tests.fx.FxTest.*;

/** Exercises fresh application processes against the same temporary SQLite database. */
class MiniErpAppTest {
    @TempDir Path folder;

    //  ● Process isolation
    /** Launches with fresh global registries and no inherited application connection. */
    private void launch(String scenario, String debugUser) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp", System.getProperty("java.class.path"),
                MiniErpAppTest.class.getName(), folder.toString(), scenario, System.getProperty("minierp.development", "false"));
        builder.environment().remove("TRIPOUS_MINI_ERP_JAVA_CONNECTION");
        builder.environment().put("TRIPOUS_MINI_ERP_DEBUG_USER", debugUser);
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
                .filter(btn -> btn.isDefaultButton() && !btn.isDisabled()).findFirst().orElse(null);
    }
    /** Waits for a dialog and submits its default action. */
    private static void submit(Class<? extends Stage> type, String password) throws Exception {
        submit(type, password, "tester");
    }
    /** Supplies the account name for an isolated sign-in. */
    private static void submit(Class<? extends Stage> type, String password, String user) throws Exception {
        awaitFx(() -> action(find(type)) != null || find(MessageBox.class) != null, type.getSimpleName());
        var dialog = onFx(() -> {
            Stage stage = find(type);
            assertNotNull(stage, type.getSimpleName());
            var scene = stage.getScene();
            if (password != null) {
                for (var field : scene.getRoot().lookupAll(".text-field")) {
                    if (field instanceof TextField edt) {
                        edt.setText(edt instanceof PasswordField ? password : user);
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

    //  ● Sample data
    /** Answers the actual workspace dialog after checking its owner and text. */
    private static void answer(String title, String expected, String button) throws Exception {
        awaitFx(() -> find(MessageBox.class) != null, title);
        onFx(() -> {
            var dialog = find(MessageBox.class);
            assertSame(AppHost.mainWindow(), dialog.getOwner());
            assertEquals(title, dialog.getTitle());
            assertNull(find(PleaseWaitDialog.class));
            var text = ((TextArea) dialog.getScene().lookup(".text-area")).getText();
            assertTrue(text.contains(expected), title);
            assertFalse(text.contains("synthetic-value"));
            dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                    .map(Button.class::cast).filter(btn -> button.equals(btn.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }
    /** Fails on the final draft so both earlier versions must roll back together. */
    private static void sampleData(String scenario) throws Exception {
        var connection = Db.getDefaultConnectionInfo();
        var store = AppHost.store();
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(connection));
        if (scenario.equals("close")) {
            awaitFx(() -> find(MessageBox.class) != null, "Pending sample data");
            onFx(() -> {
                var dialog = find(MessageBox.class);
                assertEquals("Question", dialog.getTitle());
                // Queue closure before the confirmation continuation runs.
                Platform.runLater(AppHost.mainWindow()::close);
                dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                        .map(Button.class::cast).filter(btn -> "Yes".equals(btn.getText())).findFirst().orElseThrow().fire();
                return null;
            });
            onFx(() -> {
                assertFalse(AppHost.mainWindow().isShowing());
                assertNull(find(PleaseWaitDialog.class));
                assertNull(find(MessageBox.class));
                return null;
            });
            assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(connection));
            return;
        }
        boolean fail = scenario.equals("restart");
        boolean install = scenario.equals("required");
        if (fail) {
            store.execSql("""
                    create trigger RejectSample before insert on Trade
                    begin
                        select raise(abort, 'Password=synthetic-value');
                    end
                    """);
        }
        answer("Question", "\n1\n2\n", fail || install ? "Yes" : "No");
        if (install) {
            answer("Information", "Please restart", "Close");
            awaitFx(() -> !AppHost.mainWindow().isShowing(), "Workspace still open after sample installation");
            assertFalse(SampleData.isPending(connection));
            assertEquals(AppHost.commandContext().currentUser().id(),
                    store.stringResult("select CreatedBy from Trade where Code='DRAFT-SO-SAMPLE-001'"));
            return;
        }
        if (fail) {
            answer("Error", "sensitive details omitted", "Close");
            store.execSql("drop trigger RejectSample");
        }
        assertTrue(onFx(() -> AppHost.mainWindow().isShowing()));
        assertArrayEquals(new int[]{1, 2}, SampleData.getPendingVersions(connection));
        assertEquals(0, store.integerResult("select count(*) from CustomerCategory", -1));
    }

    //  ● Workspace
    /** Dispatches through the authenticated registry on the JavaFX thread. */
    private static Object execute(String name) throws Exception {
        return onFx(() -> AppHost.executeAsync(name)).toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Verifies window handover, navigation and user-specific access. */
    private static void workspace(boolean admin) throws Exception {
        awaitFx(() -> AppHost.contentHandler() != null || find(MessageBox.class) != null, "Workspace startup");
        onFx(() -> {
            var dialog = find(MessageBox.class);
            if (dialog != null) {
                assertEquals("Question", dialog.getTitle());
            }
            assertNull(AppHost.startupMainWindow());
            assertSame(AppHost.mainWindow(), Ui.mainWindow());
            assertTrue(AppHost.mainWindow().isShowing());
            var navigation = assertInstanceOf(CommandTreeViewForm.class,
                    AppHost.sideBarHandler().pager().getTabs().getFirst().getContent());
            var tree = (TreeView<?>) navigation.getCenter();
            var groups = tree.getRoot().getChildren().stream().map(node -> (CommandDef) node.getValue()).toList();
            assertEquals(List.of("General", "System", "Setup"), groups.stream().limit(3).map(CommandDef::name).toList());
            assertEquals("Logout", groups.getFirst().children().getFirst().name());
            assertEquals(4, groups.stream().filter(group -> group.name().equals("Views")).findFirst().orElseThrow()
                    .children().size());
            assertEquals(admin, groups.stream().flatMap(group -> group.children().stream())
                    .anyMatch(command -> command.name().equals("SysAppUsers")));
            assertTrue(AppHost.contentHandler().canUserReorderTabs());
            assertTrue(AppHost.contentHandler().isTabHeaderContextMenuVisible());
            assertEquals(admin, AppHost.canExecute("SysAppUsers"));
            assertEquals(admin, AppHost.canExecute("StringResources"));
            assertEquals(admin, AppHost.canExecute("ConnectionInfo"));
            assertEquals(admin, AppHost.toolBarCommands().stream().anyMatch(d -> d.name().equals("LogSql")));
            assertTrue(AppHost.canExecute("SalesOrder"));
            assertTrue(AppHost.canExecute("Dashboard"));
            assertTrue(AppHost.canExecute("ChangePassword"));
            return null;
        });
    }
    /** Exercises module ownership, tab reuse and independent filtered query sources. */
    private static void forms() throws Exception {
        var pager = AppHost.contentHandler();
        assertTrue(onFx(() -> pager.pager().getTabs().isEmpty()));
        var order = assertInstanceOf(SalesOrderForm.class, execute("SalesOrder"));
        onFx(() -> order.setup(order.context())).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertInstanceOf(DesktopSessionRegistry.class, order.dataFormContext().registryFinder());
        var module = order.module();
        assertSame(AppHost.commandContext(), module.userContext());
        for (var definition : DataRegistry.selectViews()) {
            String name = definition.name();
            execute(name);
            var view = onFx(() -> assertInstanceOf(SelectViewForm.class, pager.findAppForm(name)));
            onFx(() -> view.setup(view.context())).toCompletableFuture().get(10, TimeUnit.SECONDS);
            awaitFx(() -> view.lookup("#gridResults") instanceof TableView<?> grid
                    && !grid.getColumns().isEmpty(), name + " result columns");
            onFx(() -> {
                assertSame(AppHost.commandContext(), view.context().userContext());
                return null;
            });
            execute(name);
            assertSame(view, onFx(() -> pager.findAppForm(name)));
        }
        assertSame(order, execute("SalesOrder"));
        onFx(() -> {
            assertEquals(5, pager.pager().getTabs().size());
            assertTrue(order.isSelectedForm());
            assertTrue(order.closeForm());
            return null;
        });
        awaitFx(() -> module.itemTable() == null, "Order module release");
    }
    /** Checks the configured automatic opening and reuse after the dashboard data arrives. */
    private static void dashboard() throws Exception {
        var pager = AppHost.contentHandler();
        awaitFx(() -> pager.findAppForm("Dashboard") instanceof AppDashboardForm dashboard
                && dashboard.isSetupDone(), "Dashboard startup");
        var dashboard = onFx(() -> pager.findAppForm("Dashboard"));
        onFx(() -> dashboard.setup(dashboard.context())).toCompletableFuture().get(10, TimeUnit.SECONDS);
        execute("Dashboard");
        awaitFx(() -> dashboard.lookup("#tabDashboard") instanceof TabPane, "Dashboard tabs");
        onFx(() -> {
            assertSame(dashboard, pager.findAppForm("Dashboard"));
            assertEquals(1, pager.pager().getTabs().size());
            assertEquals(6, ((TabPane) dashboard.lookup("#tabDashboard")).getTabs().size());
            return null;
        });
    }

    //  ● Session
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
        if (scenario.equals("cancelAccount")) {
            awaitFx(() -> action(find(DbConnectionEditDialog.class)) != null, "Pending connection setup");
            StartupConnections.edit();
            submit(DbConnectionEditDialog.class, null);
            awaitFx(() -> find(FirstRunDialog.class) != null, "First account dialog");
            onFx(() -> {
                find(FirstRunDialog.class).close();
                return null;
            });
            awaitFx(() -> !Ui.mainWindow().isShowing(), "Cancelled first run still open");
            assertNull(AppHost.commandContext());
            assertFalse(new AppUserAccounts(Db.getDefaultConnectionInfo()).hasUsers());
            return;
        }
        if (scenario.equals("first")) {
            submit(FirstRunDialog.class, "sample-test-1!");
        } else if (scenario.equals("user")) {
            submit(LoginDialog.class, "sample-test-2!", "second");
            workspace(false);
            assertFalse(SampleData.isPending(Db.getDefaultConnectionInfo()));
            assertEquals(1, AppHost.store().integerResult("select count(*) from Trade where Code='DRAFT-SO-SAMPLE-001'", 0));
            forms();
            assertNull(onFx(() -> find(MessageBox.class)));
            return;
        } else if (scenario.equals("reject")) {
            for (int i = 0; i < 3; i++) {
                submit(LoginDialog.class, "incorrect");
            }
            submit(MessageBox.class, null);
            awaitFx(() -> !Ui.mainWindow().isShowing(), "Startup still open");
            assertNull(AppHost.commandContext());
            return;
        } else if (!development || scenario.equals("close") || scenario.equals("required") || scenario.equals("multiple")) {
            submit(LoginDialog.class, "incorrect");
            submit(LoginDialog.class, "sample-test-1!");
        }
        workspace(true);
        var context = AppHost.commandContext();
        assertEquals(development, Sys.debugMode());
        assertEquals(development ? "Tripous.MiniErp.Java.Development" : "Tripous.MiniErp.Java", SysConfig.appName());
        assertEquals(72, DesktopRegistry.forms().size());
        assertEquals(4, DataRegistry.selectViews().size());
        sampleData(scenario);
        assertTrue(AppHost.store().integerResult("select count(*) from SYS_LOG where LogSource='MiniErp'", 0) > 0);
        assertTrue(context.currentUser().isGod());
        assertEquals("tester", context.currentUser().userName());
        assertEquals(SystemSchema.DEFAULT_COMPANY_ID, context.companyId());
        assertEquals(development, DataRegistry.configProperties().containsName("UseUsers"));
        if (scenario.equals("first")) {
            forms();
            Config.setValue(AppSettings.OpenDashboardOnStartup, "true", ConfigScope.User, context);
        }
        if (scenario.equals("restart")) {
            dashboard();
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
        launch("cancelAccount", "");
        assertTrue(Files.exists(folder.resolve("mini-erp.db3")));
        StartupConnections.verify(folder, "mini-erp.db3");
        launch("first", "");
        launch("reject", "missing");
        launch("restart", "");
        if (Boolean.getBoolean("minierp.development")) {
            launch("multiple", "");
            launch("named", "tester");
        }
        launch("close", "");
        launch("required", "tester");
        launch("user", "");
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
