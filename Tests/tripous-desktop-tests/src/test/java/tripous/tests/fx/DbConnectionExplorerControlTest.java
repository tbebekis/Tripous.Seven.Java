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
import java.util.UUID;
import java.util.function.Consumer;

import javafx.collections.FXCollections;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.data.DbConnectionInfo;
import tripous.data.DbSchemas;
import tripous.desktop.fx.DbConnectionExplorerControl;
import tripous.desktop.fx.DbConnectionExplorerEventArgs;
import tripous.desktop.fx.DbConnectionExplorerOptions;
import tripous.desktop.fx.DbConnectionExplorerSqlTextEventArgs;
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
            duplicate.setName(first.name().toUpperCase(java.util.Locale.ROOT));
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

    //  ● Loaded connections
    /** Restores previously loaded SQLite metadata without reopening the file. */
    @Test
    void loadedSchema(@TempDir Path directory) throws Exception {
        var file = directory.resolve("explorer.db");
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = db.createStatement()) {
            statement.execute("create table Customers (Id integer primary key, Name text)");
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
