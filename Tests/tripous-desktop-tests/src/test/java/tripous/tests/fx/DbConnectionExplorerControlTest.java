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
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbSchemas;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.DbConnectionExplorerControl;
import tripous.desktop.fx.DbConnectionExplorerEventArgs;
import tripous.desktop.fx.DbConnectionExplorerOptions;
import tripous.desktop.fx.DbConnectionExplorerSqlTextEventArgs;
import tripous.desktop.fx.JavaFxAssets;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.TreeNode;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the explorer through its JavaFX controls and public subscriptions. */
public class DbConnectionExplorerControlTest extends FxTest {
    private final DbConnectionInfo first = connection();
    private final DbConnectionInfo second = connection();

    //  ● Fixture
    /** Gives each temporary connection an independent registry key. */
    private static DbConnectionInfo connection() {
        var info = new DbConnectionInfo();
        info.setName("Explorer" + UUID.randomUUID());
        return info;
    }
    /** Returns the native tree from its host. */
    @SuppressWarnings("unchecked")
    private static TreeView<Object> tree(DbConnectionExplorerControl control) {
        return (TreeView<Object>) control.getCenter();
    }
    /** Finds the requested action by its accessible caption. */
    private static Button button(DbConnectionExplorerControl control, String caption) {
        return ((ToolBar) control.getTop()).getItems().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> caption.equals(btn.getAccessibleText())).findFirst().orElseThrow();
    }
    /** Sends an expansion shortcut to the selected node. */
    private static void press(TreeView<?> tree, KeyCode key) {
        tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, true, false, false));
    }
    /** Returns the captions of the next tree level. */
    private static List<String> captions(TreeItem<?> parent) {
        return parent.getChildren().stream().map(child -> ((TreeNode<?>) child).caption()).toList();
    }
    /** Removes only schemas registered by this test. */
    @AfterEach
    void cleanup() {
        DbSchemas.remove(first.name());
        DbSchemas.remove(second.name());
    }

    //  ● Options and events
    /** Changes visibility on a live toolbar and detaches the previous options. */
    @Test
    void options() throws Exception {
        onFx(() -> {
            var control = new DbConnectionExplorerControl();
            var stage = new Stage();
            try {
                stage.setScene(new Scene(control, 650, 400));
                stage.show();
                var options = control.options();
                assertTrue(options.showToolBar());
                assertFalse(options.allowAddConnections() || options.allowEditConnections()
                        || options.allowDeleteConnections() || options.allowCreateDatabases()
                        || options.persistConnectionChanges());
                assertTrue(button(control, "Interactive SQL").isDisabled());
                assertTrue(button(control, "Expand All Connected").isDisabled());
                var btnInsert = button(control, "New Connection");
                assertFalse(btnInsert.isVisible());
                assertFalse(btnInsert.isManaged());
                options.setAllowAddConnections(true).setAllowEditConnections(true);
                assertTrue(btnInsert.isVisible() && btnInsert.isManaged());
                assertTrue(button(control, "Edit Connection").isVisible());
                assertFalse(button(control, "Delete Connection").isVisible());
                options.setShowToolBar(false);
                assertFalse(control.getTop().isVisible() || control.getTop().isManaged());
                control.setOptions(new DbConnectionExplorerOptions().setAllowDeleteConnections(true));
                options.setShowToolBar(true).setShowToolBar(false);
                assertTrue(control.getTop().isVisible() && control.getTop().isManaged());
                assertTrue(button(control, "Delete Connection").isVisible());
                control.setOptions(null);
                assertFalse(button(control, "Delete Connection").isVisible());
            } finally {
                stage.close();
            }
            return null;
        });
    }
    /** Reload delivers one final selection, including null when the list becomes empty. */
    @Test
    void selection() throws Exception {
        onFx(() -> {
            var control = new DbConnectionExplorerControl();
            var tree = tree(control);
            var events = new ArrayList<DbConnectionInfo>();
            Consumer<DbConnectionExplorerEventArgs> listener = args -> events.add(args.connectionInfo());
            control.addConnectionSelectedListener(listener);
            var list = FXCollections.observableArrayList(first, second);
            control.setConnections(list);
            assertSame(list, control.connections());
            assertEquals(List.of(first), events);
            assertEquals(List.of(first.name(), second.name()), captions(tree.getRoot()));
            assertFalse(tree.isShowRoot());
            assertFalse(first.schema().isLoaded());
            assertNotNull(tree.getContextMenu());
            tree.getSelectionModel().select(1);
            assertSame(second, control.selectedConnection());
            list.remove(first);
            control.reload();
            assertEquals(List.of(first, second, second), events);
            list.clear();
            control.reload();
            assertEquals(4, events.size());
            assertNull(events.getLast());
            assertNull(control.selectedConnection());
            assertNull(tree.getContextMenu());
            control.removeConnectionSelectedListener(listener);
            control.setConnections(List.of(first));
            assertEquals(4, events.size());
            control.setConnections(null);
            assertTrue(control.connections().isEmpty());
            return null;
        });
    }
    /** A duplicate or conflicting name cannot select another connection's cached schema. */
    @Test
    void conflictingRegistration() throws Exception {
        onFx(() -> {
            var control = new DbConnectionExplorerControl();
            control.setConnections(List.of(first));
            var duplicate = connection();
            duplicate.setName(first.name().toUpperCase(Locale.ROOT));
            assertThrows(IllegalArgumentException.class, () -> control.setConnections(List.of(first, duplicate)));
            assertThrows(IllegalArgumentException.class, () -> control.setConnections(List.of(duplicate)));
            assertSame(first, control.selectedConnection());
            assertSame(first, DbSchemas.get(first.name()).connectionInfo());
            assertEquals(List.of(first), control.connections());
            return null;
        });
    }
    /** The SQL text event retains its originating connection and exact text. */
    @Test
    void sqlTextEvent() {
        var args = new DbConnectionExplorerSqlTextEventArgs(first, "select 1");
        assertSame(first, args.connectionInfo());
        assertEquals("select 1", args.sqlText());
    }

    //  ● Connection management
    /** Runs an explorer action on the application thread. */
    private static void fire(DbConnectionExplorerControl control, String caption) throws Exception {
        onFx(() -> {
            var btn = button(control, caption);
            assertFalse(btn.isDisabled(), caption);
            btn.fire();
            return null;
        });
    }
    /** Waits until a connection command has finished, including any provider work. */
    private static void ready(DbConnectionExplorerControl control) throws Exception {
        awaitFx(() -> !button(control, "New Connection").isDisabled(), "Connection command");
    }
    /** Locates a visible application dialog by type. */
    private static Window window(Class<? extends Window> type) {
        return Window.getWindows().stream().filter(type::isInstance).findFirst().orElse(null);
    }
    /** Chooses a button in the current dialog. */
    private static void choose(Window dialog, String text) {
        dialog.getScene().getRoot().lookupAll(".button").stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(btn -> text.equals(btn.getText())).findFirst().orElseThrow().fire();
    }
    /** Responds to a confirmation or dismisses a validation error. */
    private static void answer(String text) throws Exception {
        awaitFx(() -> window(MessageBox.class) != null, "Message box");
        onFx(() -> {
            choose(window(MessageBox.class), text);
            return null;
        });
    }
    /** Changes a draft in the actual connection editor. */
    private static void submit(String name, Path file, boolean accept) throws Exception {
        awaitFx(() -> window(DbConnectionEditDialog.class) != null
                && window(DbConnectionEditDialog.class).getScene().lookup("#lblMessage") != null, "Editor");
        onFx(() -> {
            var dialog = window(DbConnectionEditDialog.class);
            var edtName = dialog.getScene().getRoot().lookupAll(".label").stream().filter(Label.class::isInstance)
                    .map(Label.class::cast).filter(lbl -> "Name".equals(lbl.getText())).map(Label::getLabelFor)
                    .map(TextField.class::cast).findFirst().orElseThrow();
            edtName.setText(name);
            if (file != null) {
                ((TextField) dialog.getScene().lookup("#Database")).setText(file.toString());
            }
            choose(dialog, accept ? "OK" : "Cancel");
            return null;
        });
    }
    /** Creates an explorer with all three definition commands visible. */
    private static DbConnectionExplorerControl editable(List<DbConnectionInfo> list) throws Exception {
        return onFx(() -> {
            var control = new DbConnectionExplorerControl();
            control.setOptions(new DbConnectionExplorerOptions().setAllowAddConnections(true)
                    .setAllowEditConnections(true).setAllowDeleteConnections(true));
            control.setConnections(list);
            return control;
        });
    }
    /** Cancellation and name conflicts preserve the selected table and its loaded metadata. */
    @Test
    void editAndRename(@TempDir Path directory) throws Exception {
        var file = directory.resolve("original.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = db.createStatement()) {
            statement.execute("create table Customers (Id integer primary key)");
        }
        first.setConnectionString("Database=" + file);
        var original = first.name();
        var schema = first.schema();
        schema.load();
        var control = editable(List.of(first, second));
        var selected = onFx(() -> {
            var tree = tree(control);
            var table = tree.getRoot().getChildren().getFirst().getChildren().getFirst().getChildren().getFirst();
            tree.getSelectionModel().select(table);
            return table;
        });
        fire(control, "Edit Connection");
        submit("Cancelled", null, false);
        ready(control);
        fire(control, "Delete Connection");
        answer("No");
        ready(control);
        fire(control, "Edit Connection");
        submit(second.name().toUpperCase(Locale.ROOT), null, true);
        answer("Close");
        ready(control);
        assertSame(selected, onFx(() -> tree(control).getSelectionModel().getSelectedItem()));
        assertSame(schema, first.schema());
        assertTrue(schema.isLoaded());
        assertEquals(original, first.name());
        var other = second.schema();
        String renamed = original + "New";
        fire(control, "Edit Connection");
        submit(renamed, null, true);
        ready(control);
        assertFalse(schema.isLoaded());
        assertNull(DbSchemas.find(original));
        assertEquals(renamed, first.name());
        assertSame(first, DbSchemas.get(renamed).connectionInfo());
        assertSame(other, DbSchemas.get(second.name()));
        assertSame(first, onFx(control::selectedConnection));
        assertEquals(List.of(renamed, second.name()), onFx(() -> captions(tree(control).getRoot())));
        var reuse = connection();
        reuse.setName(original);
        try {
            assertSame(reuse, reuse.schema().connectionInfo());
        } finally {
            DbSchemas.remove(original);
        }
    }
    /** An undisplayed schema reserves its name for both insertion and editing. */
    @Test
    void reservedName(@TempDir Path directory) throws Exception {
        var registered = second.schema();
        var control = editable(List.of(first));
        var file = directory.resolve("reserved.db");
        for (String action : List.of("New Connection", "Edit Connection")) {
            fire(control, action);
            submit(second.name().toUpperCase(Locale.ROOT), file, true);
            answer("Close");
            ready(control);
            assertSame(registered, DbSchemas.get(second.name()));
            assertSame(first, onFx(control::selectedConnection));
            assertEquals(List.of(first), onFx(() -> List.copyOf(control.connections())));
        }
        assertFalse(Files.exists(file));
    }
    /** A replacement list must not receive the previous connection's pending deletion. */
    @Test
    void staleDelete() throws Exception {
        var control = editable(List.of(first));
        var original = first.schema();
        fire(control, "Delete Connection");
        awaitFx(() -> window(MessageBox.class) != null, "Confirmation");
        onFx(() -> {
            control.setConnections(List.of(first, second));
            return null;
        });
        answer("Yes");
        ready(control);
        assertSame(original, DbSchemas.get(first.name()));
        assertSame(first, onFx(control::selectedConnection));
        assertEquals(List.of(first, second), onFx(() -> List.copyOf(control.connections())));
    }
    /** A later schema registration must survive deletion of the displayed connection. */
    @Test
    void replacedSchema() throws Exception {
        var control = editable(List.of(first, second));
        DbSchemas.remove(first.name());
        var replacement = connection();
        replacement.setName(first.name());
        var registered = replacement.schema();
        fire(control, "Delete Connection");
        answer("Yes");
        ready(control);
        assertSame(registered, DbSchemas.get(first.name()));
        assertNull(onFx(control::selectedConnection));
        assertEquals(List.of(second), onFx(() -> List.copyOf(control.connections())));
        assertTrue(onFx(() -> button(control, "Edit Connection").isDisabled()));
    }
    /** Persists the application list, creates SQLite only on acceptance and deletes only the definition. */
    @Test
    void persistenceAndCreation(@TempDir Path directory) throws Exception {
        var previous = SysConfig.appFolderPath();
        var list = Db.connections().list();
        var saved = List.copyOf(list);
        var file = directory.resolve("created.db");
        var json = directory.resolve(DbConfig.connectionsFileName());
        var disk = new DbConnections();
        try {
            list.clear();
            SysConfig.setAppFolderPath(directory);
            var control = editable(list);
            onFx(() -> control.options().setPersistConnectionChanges(true).setAllowCreateDatabases(true));
            fire(control, "New Connection");
            submit(first.name(), file, true);
            answer("No");
            ready(control);
            assertFalse(Files.exists(file));
            disk.load(json);
            assertTrue(disk.contains(first.name()));
            fire(control, "New Connection");
            submit(second.name(), file, true);
            answer("Yes");
            ready(control);
            assertTrue(Files.isRegularFile(file));
            assertEquals(2, list.size());
            assertSame(list.getLast(), onFx(control::selectedConnection));
            fire(control, "Edit Connection");
            submit(second.name().toLowerCase(Locale.ROOT), null, true);
            ready(control);
            disk.load(json);
            assertEquals(second.name().toLowerCase(Locale.ROOT), disk.get(second.name()).name());
            fire(control, "Delete Connection");
            answer("Yes");
            ready(control);
            assertTrue(Files.isRegularFile(file));
            assertNull(DbSchemas.find(second.name()));
            assertNull(onFx(control::selectedConnection));
            disk.load(json);
            assertEquals(1, disk.list().size());
            assertTrue(disk.contains(first.name()));
        } finally {
            SysConfig.setAppFolderPath(previous);
            list.clear();
            list.addAll(saved);
        }
    }

    //  ● Connection commands
    /** Exercises background reads, SQL events and disconnection from a descendant. */
    @Test
    void schemaCommands(@TempDir Path directory) throws Exception {
        var file = directory.resolve("commands.db");
        first.setConnectionString("Database=" + file);
        var logs = new ArrayList<String>();
        var requests = new ArrayList<DbConnectionExplorerSqlTextEventArgs>();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = db.createStatement()) {
            statement.execute("create table Customers (Id integer primary key, Name text)");
            statement.execute("create view Names as select Name from Customers");
            var control = onFx(() -> {
                var explorer = new DbConnectionExplorerControl();
                explorer.setConnections(List.of(first, second));
                explorer.addLogMessageListener(logs::add);
                explorer.addSqlTextRequestedListener(requests::add);
                button(explorer, "Connect").fire();
                assertTrue(button(explorer, "Refresh Schema").isDisabled());
                assertTrue(Window.getWindows().stream().anyMatch(PleaseWaitDialog.class::isInstance));
                tree(explorer).getSelectionModel().select(1);
                return explorer;
            });
            awaitFx(() -> logs.size() >= 2, "initial load");
            statement.execute("create table Products (Id integer primary key)");
            onFx(() -> {
                assertSame(second, control.selectedConnection());
                assertTrue(button(control, "Interactive SQL").isDisabled());
                var tree = tree(control);
                var node = tree.getRoot().getChildren().getFirst();
                var table = node.getChildren().getFirst().getChildren().getFirst();
                tree.getSelectionModel().select(table);
                button(control, "Show Source Code").fire();
                button(control, "Show Field List").fire();
                button(control, "Select Table Or View").fire();
                var view = node.getChildren().getLast().getChildren().getFirst();
                tree.getSelectionModel().select(view);
                var items = tree.getContextMenu().getItems();
                items.get(3).fire();
                items.get(4).fire();
                items.get(6).fire();
                assertEquals(6, requests.size());
                assertTrue(requests.stream().allMatch(args -> args.connectionInfo() == first));
                assertEquals(first.schema().tables().getFirst().getCreateTable(), requests.get(0).sqlText());
                assertEquals("Id, " + System.lineSeparator() + "Name", requests.get(1).sqlText());
                assertEquals("select * from Customers", requests.get(2).sqlText());
                assertEquals(first.schema().views().getFirst().sourceCode(), requests.get(3).sqlText());
                assertEquals("Name", requests.get(4).sqlText());
                assertEquals("select * from Names", requests.get(5).sqlText());
                tree.getSelectionModel().select(view.getChildren().getFirst());
                assertTrue(items.get(3).isDisable());
                assertTrue(button(control, "Select Table Or View").isDisabled());
                button(control, "Refresh Schema").fire();
                return null;
            });
            awaitFx(() -> logs.size() >= 4, "refresh");
            onFx(() -> {
                var tree = tree(control);
                var node = tree.getRoot().getChildren().getFirst();
                assertSame(node, tree.getSelectionModel().getSelectedItem());
                var tables = node.getChildren().getFirst();
                assertEquals(List.of("Customers", "Products"), captions(tables));
                tree.getSelectionModel().select(tables.getChildren().getLast());
                button(control, "Disconnect").fire();
                assertFalse(first.schema().isLoaded());
                assertSame(first, control.selectedConnection());
                assertTrue(tree.getRoot().getChildren().getFirst().isLeaf());
                assertFalse(button(control, "Connect").isDisabled());
                assertTrue(button(control, "Interactive SQL").isDisabled());
                assertEquals(5, logs.size());
                assertTrue(logs.getLast().endsWith("unloaded."));
                assertFalse(Window.getWindows().stream().anyMatch(PleaseWaitDialog.class::isInstance));
                return null;
            });
        }
    }
    /** A double click loads a schema, but a replaced list must not receive the old branch. */
    @Test
    void doubleClick(@TempDir Path directory) throws Exception {
        first.setConnectionString("Database=" + directory.resolve("click.db"));
        var stage = onFx(Stage::new);
        try {
            var control = onFx(() -> {
                var explorer = new DbConnectionExplorerControl();
                explorer.setConnections(List.of(first));
                stage.setScene(new Scene(explorer, 640, 400));
                stage.show();
                var cell = tree(explorer).lookupAll(".tree-cell").stream()
                        .filter(node -> node instanceof TreeCell<?> row && row.getItem() == first.schema())
                        .findFirst().orElseThrow();
                cell.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 2,
                        false, false, false, false, false, false, false, false, false, true, null));
                assertTrue(button(explorer, "Connect").isDisabled());
                explorer.setConnections(List.of(second));
                return explorer;
            });
            awaitFx(() -> !button(control, "Connect").isDisabled(), "completion after replacement");
            onFx(() -> {
                assertTrue(first.schema().isLoaded());
                assertSame(second, control.selectedConnection());
                assertEquals(List.of(second.name()), captions(tree(control).getRoot()));
                return null;
            });
        } finally {
            onFx(() -> {
                stage.close();
                return null;
            });
        }
    }
    /** A failed refresh retains the last complete snapshot and hides driver details. */
    @Test
    void failedRefresh(@TempDir Path directory) throws Exception {
        var file = directory.resolve("cached.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = db.createStatement()) {
            statement.execute("create table Cached (Id integer primary key)");
        }
        first.setConnectionString("Database=" + file);
        first.schema().load();
        first.setConnectionString("Database=" + directory.resolve("missing/private.db"));
        var logs = new ArrayList<String>();
        var control = onFx(() -> {
            var explorer = new DbConnectionExplorerControl();
            explorer.setConnections(List.of(first));
            explorer.addLogMessageListener(logs::add);
            var tree = tree(explorer);
            tree.getSelectionModel().select(tree.getRoot().getChildren().getFirst()
                    .getChildren().getFirst().getChildren().getFirst());
            button(explorer, "Refresh Schema").fire();
            return explorer;
        });
        awaitFx(() -> logs.size() >= 2, "failed refresh");
        onFx(() -> {
            var dialog = Window.getWindows().stream().filter(MessageBox.class::isInstance).findFirst().orElseThrow();
            dialog.hide();
            assertFalse(logs.getLast().contains("private.db"));
            assertTrue(first.schema().isLoaded());
            var node = tree(control).getRoot().getChildren().getFirst();
            assertFalse(button(control, "Show Source Code").isDisabled());
            assertEquals(List.of("Cached"), captions(node.getChildren().getFirst()));
            assertFalse(button(control, "Disconnect").isDisabled());
            assertFalse(button(control, "Refresh Schema").isDisabled());
            return null;
        });
    }

    //  ● Loaded connections
    /** Restores previously loaded SQLite metadata without reopening the file. */
    @Test
    void loadedSchema(@TempDir Path directory) throws Exception {
        var file = directory.resolve("explorer.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = db.createStatement()) {
            statement.execute("create table Customers (Id integer primary key, Name text)");
            statement.execute("create index ix_Name on Customers(Name)");
            statement.execute("create trigger tr_Name after insert on Customers begin select 1; end");
            statement.execute("create view Names as select Name from Customers");
        }
        first.setConnectionString("Database=" + file);
        var schema = first.schema();
        schema.load();
        Files.delete(file);
        onFx(() -> {
            var control = new DbConnectionExplorerControl();
            var tree = tree(control);
            var requests = new ArrayList<DbConnectionInfo>();
            Consumer<DbConnectionExplorerEventArgs> listener = args -> requests.add(args.connectionInfo());
            control.addOpenSqlRequestedListener(listener);
            control.setConnections(List.of(first, second));
            var root = tree.getRoot();
            assertEquals(List.of("Tables", "Views"), captions(root.getChildren().getFirst()));
            control.reload();
            var node = root.getChildren().getFirst();
            assertSame(schema, node.getValue());
            assertTrue(node.isExpanded());
            assertEquals(List.of("Tables", "Views"), captions(node));
            var tables = node.getChildren().getFirst();
            assertEquals(List.of("Customers"), captions(tables));
            var table = tables.getChildren().getFirst();
            assertEquals(List.of("Columns", "Indexes", "Constraints", "Triggers"), captions(table));
            assertEquals(List.of("Names"), captions(node.getChildren().getLast()));
            var view = node.getChildren().getLast().getChildren().getFirst();
            var folders = new ArrayList<>(table.getChildren());
            folders.add(view.getChildren().getFirst());
            var expected = JavaFxAssets.findImage16("item16.png").getImage();
            for (var folder : folders) {
                assertFalse(folder.getChildren().isEmpty(), ((TreeNode<?>) folder).caption());
                for (var leaf : folder.getChildren()) {
                    assertSame(expected, assertInstanceOf(ImageView.class, leaf.getGraphic()).getImage());
                }
            }
            press(tree, KeyCode.ADD);
            assertTrue(table.isExpanded());
            var columns = table.getChildren().getFirst();
            tree.getSelectionModel().select(columns.getChildren().getFirst());
            assertSame(first, control.selectedConnection());
            button(control, "Interactive SQL").fire();
            assertEquals(List.of(first), requests);
            control.removeOpenSqlRequestedListener(listener);
            button(control, "Interactive SQL").fire();
            assertEquals(1, requests.size());
            tree.getSelectionModel().select(table);
            tree.getContextMenu().getItems().get(1).fire();
            assertFalse(table.isExpanded());
            assertFalse(columns.isExpanded());
            tree.getContextMenu().getItems().getFirst().fire();
            assertTrue(columns.isExpanded());
            press(tree, KeyCode.MINUS);
            assertFalse(columns.isExpanded());
            button(control, "Collapse All Connected").fire();
            assertFalse(node.isExpanded());
            assertSame(node, tree.getSelectionModel().getSelectedItem());
            assertSame(first, control.selectedConnection());
            button(control, "Expand All Connected").fire();
            assertTrue(columns.isExpanded());
            assertFalse(root.getChildren().getLast().isExpanded());
            tree.getSelectionModel().select(root.getChildren().getLast());
            assertSame(second, control.selectedConnection());
            assertTrue(button(control, "Interactive SQL").isDisabled());
            return null;
        });
        assertFalse(Files.exists(file));
    }
}
