/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Predicate;

import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import tripous.CommandDef;

/** Displays the host's command hierarchy in a persistent sidebar tab. */
public class CommandTreeViewForm extends AppForm {
    /** Keeps the command definitions and dispatch callbacks local to one opening. */
    private record CommandTreeSource(Iterable<? extends CommandDef> definitions, Predicate<String> canExecute,
                                     Function<String, ? extends CompletionStage<?>> execute) {
    }

    private final TreeView<CommandDef> tree = new TreeView<>(new TreeItem<>());

    //  ● Private methods
    /** Preserves the order and nesting supplied by the host. */
    private TreeItem<CommandDef> createNode(CommandDef definition) {
        if (definition.children().isEmpty()) {
            return Ui.createLeafNode(definition.title(), definition);
        }
        var node = Ui.createContainerNode(definition.title(), definition);
        for (var child : definition.children()) {
            node.getChildren().add(createNode(child));
        }
        return node;
    }
    /** Handles double clicks on command rows only, leaving folder expansion to JavaFX. */
    private TreeCell<CommandDef> createCell() {
        var cell = new TreeNodeCell<CommandDef>();
        cell.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !cell.isEmpty()) {
                executeCommand(cell.getTreeItem());
            }
        });
        return cell;
    }
    /** Checks availability at invocation time and dispatches by name without blocking the UI. */
    private void executeCommand(TreeItem<CommandDef> node) {
        if (isDisposed() || node == null || !node.isLeaf() || node.getValue() == null
                || !(context().tag() instanceof CommandTreeSource source)) {
            return;
        }
        String name = node.getValue().name();
        if (source.canExecute().test(name)) {
            DesktopExceptionHandler.observe(source.execute().apply(name));
        }
    }

    //  ● Construction
    /** Creates a sidebar form for the host's command definitions. */
    public CommandTreeViewForm() {
        tree.setShowRoot(false);
        tree.getRoot().setExpanded(true);
        tree.setCellFactory(view -> createCell());
        setCenter(tree);
    }

    //  ● Initialization
    /** Builds the command tree and toolbar once for this opening. */
    @Override
    protected void formInitialize() {
        setTitleText("Commands");
        setClosableByUser(false);
        if (context().tag() instanceof CommandTreeSource source) {
            for (var definition : source.definitions()) {
                tree.getRoot().getChildren().add(createNode(definition));
            }
        }
        var bar = new ToolBar();
        bar.addButton("arrow_out.png", "Expand", () -> Ui.expandAll(tree, true));
        bar.addButton("arrow_in.png", "Collapse", () -> Ui.expandAll(tree, false));
        bar.addButton("lightning.png", "Execute", () -> executeCommand(tree.getSelectionModel().getSelectedItem()));
        setTop(bar.panel());
    }
    /** Leaves keyboard handling to the tree and its host. */
    @Override
    protected boolean processKeyDown(KeyEvent event) {
        return false;
    }

    //  ● Factories
    /** Creates a sidebar opening with host-supplied command availability and asynchronous execution. */
    public static FormContext createFormContext(Iterable<? extends CommandDef> definitions,
                                                Predicate<String> canExecute,
                                                Function<String, ? extends CompletionStage<?>> execute) {
        var source = new CommandTreeSource(Objects.requireNonNull(definitions, "definitions"),
                Objects.requireNonNull(canExecute, "canExecute"), Objects.requireNonNull(execute, "execute"));
        return FormContext.create(CommandTreeViewForm.class, FormDisplayMode.TabItem, null, source);
    }
}
