/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import minierp.desktop.common.MainWindow;
import minierp.remapp.apphost.AppHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.CommandDef;
import tripous.StartupStep;
import tripous.SysConfig;
import tripous.Texts;
import tripous.UserLevel;
import tripous.data.ConfigScope;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises role-specific navigation and data entry using the actual JavaFX workspace. */
class RemoteWorkspaceTest extends StartupFixture {
    //  ● Navigation
    /** Dispatches a command through the sidebar's Execute button. */
    @SuppressWarnings("unchecked")
    private static void select(MainWindow main, String name) {
        var tree = (TreeView<CommandDef>) main.getScene().lookup(".tree-view");
        var item = tree.getRoot().getChildren().stream().flatMap(group -> group.getChildren().stream())
                .filter(row -> name.equals(row.getValue().name())).findFirst().orElseThrow();
        item.getParent().setExpanded(true);
        tree.getSelectionModel().select(item);
        main.getScene().lookup("#pagerSideBar").lookupAll(".button").stream()
                .filter(node -> node instanceof Button button && button.getTooltip() != null
                        && "Execute".equals(button.getTooltip().getText()))
                .map(Button.class::cast).findFirst().orElseThrow().fire();
    }
    /** Checks the visible surfaces after the authenticated handoff. */
    private static void navigation(MainWindow main, String name, UserLevel level) throws Exception {
        fx(() -> {
            boolean admin = level != UserLevel.User;
            assertSame(main, Ui.mainWindow());
            assertEquals("Mini ERP Remote", main.getTitle());
            assertEquals("User: " + name, ((Label) main.getScene().lookup("#lblUser")).getText());
            assertEquals("User Role: " + level, ((Label) main.getScene().lookup("#lblUserRole")).getText());
            assertEquals("Language: el-GR", ((Label) main.getScene().lookup("#lblLanguage")).getText());
            var tree = (TreeView<?>) main.getScene().lookup(".tree-view");
            var groups = tree.getRoot().getChildren();
            assertEquals("General", ((CommandDef) groups.getFirst().getValue()).name());
            assertEquals("Logout", ((CommandDef) groups.getFirst().getChildren().getFirst().getValue()).name());
            var names = groups.stream().flatMap(group -> group.getChildren().stream())
                    .map(item -> ((CommandDef) item.getValue()).name()).toList();
            assertTrue(names.contains("Country"));
            assertTrue(names.contains("SalesOrder"));
            assertEquals(admin, names.contains("SysLog"));
            assertEquals(admin, names.contains("SysLang"));
            assertEquals(admin, names.contains("ConnectionInfo"));
            assertEquals(admin, names.contains("SysAppUsers"));
            assertTrue(names.contains("ChangePassword"));
            assertFalse(names.contains("StringResources"));
            assertTrue(names.contains("ApplicationSettings"));
            var bar = main.getScene().lookup("#pnlToolBar");
            assertEquals(admin, bar.lookupAll(".toggle-button").stream()
                    .anyMatch(node -> node.getUserData() instanceof CommandDef def && "LogSql".equals(def.name())));
            return null;
        });
    }
    /** Opens the same command twice before its remote source has loaded. */
    private static DataForm open(MainWindow main, String name) throws Exception {
        var pager = fx(() -> {
            select(main, name);
            select(main, name);
            return (TabPane) main.getScene().lookup("#pagerContent");
        });
        return until(() -> pager.getSelectionModel().getSelectedItem() instanceof Tab tab
                && tab.getContent() instanceof DataForm form && form.formDef().name().equals(name)
                && form.isInListState() ? form : null);
    }
    /** Checks local actions and the ordinary editors used for products and documents. */
    private static void generalCommands(MainWindow main) throws Exception {
        fx(() -> {
            var bar = (javafx.scene.control.ToolBar) main.getScene().lookup("#pnlToolBar");
            var buttons = bar.getItems().stream().filter(node -> node.getUserData() instanceof CommandDef).toList();
            var about = buttons.get(buttons.size() - 2);
            assertEquals("About", ((CommandDef) about.getUserData()).name());
            assertEquals("Logout", ((CommandDef) buttons.getLast().getUserData()).name());
            ((Button) about).fire();
            return null;
        });
        click(window(TripousAboutDialog.class), "Κλείσιμο");
        assertInstanceOf(RemoteDataForm.class, open(main, "Product"));
        assertInstanceOf(RemoteDataForm.class, open(main, "SalesOrder"));
        assertInstanceOf(SysLanguagesForm.class, open(main, "SysLang"));
        var log = open(main, "SysLog");
        assertTrue(fx(() -> log.formDef().isReadOnly()));
    }
    /** Checks both optional administrative operations. */
    private static void diagnostics(MainWindow main) throws Exception {
        fx(() -> {
            select(main, "ConnectionInfo");
            return null;
        });
        var info = until(() -> Window.getWindows().stream().filter(DbConnectionEditDialog.class::isInstance)
                .map(DbConnectionEditDialog.class::cast).findFirst().orElse(null));
        click(info, "Κλείσιμο");
        for (boolean enabled : new boolean[] {true, false}) {
            fx(() -> {
                main.getScene().lookup("#pnlToolBar").lookupAll(".toggle-button").stream()
                        .filter(node -> node.getUserData() instanceof CommandDef def && "LogSql".equals(def.name()))
                        .map(ToggleButton.class::cast).findFirst().orElseThrow().fire();
                return null;
            });
            until(() -> AppHost.api().includeSqlLog() == enabled ? Boolean.TRUE : null);
        }
    }

    //  ● Data entry
    /** Waits for the remote operation outside JavaFX. */
    private static void execute(DataForm form, DataFormAction action) throws Exception {
        fx(() -> form.execute(action)).toCompletableFuture().get(10, TimeUnit.SECONDS);
    }
    /** Creates, reopens, changes and deletes one test country via the form actions. */
    private static void countries(MainWindow main, SqlStore store, UserLevel level) throws Exception {
        var form = assertInstanceOf(RemoteDataForm.class, open(main, "Country"));
        var reference = fx(() -> {
            var context = form.dataFormContext();
            assertSame(AppHost.api(), context.tag());
            assertEquals(level, context.userContext().currentUser().userLevel());
            var registry = assertInstanceOf(DesktopSessionRegistry.class, context.registryFinder());
            assertEquals(level == UserLevel.User ? 68 : 72, registry.forms().size());
            assertSame(registry.findModule("country"), form.moduleDef());
            assertEquals(ItemStructureFactBoxControl.class.getName(),
                    form.moduleDef().factBoxes().get("Structure").desktopControlClassName());
            assertInstanceOf(RemoteFormDataModule.class, context.dataSource());
            return context.referenceDataSourceFactory().apply("Currency");
        });
        assertInstanceOf(RemoteFormDataModule.class, reference.toCompletableFuture().get(10, TimeUnit.SECONDS));
        open(main, "Warehouse");
        assertSame(form, open(main, "Country"));
        assertEquals(2, fx(() -> ((TabPane) main.getScene().lookup("#pagerContent")).getTabs().size()));
        execute(form, DataFormAction.Insert);
        fx(() -> {
            form.currentRow().set("Code", "TEST");
            form.currentRow().set("Iso2", "XX");
            form.currentRow().set("Name", "Original");
            return null;
        });
        execute(form, DataFormAction.Save);
        execute(form, DataFormAction.List);
        assertEquals("TEST", fx(() -> form.listCurrentRow().get("Code")));
        execute(form, DataFormAction.Edit);
        fx(() -> {
            assertEquals("Original", form.currentRow().get("Name"));
            form.currentRow().set("Name", "Updated");
            return null;
        });
        execute(form, DataFormAction.Save);
        assertEquals("Updated", store.stringResult("select Name from Country where Code='TEST'"));
        execute(form, DataFormAction.List);
        var deletion = fx(() -> form.execute(DataFormAction.Delete));
        click(window(MessageBox.class), "Yes");
        deletion.toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(0, store.integerResult("select count(*) from Country where Code='TEST'", -1));
    }

    //  ● Settings
    /** Waits for the saved preference and the applied stylesheet to agree. */
    @SuppressWarnings("unchecked")
    private static ComboBox<String> theme(MainWindow main, String name) throws Exception {
        return until(() -> main.getScene().lookup("#cboTheme") instanceof ComboBox<?> cboTheme
                && name.equals(cboTheme.getValue()) && !cboTheme.isDisabled()
                && main.getScene().getStylesheets().getFirst().endsWith("/" + name.toLowerCase(java.util.Locale.ROOT) + ".css")
                ? (ComboBox<String>) cboTheme : null);
    }
    /** Opens the session's configuration dialog through its command. */
    private static ConfigDialog settings(MainWindow main) throws Exception {
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        return window(ConfigDialog.class);
    }
    /** Finds the user theme editor by its literal setting name. */
    @SuppressWarnings("unchecked")
    private static ComboBox<String> themeEditor(ConfigDialog dialog) throws Exception {
        return until(() -> (ComboBox<String>) dialog.getScene().getRoot().lookupAll(".combo-box").stream()
                .filter(node -> Ui.THEME.equals(node.getId())).findFirst().orElse(null));
    }
    /** Checks the other user preference and the server-authorized scopes. */
    private static CheckBox dashboard(ConfigDialog dialog, boolean admin) {
        var root = dialog.getScene().getRoot();
        var cboScope = root.lookupAll(".combo-box").stream().filter(node -> node instanceof ComboBox<?> combo
                && combo.getValue() == ConfigScope.User).map(ComboBox.class::cast).findFirst().orElseThrow();
        assertEquals(admin, cboScope.getItems().contains(ConfigScope.System));
        return root.lookupAll(".check-box").stream().filter(node -> "Ui.OpenDashboardOnStartup".equals(node.getId()))
                .map(CheckBox.class::cast).findFirst().orElseThrow();
    }
    /** Changes the next endpoint independently of the active session. */
    private static void nextServer(ConfigDialog dialog, URI address) throws Exception {
        click(dialog, "Web API Address");
        var prompt = window(InputBox.class);
        fx(() -> {
            ((TextField) prompt.getScene().lookup(".text-field")).setText(address.toString());
            press(prompt, "OK");
            return null;
        });
        click(window(MessageBox.class), "Close");
        assertEquals(address, new RemoteConnectionSettings(address.toString()).load());
        assertSame(dialog, window(ConfigDialog.class));
    }
    /** Checks persistence, rejection and a successful write followed by a failed refresh. */
    private static void preferences(MainWindow main, URI root, RemoteStartupTest.StartupOperations operations)
            throws Exception {
        var cboTheme = theme(main, "Dark");
        fx(() -> {
            cboTheme.setValue("Forest");
            assertTrue(cboTheme.isDisabled());
            return null;
        });
        theme(main, "Forest");
        fx(() -> {
            cboTheme.setValue("Unknown");
            return null;
        });
        click(window(MessageBox.class), "Close");
        theme(main, "Forest");
        var dialog = settings(main);
        var cboEdit = themeEditor(dialog);
        fx(() -> {
            assertEquals("Forest", cboEdit.getValue());
            cboEdit.setValue("Invalid");
            press(dialog, "OK");
            return null;
        });
        until(() -> dialog.getScene().getRoot().lookupAll(".label").stream()
                .anyMatch(node -> node instanceof Label label && "Invalid theme.".equals(label.getText()))
                ? Boolean.TRUE : null);
        nextServer(dialog, root.resolve("next/"));
        fx(() -> {
            assertEquals("Forest", cboTheme.getValue());
            var chDashboard = dashboard(dialog, true);
            assertFalse(chDashboard.isSelected());
            chDashboard.setSelected(true);
            cboEdit.setValue("Coffee");
            press(dialog, "OK");
            return null;
        });
        theme(main, "Coffee");
        var reopened = settings(main);
        nextServer(reopened, root);
        var cboSaved = themeEditor(reopened);
        operations.reject = "Settings.Load";
        try {
            fx(() -> {
                assertEquals("Coffee", cboSaved.getValue());
                assertTrue(dashboard(reopened, true).isSelected());
                cboSaved.setValue("Forest");
                press(reopened, "OK");
                return null;
            });
            var notice = window(MessageBox.class);
            assertFalse(fx(reopened::isShowing));
            assertTrue(fx(() -> ((TextArea) notice.getScene().lookup(".text-area")).getText().contains("Settings saved")));
            click(notice, "Close");
        } finally {
            operations.reject = null;
        }
        theme(main, "Coffee");
        var saved = settings(main);
        var cboReloaded = themeEditor(saved);
        assertEquals("Forest", fx(cboReloaded::getValue));
        click(saved, "Άκυρο");
        until(() -> !saved.isShowing() ? Boolean.TRUE : null);
    }

    //  ● Exit
    /** Exercises both close paths while only the focused editor knows about the change. */
    private static void declineExit(MainWindow main, DataForm form, TextField edt) throws Exception {
        fx(() -> {
            edt.requestFocus();
            return null;
        });
        until(() -> edt.isFocused() ? Boolean.TRUE : null);
        for (String draft : new String[] {"invalid", "987"}) {
            fx(() -> {
                edt.setText(draft);
                assertFalse(form.dataFormContext().dataSource().hasChanges());
                if (draft.equals("invalid"))
                    select(main, "Logout");
                main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
                return null;
            });
            var question = window(MessageBox.class);
            assertEquals(1, fx(() -> Window.getWindows().stream().filter(MessageBox.class::isInstance).count()));
            click(question, "No");
            until(() -> edt.isFocused() ? Boolean.TRUE : null);
            assertEquals(draft, fx(edt::getText));
            assertFalse(fx(() -> form.dataFormContext().dataSource().hasChanges()));
            assertFalse(fx(() -> main.getScene().getRoot().isDisabled()));
        }
    }
    /** Checks a product field and a detail cell, then leaves multiple dirty tabs for one confirmation. */
    private static void pendingChanges(MainWindow main) throws Exception {
        var product = open(main, "Product");
        execute(product, DataFormAction.Edit);
        var edtWeight = fx(() -> (TextField) product.itemPage().itemBinder().fieldBindings().stream()
                .filter(binding -> binding.fieldName().equals("Weight")).findFirst().orElseThrow().control());
        String original = fx(edtWeight::getText);
        declineExit(main, product, edtWeight);
        fx(() -> {
            edtWeight.setText(original);
            return null;
        });
        var order = open(main, "SalesOrder");
        execute(order, DataFormAction.Edit);
        var grid = fx(() -> order.itemPage().getDetailInfo("TradeLine").grid());
        fx(() -> {
            grid.applyCss();
            grid.layout();
            var column = grid.getColumns().stream().filter(col -> "Quantity".equals(col.getId()))
                    .findFirst().orElseThrow();
            grid.scrollToColumn(column);
            grid.getSelectionModel().clearAndSelect(0, column);
            grid.edit(0, column);
            return null;
        });
        var edtQuantity = until(() -> grid.lookupAll(".table-cell").stream()
                .filter(node -> node instanceof TableCell<?, ?> cell && cell.isEditing())
                .map(node -> (TextField) node.lookup(".text-field")).findFirst().orElse(null));
        declineExit(main, order, edtQuantity);
        fx(() -> {
            assertNotNull(grid.getEditingCell());
            grid.edit(-1, null);
            product.currentRow().set("Weight", java.math.BigDecimal.TEN);
            return null;
        });
        var country = open(main, "Country");
        execute(country, DataFormAction.Insert);
        open(main, "SysLog");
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
    private static void passwordDialog(String current, String replacement, String expected) throws Exception {
        var prompt = window(ChangePasswordDialog.class);
        fx(() -> {
            if (current != null)
                editor(prompt, Texts.L("Current Password")).setText(current);
            editor(prompt, Texts.L("New Password")).setText(replacement);
            editor(prompt, Texts.L("Confirm Password")).setText(replacement);
            press(prompt, "OK");
            return null;
        });
        var result = window(MessageBox.class);
        fx(() -> {
            var text = ((TextArea) result.getScene().lookup(".text-area")).getText();
            assertFalse(text.contains(replacement));
            if (current != null)
                assertFalse(text.contains(current));
            assertEquals(expected, text);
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
    /** Selects a remote profile and invokes the reset command on its item page. */
    private static void reset(RemoteAppUsersForm users, String name, String password, String expected) throws Exception {
        var row = until(() -> users.canExecute(DataFormAction.Home)
                ? users.dataFormContext().dataSource().listTable().findRow("UserName", name) : null);
        fx(() -> {
            users.dataFormContext().dataSource().listTable().setCurrentRow(row);
            return users.execute(DataFormAction.Edit);
        }).toCompletableFuture().get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals(name, users.currentRow().get("UserName"));
            home(users, Texts.L("Change Password"));
            return null;
        });
        passwordDialog(null, password, expected);
    }
    /** Creates a standard user via the shared profile tab and checks revocation after reset. */
    private static void createAndReset(MainWindow main, WebApiClient probe, String password) throws Exception {
        var users = assertInstanceOf(RemoteAppUsersForm.class, open(main, "SysAppUsers"));
        fx(() -> {
            assertNull(users.module());
            assertFalse(users.canExecute(DataFormAction.Insert));
            assertFalse(users.canExecute(DataFormAction.Delete));
            home(users, Texts.L("Create User"));
            return null;
        });
        String original = UUID.randomUUID().toString();
        var create = window(FirstRunDialog.class);
        fx(() -> {
            editor(create, Texts.L("Full Name")).setText("Regular User");
            editor(create, Texts.L("User Name")).setText("regular");
            editor(create, Texts.L("Password")).setText(original);
            editor(create, Texts.L("Confirm Password")).setText(original);
            press(create, "OK");
            return null;
        });
        until(() -> users.canExecute(DataFormAction.Home)
                ? users.dataFormContext().dataSource().listTable().findRow("UserName", "regular") : null);
        assertTrue(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
        reset(users, "regular", password, Texts.L("Password changed."));
        assertRevoked(probe);
        assertFalse(probe.signInAsync("regular", original).toCompletableFuture().get(10, TimeUnit.SECONDS));
    }
    /** Invokes the personal password command independently of the current data tab. */
    private static void personalPassword(MainWindow main, String current, String replacement, String expected)
            throws Exception {
        fx(() -> {
            select(main, "ChangePassword");
            return null;
        });
        passwordDialog(current, replacement, expected);
    }
    /** Rejected changes retain both sessions and a successful change retains only the caller. */
    private static void changePassword(MainWindow main, WebApiClient probe, String password, String replacement,
                                       RemoteStartupTest.StartupOperations operations) throws Exception {
        assertTrue(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
        operations.reject = "AppUser.ChangePassword";
        try {
            personalPassword(main, password, replacement, "The account operation could not reach the API.");
        } finally {
            operations.reject = null;
        }
        personalPassword(main, password.trim(), replacement, "The current password is incorrect.");
        assertEquals(StartupStep.Ready,
                probe.getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        personalPassword(main, password, replacement, Texts.L("Password changed."));
        assertRevoked(probe);
        assertEquals(StartupStep.Ready,
                fx(AppHost::api).getStartupInfo(true).toCompletableFuture().get(10, TimeUnit.SECONDS).step());
        assertFalse(probe.signInAsync("regular", password).toCompletableFuture().get(10, TimeUnit.SECONDS));
    }

    //  ● Sessions
    /** Exercises each role against a private HTTPS service and temporary SQLite installation. */
    @Test
    @Timeout(120)
    void workspace() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        String password = UUID.randomUUID().toString();
        var application = host(path);
        application.addPrimarySources(Set.of(RemoteStartupTest.SessionFilter.class, RemoteStartupTest.StartupOperations.class));
        String resetPassword = " " + UUID.randomUUID() + " ";
        String replacement = UUID.randomUUID().toString();
        try (var http = HttpClient.newHttpClient();
             var server = application.run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("workspace.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password)) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/");
            new RemoteConnectionSettings(root.toString()).save(root);
            var app = new App();
            var probe = new WebApiClient(http, root);
            var store = new SqlStore(Db.getDefaultConnectionInfo());
            var operations = server.getBean(RemoteStartupTest.StartupOperations.class);
            var logouts = server.getBean(RemoteStartupTest.SessionFilter.class).logouts;
            int expected = 0;
            for (var level : new UserLevel[] {UserLevel.God, UserLevel.User, UserLevel.Admin}) {
                if (level == UserLevel.Admin)
                    store.execSql("update " + DbConfig.sysAppUserTableName() + " set UserLevelId=4 where UserName='regular'");
                String name = level == UserLevel.God ? "tester" : "regular";
                var owner = start(app);
                var dialog = window(LoginDialog.class);
                fx(() -> {
                    editor(dialog, "User Name").setText(name);
                    editor(dialog, "Password").setText(switch (level) {
                        case God -> password;
                        case User -> resetPassword;
                        default -> replacement;
                    });
                    var cboLanguage = (ComboBox<?>) dialog.getScene().lookup(".combo-box");
                    cboLanguage.getSelectionModel().select(cboLanguage.getItems().indexOf("el-GR"));
                    press(dialog, "OK");
                    return null;
                });
                var main = ready(owner);
                navigation(main, name, level);
                if (level == UserLevel.God) {
                    preferences(main, root, operations);
                } else if (level == UserLevel.User) {
                    var preferences = settings(main);
                    var cboEdit = themeEditor(preferences);
                    fx(() -> {
                        assertFalse(dashboard(preferences, false).isSelected());
                        cboEdit.setValue("Light");
                        press(preferences, "Άκυρο");
                        return null;
                    });
                    var cboTheme = theme(main, "Dark");
                    fx(() -> {
                        cboTheme.setValue("Slate");
                        return null;
                    });
                    theme(main, "Slate");
                } else {
                    theme(main, "Slate");
                }
                countries(main, store, level);
                if (level == UserLevel.God) {
                    createAndReset(main, probe, resetPassword);
                    generalCommands(main);
                    pendingChanges(main);
                } else if (level == UserLevel.User) {
                    changePassword(main, probe, resetPassword, replacement, operations);
                } else {
                    diagnostics(main);
                    var users = assertInstanceOf(RemoteAppUsersForm.class, open(main, "SysAppUsers"));
                    reset(users, "tester", UUID.randomUUID().toString(),
                            "Only a God user can reset a God account's password.");
                }
                assertEquals(expected, logouts.get());
                fx(() -> {
                    if (level == UserLevel.Admin) {
                        main.close();
                    } else {
                        select(main, "Logout");
                        main.fireEvent(new WindowEvent(main, WindowEvent.WINDOW_CLOSE_REQUEST));
                    }
                    return null;
                });
                if (level == UserLevel.God)
                    click(window(MessageBox.class), "Yes");
                until(() -> !main.isShowing() ? Boolean.TRUE : null);
                stop(app, owner);
                assertEquals(++expected, logouts.get());
                assertEquals(0, store.integerResult("select count(*) from AppUserSession where RevokedAt is null", -1));
            }
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
