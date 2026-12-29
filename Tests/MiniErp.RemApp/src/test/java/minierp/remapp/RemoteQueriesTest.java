/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeView;
import javafx.scene.layout.VBox;
import minierp.desktop.common.AppDashboardForm;
import minierp.desktop.common.MainWindow;
import minierp.desktop.common.SelectViewForm;
import minierp.remapp.apphost.AppHost;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import tripous.CommandDef;
import tripous.SysConfig;
import tripous.UserLevel;
import tripous.data.DataRegistry;
import tripous.data.DataRow;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.desktop.fx.*;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises session-specific query tabs through the remote desktop command tree. */
class RemoteQueriesTest extends StartupFixture {
    private RemoteStartupTest.StartupOperations operations;

    //  ● Navigation
    /** Checks the actual command groups, including the restricted purchase view. */
    private static void navigation(MainWindow main, boolean privileged) throws Exception {
        fx(() -> {
            var groups = ((TreeView<?>) main.getScene().lookup(".tree-view")).getRoot().getChildren();
            var general = groups.stream().filter(group -> ((CommandDef) group.getValue()).name().equals("General"))
                    .findFirst().orElseThrow();
            assertTrue(general.getChildren().stream().anyMatch(node -> ((CommandDef) node.getValue()).name().equals("Dashboard")));
            var views = groups.stream().filter(group -> ((CommandDef) group.getValue()).name().equals("Views"))
                    .findFirst().orElseThrow();
            assertEquals(privileged
                    ? List.of("SalesByCustomer", "SalesByMonth", "PurchasesBySupplier", "PurchasesByMonth")
                    : List.of("SalesByCustomer", "SalesByMonth", "PurchasesBySupplier"),
                    views.getChildren().stream().map(node -> ((CommandDef) node.getValue()).name()).toList());
            return null;
        });
    }
    /** Returns the content pager independently of the dashboard's own tabs. */
    private static TabPane pager(MainWindow main) {
        return (TabPane) main.getScene().lookup("#pagerContent");
    }
    /** Waits for the selected tab to finish its initial query. */
    private static AppForm loaded(MainWindow main, String name) throws Exception {
        return until(() -> {
            var tab = pager(main).getSelectionModel().getSelectedItem();
            return tab != null && tab.getContent() instanceof AppForm form && name.equals(form.formId())
                    && form.lookup("#btnRefresh") instanceof Button btn && !btn.isDisabled() ? form : null;
        });
    }
    /** Invokes the same command twice before the first result can arrive. */
    private static AppForm open(MainWindow main, String name) throws Exception {
        fx(() -> {
            select(main, name);
            select(main, name);
            return null;
        });
        return loaded(main, name);
    }
    /** Persists the startup choice in the logged-in user's settings. */
    private static void enableDashboard(MainWindow main) throws Exception {
        fx(() -> {
            select(main, "ApplicationSettings");
            return null;
        });
        var dialog = window(ConfigDialog.class);
        fx(() -> {
            var chOpen = dialog.getScene().getRoot().lookupAll(".check-box").stream()
                    .filter(node -> "Ui.OpenDashboardOnStartup".equals(node.getId()))
                    .map(CheckBox.class::cast).findFirst().orElseThrow();
            assertFalse(chOpen.isSelected());
            chOpen.fire();
            press(dialog, "OK");
            return null;
        });
        until(() -> !dialog.isShowing() && !main.getScene().lookup("#cboTheme").isDisabled() ? Boolean.TRUE : null);
    }

    //  ● Results
    /** Refreshes through the toolbar and optionally dismisses a rejected operation. */
    private void refresh(AppForm form, String command, String reject) throws Exception {
        operations.reject = reject;
        try {
            fx(() -> {
                ((Button) form.lookup(command)).fire();
                assertTrue(form.lookup("#btnRefresh").isDisabled());
                return null;
            });
            if (reject != null)
                click(window(MessageBox.class), "Close");
            until(() -> !form.lookup("#btnRefresh").isDisabled() ? Boolean.TRUE : null);
        } finally {
            operations.reject = null;
        }
    }
    /** Checks the six grids and the replacement of the empty totals after posting. */
    private void dashboard(MainWindow main) throws Exception {
        var form = assertInstanceOf(AppDashboardForm.class, open(main, "Dashboard"));
        assertEquals(1, operations.names.stream().filter("Dashboard.Load"::equals).count());
        var tabs = fx(() -> (TabPane) form.lookup("#tabDashboard"));
        var invoices = fx(() -> {
            assertEquals(6, tabs.getTabs().size());
            assertEquals("tester", form.context().userContext().currentUser().userName());
            tabs.getSelectionModel().select(3);
            return (TableView<?>) tabs.getSelectionModel().getSelectedItem().getContent();
        });
        assertTrue(fx(() -> invoices.getItems().isEmpty()));
        postInvoice(new SqlStore(Db.getDefaultConnectionInfo()));
        refresh(form, "#btnRefresh", "Dashboard.Load");
        assertSame(invoices, fx(() -> tabs.getSelectionModel().getSelectedItem().getContent()));
        refresh(form, "#btnRefresh", null);
        fx(() -> {
            assertEquals(3, tabs.getSelectionModel().getSelectedIndex());
            var grid = (TableView<?>) tabs.getSelectionModel().getSelectedItem().getContent();
            assertFalse(grid.isEditable());
            assertEquals(1, grid.getItems().size());
            assertEquals("SalesInvoice", ((DataRow) grid.getItems().getFirst()).get("DocumentType"));
            return null;
        });
    }
    /** Verifies independent tabs, real filter edits, error recovery and clearing. */
    private void views(MainWindow main) throws Exception {
        var form = assertInstanceOf(SelectViewForm.class, open(main, "SalesByMonth"));
        var grid = fx(() -> (TableView<?>) form.lookup("#gridResults"));
        var row = fx(() -> {
            assertFalse(grid.isEditable());
            var result = (DataRow) grid.getItems().getFirst();
            assertEquals("2026-04", result.get("YearMonth"));
            var panel = (VBox) form.lookup("#filters");
            var currency = (VBox) panel.getChildren().getFirst();
            ((TextField) currency.getChildren().get(1)).setText("USD");
            return result;
        });
        refresh(form, "#btnRefresh", "SelectView.Execute");
        assertSame(row, fx(() -> grid.getItems().getFirst()));
        refresh(form, "#btnRefresh", null);
        assertTrue(fx(() -> grid.getItems().isEmpty()));
        refresh(form, "#btnClearFilters", null);
        assertEquals(1, fx(() -> grid.getItems().size()));
        for (String name : List.of("SalesByCustomer", "PurchasesBySupplier", "PurchasesByMonth")) {
            var other = assertInstanceOf(SelectViewForm.class, open(main, name));
            fx(() -> {
                assertSame(form.context().userContext(), other.context().userContext());
                var source = (SelectViewForm.Source) other.context().tag();
                assertEquals(name, source.definition().name());
                assertEquals(source.definition().title(), other.context().title());
                var gridOther = (TableView<?>) other.lookup("#gridResults");
                assertEquals(name.equals("SalesByCustomer") ? 1 : 0, gridOther.getItems().size());
                return null;
            });
        }
        assertSame(form, open(main, "SalesByMonth"));
        assertEquals(5, fx(() -> pager(main).getTabs().size()));
        assertEquals(7, operations.names.stream().filter("SelectView.Execute"::equals).count());
    }

    //  ● Session
    /** Confirms that only the user who enabled the dashboard sees it on the next login. */
    private void sessions(App app, String password) throws Exception {
        var owner = start(app);
        login(window(LoginDialog.class), password, false);
        var main = ready(owner);
        navigation(main, true);
        assertTrue(fx(() -> pager(main).getTabs().isEmpty()));
        dashboard(main);
        views(main);
        enableDashboard(main);
        AppHost.createUser("regular", "Regular User", password).toCompletableFuture().get(10, TimeUnit.SECONDS);
        stop(app, owner);

        owner = start(app);
        var login = window(LoginDialog.class);
        fx(() -> {
            editor(login, "User Name").setText("regular");
            editor(login, "Password").setText(password);
            press(login, "OK");
            return null;
        });
        var regular = ready(owner);
        navigation(regular, false);
        assertTrue(fx(() -> pager(regular).getTabs().isEmpty()));
        stop(app, owner);

        owner = start(app);
        login(window(LoginDialog.class), password, true);
        var reopened = ready(owner);
        var dashboard = loaded(reopened, "Dashboard");
        assertInstanceOf(AppDashboardForm.class, dashboard);
        assertSame(dashboard, open(reopened, "Dashboard"));
        assertEquals(4, operations.names.stream().filter("Dashboard.Load"::equals).count());
        assertEquals(1, fx(() -> pager(reopened).getTabs().size()));
        stop(app, owner);
    }
    /** Runs with a private server and a temporarily restricted view. */
    @Test
    @Timeout(100)
    void workspace() throws Exception {
        var path = folder.resolve("test.p12");
        var previous = SSLContext.getDefault();
        SSLContext.setDefault(tls(path));
        SysConfig.setAppFolderPath(folder);
        Platform.startup(() -> Platform.setImplicitExit(false));
        String password = UUID.randomUUID().toString();
        var application = host(path);
        application.addPrimarySources(Set.of(RemoteStartupTest.StartupOperations.class));
        try (var server = application.run("--minierp.load-sample-data=true",
                "--minierp.connection-string=Data Source=" + folder.resolve("queries.db3"),
                "--minierp.bootstrap.user-name=tester", "--minierp.bootstrap.full-name=Test User",
                "--minierp.bootstrap.password=" + password)) {
            var root = URI.create("https://127.0.0.1:" + server.getEnvironment().getRequiredProperty("local.server.port") + "/");
            new RemoteConnectionSettings(root.toString()).save(root);
            operations = server.getBean(RemoteStartupTest.StartupOperations.class);
            var view = DataRegistry.selectViews().get("PurchasesByMonth");
            var level = view.securityLevel();
            try {
                view.setSecurityLevel(UserLevel.Admin);
                sessions(new App(), password);
            } finally {
                view.setSecurityLevel(level);
            }
        } finally {
            Platform.exit();
            SSLContext.setDefault(previous);
            SysConfig.setAppFolderPath(null);
        }
    }
}
