/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Consumer;

import javafx.beans.value.ObservableBooleanValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Separator;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import tripous.Texts;
import tripous.data.Db;
import tripous.data.DbConnectionInfo;
import tripous.data.DbMetaObject;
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
        MenuExtensions.addMenuItem(items, Texts.L("Show Source Code")).setDisable(true);
        MenuExtensions.addMenuItem(items, Texts.L("Show Field List")).setDisable(true);
        MenuExtensions.addSeparator(items);
        MenuExtensions.addMenuItem(items, Texts.L("Select Table Or View")).setDisable(true);
        return menu;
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
    private static TreeItem<Object> schemaNode(DbSchema schema) {
        boolean loaded = schema.isLoaded();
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
        boolean anyLoaded = nodes.stream().anyMatch(node -> node.getValue() instanceof DbSchema schema && schema.isLoaded());
        btnExpandAll.setDisable(!anyLoaded);
        btnCollapseAll.setDisable(!anyLoaded);
        selectionChanged();
    }

    //  ● Selection and navigation
    /** Resolves nested folders and metadata items to their owning schema. */
    private DbSchema selectedSchema() {
        var item = tree.getSelectionModel().getSelectedItem();
        while (item != null) {
            if (item.getValue() instanceof DbSchema schema) {
                return schema;
            }
            item = item.getParent();
        }
        return null;
    }
    /** Synchronizes commands before notifying the host, including an empty selection. */
    private void selectionChanged() {
        if (rebuilding) {
            return;
        }
        var schema = selectedSchema();
        selectedConnection = schema == null ? null : schema.connectionInfo();
        boolean loaded = schema != null && schema.isLoaded();
        btnSqlEditor.setDisable(!loaded);
        String caption = Texts.L(loaded ? "Disconnect" : "Connect");
        if (!caption.equals(btnToggleConnect.getAccessibleText())) {
            toolBar.setupButton(btnToggleConnect, loaded ? "database.png" : "database_green.png", caption);
        }
        var args = new DbConnectionExplorerEventArgs(selectedConnection);
        List.copyOf(connectionSelected).forEach(listener -> listener.accept(args));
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

    //  ● Construction
    /** Builds the toolbar and a single-selection tree with a hidden root. */
    public DbConnectionExplorerControl() {
        btnSqlEditor = toolBar.addButton("script_lightning.png", Texts.L("Interactive SQL"), this::openSql);
        toolBar.addSeparator();
        btnInsert = addCommand("database_add.png", "New Connection");
        btnEdit = addCommand("database_edit.png", "Edit Connection");
        btnDelete = addCommand("database_delete.png", "Delete Connection");
        connectionSeparator = toolBar.addSeparator();
        btnToggleConnect = addCommand("database_green.png", "Connect");
        addCommand("database_refresh.png", "Refresh Schema");
        toolBar.addSeparator();
        addCommand("table.png", "Show Source Code");
        addCommand("table_select_column.png", "Show Field List");
        addCommand("lightning.png", "Select Table Or View");
        toolBar.addSeparator();
        btnExpandAll = toolBar.addButton("arrow_out.png", Texts.L("Expand All Connected"), () -> expandConnected(true));
        btnCollapseAll = toolBar.addButton("arrow_in.png", Texts.L("Collapse All Connected"), () -> expandConnected(false));
        btnExpandAll.setDisable(true);
        btnCollapseAll.setDisable(true);
        setTop(toolBar.panel());
        tree.setShowRoot(false);
        tree.getRoot().setExpanded(true);
        tree.setCellFactory(view -> new TreeNodeCell<>());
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
