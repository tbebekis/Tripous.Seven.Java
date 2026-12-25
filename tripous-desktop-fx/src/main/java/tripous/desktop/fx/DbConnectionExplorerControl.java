/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.beans.value.ObservableBooleanValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Separator;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import tripous.Texts;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbMetaObject;
import tripous.data.DbMetaTable;
import tripous.data.DbMetaView;
import tripous.data.DbSchema;

/** Displays named connections and the metadata of their loaded schemas. */
public class DbConnectionExplorerControl extends BorderPane {
    private final ToolBar toolBar = new ToolBar();
    private final TreeView<Object> tree = new TreeView<>(new TreeItem<>());
    private final Button btnSqlEditor;
    private final Button btnInsert;
    private final Button btnEdit;
    private final Button btnDelete;
    private final Separator connectionSeparator;
    private final Button btnToggleConnect;
    private final Button btnRefreshSchema;
    private final Button btnShowSourceCode;
    private final Button btnShowFieldList;
    private final Button btnSelectTableOrView;
    private final Button btnExpandAll;
    private final Button btnCollapseAll;
    private final List<Consumer<DbConnectionExplorerEventArgs>> connectionSelected = new ArrayList<>();
    private final List<Consumer<DbConnectionExplorerEventArgs>> openSqlRequested = new ArrayList<>();
    private final List<Consumer<DbConnectionExplorerSqlTextEventArgs>> sqlTextRequested = new ArrayList<>();
    private final List<Consumer<String>> logMessage = new ArrayList<>();
    private ObservableList<DbConnectionInfo> connections = FXCollections.observableArrayList();
    private DbConnectionExplorerOptions options;
    private DbConnectionInfo selectedConnection;
    private boolean rebuilding;
    private DbSchema loading;

    private enum ShowCodeMode {
        SourceCode, FieldList, Select
    }

    //  ● Presentation
    /** Binds both layout and visibility to the current option. */
    private static void bindVisibility(Node node, ObservableBooleanValue visible) {
        node.visibleProperty().bind(visible);
        node.managedProperty().bind(node.visibleProperty());
    }
    /** Creates a disabled command until its operation is available. */
    private Button addCommand(String icon, String title) {
        var btn = toolBar.addButton(icon, Texts.L(title));
        btn.setDisable(true);
        return btn;
    }
    /** Builds the tree menu with subtree and SQL actions. */
    private ContextMenu createMenu() {
        var menu = new ContextMenu();
        var items = menu.getItems();
        MenuExtensions.addMenuItem(items, Texts.L("Expand"), () -> expandSelected(true));
        MenuExtensions.addMenuItem(items, Texts.L("Collapse"), () -> expandSelected(false));
        MenuExtensions.addSeparator(items);
        addSqlItem(menu, btnShowSourceCode);
        addSqlItem(menu, btnShowFieldList);
        MenuExtensions.addSeparator(items);
        addSqlItem(menu, btnSelectTableOrView);
        return menu;
    }
    /** Shares command availability and execution with the corresponding toolbar button. */
    private static void addSqlItem(ContextMenu menu, Button btn) {
        var item = MenuExtensions.addMenuItem(menu.getItems(), btn.getAccessibleText(), btn::fire);
        item.disableProperty().bind(btn.disableProperty());
    }
    /** Adds a metadata folder including its empty state. */
    private static void addFolder(TreeItem<Object> parent, String title, List<? extends DbMetaObject> items) {
        var folder = Ui.<Object>createContainerNode(Texts.L(title));
        for (var item : items) {
            folder.getChildren().add(Ui.createLeafNode(item.displayText(), item, "item.png"));
        }
        parent.getChildren().add(folder);
    }
    /** Builds the complete node from the current snapshot without querying the provider. */
    private TreeItem<Object> schemaNode(DbSchema schema) {
        boolean loaded = schema != loading && schema.isLoaded();
        var node = Ui.<Object>createContainerNode(schema.name(), schema, loaded ? "database_green.png" : "database.png");
        if (loaded && !schema.tables().isEmpty()) {
            var tables = Ui.<Object>createContainerNode(Texts.L("Tables"));
            for (var table : schema.tables()) {
                var child = Ui.<Object>createLeafNode(table.name(), table, "table.png");
                addFolder(child, "Columns", table.columns());
                addFolder(child, "Indexes", table.indexes());
                addFolder(child, "Constraints", table.constraints());
                addFolder(child, "Triggers", table.triggers());
                tables.getChildren().add(child);
            }
            node.getChildren().add(tables);
        }
        if (loaded && !schema.views().isEmpty()) {
            var views = Ui.<Object>createContainerNode(Texts.L("Views"));
            for (var view : schema.views()) {
                var child = Ui.<Object>createLeafNode(view.name(), view, "table.png");
                addFolder(child, "Columns", view.columns());
                views.getChildren().add(child);
            }
            node.getChildren().add(views);
        }
        node.setExpanded(loaded);
        return node;
    }
    /** Replaces the tree only after preparing all nodes and sends one final selection notification. */
    private void display(ObservableList<DbConnectionInfo> source) {
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var info : source) {
            if (info == null || info.name().isBlank() || !names.add(info.name())) {
                throw new IllegalArgumentException("Connection names must be nonblank and unique.");
            }
        }
        var nodes = new ArrayList<TreeItem<Object>>();
        for (var info : source) {
            var schema = info.schema();
            if (schema.connectionInfo() != info) {
                throw new IllegalArgumentException("The schema belongs to another connection: " + info.name());
            }
            nodes.add(schemaNode(schema));
        }
        rebuilding = true;
        try {
            connections = source;
            var selection = tree.getSelectionModel();
            selection.clearSelection();
            tree.getRoot().getChildren().setAll(nodes);
            if (!nodes.isEmpty()) {
                selection.select(nodes.getFirst());
            }
        } finally {
            rebuilding = false;
        }
        updateExpansionCommands();
        selectionChanged();
    }

    //  ● Selection and navigation
    /** Resolves nested folders and metadata items to their owning schema. */
    private TreeItem<Object> selectedSchemaNode() {
        var item = tree.getSelectionModel().getSelectedItem();
        while (item != null && !(item.getValue() instanceof DbSchema)) {
            item = item.getParent();
        }
        return item;
    }
    /** Returns the schema owning the selection, if any. */
    private DbSchema selectedSchema() {
        var node = selectedSchemaNode();
        return node == null ? null : (DbSchema) node.getValue();
    }
    /** Synchronizes commands before notifying the host, including an empty selection. */
    private void selectionChanged() {
        if (rebuilding) {
            return;
        }
        var schema = selectedSchema();
        selectedConnection = schema == null ? null : schema.connectionInfo();
        updateCommands();
        var args = new DbConnectionExplorerEventArgs(selectedConnection);
        List.copyOf(connectionSelected).forEach(listener -> listener.accept(args));
    }
    /** Avoids waiting for the schema lock held by a background load. */
    private void updateExpansionCommands() {
        boolean enabled = loading == null && tree.getRoot().getChildren().stream()
                .anyMatch(node -> node.getValue() instanceof DbSchema schema && schema.isLoaded());
        btnExpandAll.setDisable(!enabled);
        btnCollapseAll.setDisable(!enabled);
    }
    /** Enables SQL generation only for a table or view. */
    private void updateCommands() {
        var schema = selectedSchema();
        boolean loaded = schema != null && schema != loading && schema.isLoaded();
        var item = tree.getSelectionModel().getSelectedItem();
        boolean sql = loaded && (item.getValue() instanceof DbMetaTable || item.getValue() instanceof DbMetaView);
        btnShowSourceCode.setDisable(!sql);
        btnShowFieldList.setDisable(!sql);
        btnSelectTableOrView.setDisable(!sql);
        btnRefreshSchema.setDisable(schema == null || loading != null);
        btnToggleConnect.setDisable(btnRefreshSchema.isDisable());
        btnSqlEditor.setDisable(!loaded);
        String caption = Texts.L(loaded ? "Disconnect" : "Connect");
        if (!caption.equals(btnToggleConnect.getAccessibleText())) {
            toolBar.setupButton(btnToggleConnect, loaded ? "database.png" : "database_green.png", caption);
        }
    }
    /** Requests the editor for an already loaded connection. */
    private void openSql() {
        var schema = selectedSchema();
        if (schema != null && schema.isLoaded()) {
            var args = new DbConnectionExplorerEventArgs(schema.connectionInfo());
            List.copyOf(openSqlRequested).forEach(listener -> listener.accept(args));
        }
    }
    /** Includes the selected item as well as its descendants. */
    private static void expand(TreeItem<?> item, boolean expanded) {
        if (item != null) {
            // Collapse children while their rows are still visible to the selection model.
            if (expanded) {
                item.setExpanded(true);
                Ui.expandAll(item, true);
            } else {
                for (var child : item.getChildren()) {
                    expand(child, false);
                }
                item.setExpanded(false);
            }
        }
    }
    /** Changes expansion in the current branch only. */
    private void expandSelected(boolean expanded) {
        expand(tree.getSelectionModel().getSelectedItem(), expanded);
    }
    /** Changes expansion only for schemas with loaded metadata. */
    private void expandConnected(boolean expanded) {
        var selected = selectedSchema();
        for (var node : tree.getRoot().getChildren()) {
            if (node.getValue() instanceof DbSchema schema && schema.isLoaded()) {
                if (!expanded && schema == selected) {
                    tree.getSelectionModel().select(node);
                }
                expand(node, expanded);
            }
        }
    }
    /** Supports main keyboard and numeric keypad expansion shortcuts. */
    private void keyPressed(KeyEvent event) {
        if (!event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
            return;
        }
        switch (event.getCode()) {
            case PLUS, ADD, EQUALS -> expandSelected(true);
            case MINUS, SUBTRACT -> expandSelected(false);
            default -> {
                return;
            }
        }
        event.consume();
    }

    //  ● Schema commands
    /** Reports progress to the host on the JavaFX thread. */
    private void log(String message) {
        List.copyOf(logMessage).forEach(listener -> listener.accept(message));
    }
    /** Updates only the affected branch, preserving other selections and expansion states. */
    private boolean updateBranch(DbSchema schema) {
        var roots = tree.getRoot().getChildren();
        for (int index = 0; index < roots.size(); index++) {
            if (roots.get(index).getValue() == schema) {
                var current = tree.getSelectionModel().getSelectedItem();
                boolean selected = selectedSchema() == schema;
                var replacement = schemaNode(schema);
                rebuilding = true;
                try {
                    roots.set(index, replacement);
                    tree.getSelectionModel().select(selected ? replacement : current);
                } finally {
                    rebuilding = false;
                }
                updateExpansionCommands();
                if (selected) {
                    selectionChanged();
                } else {
                    updateCommands();
                }
                return true;
            }
        }
        updateExpansionCommands();
        updateCommands();
        return false;
    }
    /** Unloads metadata without removing the connection or its registry entry. */
    private void toggleConnect() {
        var schema = selectedSchema();
        if (schema == null || loading != null) {
            return;
        }
        if (schema.isLoaded()) {
            schema.unload();
            updateBranch(schema);
            log("Connection " + schema.name() + " unloaded.");
        } else {
            connect(false);
        }
    }
    /** Reads metadata off the application thread, retaining the previous snapshot on failure. */
    private void connect(boolean refresh) {
        var schema = selectedSchema();
        if (schema == null || loading != null || (!refresh && schema.isLoaded())) {
            return;
        }
        var original = selectedSchemaNode();
        String message = "Loading schema: " + schema.name() + "...";
        var owner = Ui.getParentWindow(this);
        var wait = Ui.pleaseWait(message, owner);
        loading = schema;
        updateCommands();
        updateExpansionCommands();
        CompletableFuture.runAsync(() -> {
            try {
                if (refresh) {
                    schema.reload();
                } else {
                    schema.load();
                }
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }).whenComplete((ignored, failure) -> Platform.runLater(() -> {
            wait.closeDialog();
            loading = null;
            if (failure != null && original.getParent() == tree.getRoot()) {
                updateExpansionCommands();
                updateCommands();
            } else if (!updateBranch(schema)) {
                return;
            }
            if (failure == null) {
                log("Schema " + schema.name() + " loaded.");
            } else {
                // JDBC messages may contain credentials or connection strings.
                String error = Texts.L("Failed to load schema") + ": " + schema.name();
                log(error);
                if (owner == null || owner.isShowing() && owner == Ui.getParentWindow(this)) {
                    MessageBox.error(error, this);
                }
            }
        }));
        log(message);
    }

    //  ● SQL requests
    /** Supplies editor text without executing SQL against the provider. */
    private void showCode(ShowCodeMode mode) {
        var item = tree.getSelectionModel().getSelectedItem();
        var schema = selectedSchema();
        if (schema == null || schema == loading || !schema.isLoaded()) {
            return;
        }
        String text;
        if (item.getValue() instanceof DbMetaTable table) {
            text = switch (mode) {
                case SourceCode -> table.getCreateTable();
                case FieldList -> table.getFieldNameList();
                case Select -> "select * from " + table.name();
            };
        } else if (item.getValue() instanceof DbMetaView view) {
            text = switch (mode) {
                case SourceCode -> view.sourceCode();
                case FieldList -> view.getFieldNameList();
                case Select -> "select * from " + view.name();
            };
        } else {
            return;
        }
        if (!text.isBlank()) {
            var args = new DbConnectionExplorerSqlTextEventArgs(schema.connectionInfo(), text);
            List.copyOf(sqlTextRequested).forEach(listener -> listener.accept(args));
        }
    }

    //  ● Construction
    /** Builds the toolbar and a single-selection tree with a hidden root. */
    public DbConnectionExplorerControl() {
        btnSqlEditor = toolBar.addButton("script_lightning.png", Texts.L("Interactive SQL"), this::openSql);
        toolBar.addSeparator();
        btnInsert = addCommand("database_add.png", "New Connection");
        btnEdit = addCommand("database_edit.png", "Edit Connection");
        btnDelete = addCommand("database_delete.png", "Delete Connection");
        connectionSeparator = toolBar.addSeparator();
        btnToggleConnect = toolBar.addButton("database_green.png", Texts.L("Connect"), this::toggleConnect);
        btnRefreshSchema = toolBar.addButton("database_refresh.png", Texts.L("Refresh Schema"), () -> connect(true));
        toolBar.addSeparator();
        btnShowSourceCode = toolBar.addButton("table.png", Texts.L("Show Source Code"),
                () -> showCode(ShowCodeMode.SourceCode));
        btnShowFieldList = toolBar.addButton("table_select_column.png", Texts.L("Show Field List"),
                () -> showCode(ShowCodeMode.FieldList));
        btnSelectTableOrView = toolBar.addButton("lightning.png", Texts.L("Select Table Or View"),
                () -> showCode(ShowCodeMode.Select));
        toolBar.addSeparator();
        btnExpandAll = toolBar.addButton("arrow_out.png", Texts.L("Expand All Connected"), () -> expandConnected(true));
        btnCollapseAll = toolBar.addButton("arrow_in.png", Texts.L("Collapse All Connected"), () -> expandConnected(false));
        btnExpandAll.setDisable(true);
        btnCollapseAll.setDisable(true);
        setTop(toolBar.panel());
        tree.setShowRoot(false);
        tree.getRoot().setExpanded(true);
        tree.setCellFactory(view -> {
            TreeCell<Object> cell = new TreeNodeCell<>();
            cell.setOnMouseClicked(event -> {
                if (!cell.isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                        && cell.getTreeItem() == tree.getSelectionModel().getSelectedItem()) {
                    connect(false);
                }
            });
            return cell;
        });
        var menu = createMenu();
        tree.getSelectionModel().selectedItemProperty().addListener((observable, old, selected) -> {
            tree.setContextMenu(selected == null ? null : menu);
            selectionChanged();
        });
        tree.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        setCenter(tree);
        setOptions(null);
        selectionChanged();
    }

    //  ● Properties
    /** Returns the current presentation and permission settings. */
    public DbConnectionExplorerOptions options() {
        return options;
    }
    /** Applies a settings object or restores defaults when null. */
    public void setOptions(DbConnectionExplorerOptions value) {
        options = value == null ? new DbConnectionExplorerOptions() : value;
        bindVisibility(toolBar.panel(), options.showToolBar);
        bindVisibility(btnInsert, options.allowAddConnections);
        bindVisibility(btnEdit, options.allowEditConnections);
        bindVisibility(btnDelete, options.allowDeleteConnections);
        bindVisibility(connectionSeparator, options.allowAddConnections.or(options.allowEditConnections)
                .or(options.allowDeleteConnections));
    }
    /** Returns the assigned list. Call reload after modifying it externally. */
    public ObservableList<DbConnectionInfo> connections() {
        return connections;
    }
    /** Returns the owner of the selected node or null for no selection. */
    public DbConnectionInfo selectedConnection() {
        return selectedConnection;
    }

    //  ● Connections
    /** Shares observable lists and the application connection list, copying other iterables in order. */
    public void setConnections(Iterable<DbConnectionInfo> source) {
        if (source instanceof ObservableList<DbConnectionInfo> list) {
            display(list);
        } else if (source != null && source == Db.connections().list()) {
            display(FXCollections.observableList(Db.connections().list()));
        } else {
            var list = FXCollections.<DbConnectionInfo>observableArrayList();
            if (source != null) {
                source.forEach(list::add);
            }
            display(list);
        }
    }
    /** Rebuilds the tree from the assigned connections and already loaded metadata. */
    public void reload() {
        display(connections);
    }

    //  ● Subscriptions
    /** Subscribes to connection selection changes. */
    public void addConnectionSelectedListener(Consumer<DbConnectionExplorerEventArgs> listener) {
        connectionSelected.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving connection selection changes. */
    public void removeConnectionSelectedListener(Consumer<DbConnectionExplorerEventArgs> listener) {
        connectionSelected.remove(listener);
    }
    /** Subscribes to interactive SQL requests. */
    public void addOpenSqlRequestedListener(Consumer<DbConnectionExplorerEventArgs> listener) {
        openSqlRequested.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving interactive SQL requests. */
    public void removeOpenSqlRequestedListener(Consumer<DbConnectionExplorerEventArgs> listener) {
        openSqlRequested.remove(listener);
    }
    /** Subscribes to SQL text requests. */
    public void addSqlTextRequestedListener(Consumer<DbConnectionExplorerSqlTextEventArgs> listener) {
        sqlTextRequested.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving SQL text requests. */
    public void removeSqlTextRequestedListener(Consumer<DbConnectionExplorerSqlTextEventArgs> listener) {
        sqlTextRequested.remove(listener);
    }
    /** Subscribes to explorer log messages. */
    public void addLogMessageListener(Consumer<String> listener) {
        logMessage.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Stops receiving explorer log messages. */
    public void removeLogMessageListener(Consumer<String> listener) {
        logMessage.remove(listener);
    }
}
