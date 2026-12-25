/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.TypeStore;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.data.SqlStore;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.DatabaseWorkbenchForm;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;
import tripous.desktop.fx.MessageBox;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises workbench integration with actual workspace tabs and dialog windows. */
public class DatabaseWorkbenchFormTest extends FxTest {
    private final List<DbConnectionInfo> saved = List.copyOf(Db.connections().list());
    private final DbConnectionInfo first = new DbConnectionInfo();
    private final DbConnectionInfo second = new DbConnectionInfo();
    private Stage stage;
    private DatabaseWorkbenchForm form;

    //  ● Fixture
    /** Supplies unique temporary connections without saving the application registry. */
    @BeforeEach
    void prepare(@TempDir Path directory) throws Exception {
        Db.connections().list().clear();
        for (var info : List.of(first, second)) {
            info.setName("Workbench" + UUID.randomUUID());
            info.setConnectionString("Database=" + directory.resolve(info.name() + ".db"));
        }
        stage = onFx(Stage::new);
    }
    /** Releases only the test window and registrations. */
    @AfterEach
    void cleanup() throws Exception {
        try {
            onFx(() -> {
                if (form != null && !form.isDisposed()) {
                    form.closeForm();
                }
                stage.close();
                return null;
            });
        } finally {
            DbSchemas.remove(first.name());
            DbSchemas.remove(second.name());
            Db.connections().list().clear();
            Db.connections().list().addAll(saved);
        }
    }
    /** Opens the workbench through type lookup without registering it from the test. */
    private Tab openTab() {
        var pager = new TabPane();
        stage.setScene(new Scene(pager, 1050, 600));
        var context = FormContext.create(DatabaseWorkbenchForm.class.getName(), FormDisplayMode.TabItem);
        assertSame(DatabaseWorkbenchForm.class, TypeStore.get(context.className()));
        form = (DatabaseWorkbenchForm) new AppFormPagerHandler(pager).showAppForm(context);
        stage.show();
        return pager.getTabs().getFirst();
    }
    /** Finds the native command by its accessible name. */
    private static Button button(BorderPane control, String caption) {
        return ((ToolBar) control.getTop()).getItems().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> caption.equals(btn.getAccessibleText())).findFirst().orElseThrow();
    }

    //  ● Initialization and interaction
    /** An empty registry clears a previous selection and reload sees later additions. */
    @Test
    void emptyRegistry() throws Exception {
        onFx(() -> {
            openTab();
            var explorer = form.connectionExplorer();
            assertNull(explorer.selectedConnection());
            assertNull(form.interactiveSql().connectionInfo());
            assertFalse(explorer.options().allowAddConnections());
            assertFalse(explorer.options().allowEditConnections());
            assertFalse(explorer.options().allowDeleteConnections());
            assertFalse(explorer.options().allowCreateDatabases());
            assertFalse(explorer.options().persistConnectionChanges());
            Db.connections().add(first);
            explorer.reload();
            assertSame(first, form.interactiveSql().connectionInfo());
            Db.connections().remove(first.name());
            explorer.reload();
            assertNull(form.interactiveSql().connectionInfo());
            return null;
        });
    }
    /** Selection, Interactive SQL and generated text reach the console before any execution. */
    @Test
    void explorerEvents() throws Exception {
        Db.connections().add(first);
        Db.connections().add(second);
        new SqlStore(first).execSql("create table Customers (Id integer primary key)");
        first.schema().load();
        onFx(() -> {
            var tab = openTab();
            var explorer = form.connectionExplorer();
            var console = form.interactiveSql();
            var split = (SplitPane) form.getCenter();
            assertEquals(Orientation.HORIZONTAL, split.getOrientation());
            assertEquals(List.of(explorer, console), split.getItems());
            assertEquals(320, explorer.getWidth(), 8);
            assertSame(first, explorer.selectedConnection());
            assertSame(first, console.connectionInfo());
            var tree = (TreeView<?>) explorer.getCenter();
            tree.getSelectionModel().selectLast();
            assertSame(second, console.connectionInfo());
            tree.getSelectionModel().selectFirst();
            console.setConnection(null);
            button(explorer, "Interactive SQL").fire();
            assertSame(first, console.connectionInfo());
            tree.getRoot().getChildren().getFirst().getChildren().getFirst().setExpanded(true);
            tree.getSelectionModel().select(2);
            console.setConnection(second);
            button(explorer, "Select Table Or View").fire();
            assertSame(first, console.connectionInfo());
            var editor = (BorderPane) ((SplitPane) console.getCenter()).getItems().getFirst();
            assertEquals("select * from Customers", ((TextArea) editor.getCenter()).getText());
            assertTrue(button(console, "Previous").isDisabled());
            button(console, "Close").fire();
            assertTrue(form.isDisposed());
            assertNull(tab.getTabPane());
            tree.getSelectionModel().selectLast();
            assertSame(first, console.connectionInfo());
            return null;
        });
    }

    //  ● Closing
    /** A pending callback keeps both the tab and the console open until the batch finishes. */
    @Test
    void busyTab() throws Exception {
        Db.connections().add(first);
        var started = new CompletableFuture<Void>();
        var confirm = new CompletableFuture<Boolean>();
        var closeAttempts = new ArrayList<Boolean>();
        var done = onFx(() -> {
            openTab();
            var console = form.interactiveSql();
            console.addLogMessageListener(message -> {
                if (message.startsWith("Statement ")) {
                    closeAttempts.add(form.closeForm());
                }
            });
            console.setConfirmExecStatementAsync(statement -> {
                started.complete(null);
                return confirm;
            });
            console.showSqlText("create table Customers (Id integer primary key); select * from Customers");
            return console.execute().toCompletableFuture();
        });
        started.get(10, TimeUnit.SECONDS);
        try {
            onFx(() -> {
                var tab = form.parentTabPage();
                assertFalse(form.canCloseForm());
                assertFalse(form.closeForm());
                button(form.interactiveSql(), "Close").fire();
                Event.fireEvent(tab, new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
                assertSame(form, tab.getContent());
                assertFalse(form.isDisposed());
                return null;
            });
        } finally {
            confirm.complete(true);
            done.get(10, TimeUnit.SECONDS);
        }
        onFx(() -> {
            assertEquals(List.of(false, false), closeAttempts);
            assertTrue(form.canCloseForm());
            Event.fireEvent(form.parentTabPage(), new Event(Tab.TAB_CLOSE_REQUEST_EVENT));
            assertTrue(form.isDisposed());
            return null;
        });
    }
    /** A native dialog close is vetoed through error reporting and works again afterwards. */
    @Test
    void busyDialog() throws Exception {
        Db.connections().add(first);
        var done = onFx(() -> {
            var context = FormContext.create(DatabaseWorkbenchForm.class.getName(), FormDisplayMode.Dialog)
                    .setParentControl(stage);
            form = (DatabaseWorkbenchForm) context.createForm();
            form.setup(context).toCompletableFuture().join();
            stage.show();
            form.interactiveSql().showSqlText("select * from MissingCustomers");
            return form.interactiveSql().execute().toCompletableFuture();
        });
        awaitFx(() -> Window.getWindows().stream().anyMatch(MessageBox.class::isInstance), "SQL error");
        onFx(() -> {
            var error = Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow();
            try {
                stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
                assertTrue(stage.isShowing());
                assertFalse(form.isDisposed());
            } finally {
                error.hide();
            }
            return null;
        });
        done.get(10, TimeUnit.SECONDS);
        onFx(() -> {
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            assertTrue(form.isDisposed());
            assertFalse(stage.isShowing());
            return null;
        });
    }
}
