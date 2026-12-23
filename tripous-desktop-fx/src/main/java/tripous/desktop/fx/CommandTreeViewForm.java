/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Predicate;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import tripous.CommandDef;
import tripous.TripousImages;

/** Displays the host's command hierarchy in a persistent sidebar tab. */
public class CommandTreeViewForm extends AppForm {
    /** Keeps the command definitions and dispatch callbacks local to one opening. */
    private record CommandTreeSource(Iterable<? extends CommandDef> definitions, Predicate<String> canExecute,
                                     Function<String, ? extends CompletionStage<?>> execute) {
    }

    private final TreeView<CommandDef> tree = new TreeView<>(new TreeItem<>());
    private final Image folderIcon = loadIcon("folder.png");
    private final Image itemIcon = loadIcon("item16.png");

    //  ● Private methods
    /** Loads a packaged image synchronously so its stream can be closed immediately. */
    private static Image loadIcon(String fileName) {
        try (var stream = TripousImages.open(fileName)) {
            return new Image(Objects.requireNonNull(stream, fileName), 16, 16, true, true);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
    /** Creates an icon button with a tooltip and an accessible name. */
    private static Button createButton(String fileName, String title, Runnable action) {
        var btn = new Button(null, new ImageView(loadIcon(fileName)));
        btn.setAccessibleText(title);
        btn.setTooltip(new Tooltip(title));
        btn.setOnAction(event -> action.run());
        return btn;
    }
    /** Preserves the order and nesting supplied by the host. */
    private TreeItem<CommandDef> createNode(CommandDef definition) {
        var node = new TreeItem<>(definition);
        for (var child : definition.children()) {
            node.getChildren().add(createNode(child));
        }
        node.setGraphic(new ImageView(node.isLeaf() ? itemIcon : folderIcon));
        return node;
    }
    /** Handles double clicks on command rows only, leaving folder expansion to JavaFX. */
    private TreeCell<CommandDef> createCell() {
        var cell = new TreeCell<CommandDef>() {
            //  ● Display
            /** Clears both text and icon when JavaFX recycles an empty row. */
            @Override
            protected void updateItem(CommandDef item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.title());
                setGraphic(empty || getTreeItem() == null ? null : getTreeItem().getGraphic());
            }
        };
        cell.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2 && !cell.isEmpty()) {
                executeCommand(cell.getTreeItem());
            }
        });
        return cell;
    }
    /** Changes all folder states while keeping the invisible root expanded. */
    private void expandFolders(TreeItem<CommandDef> parent, boolean expanded) {
        for (var child : parent.getChildren()) {
            if (!child.isLeaf()) {
                child.setExpanded(expanded);
                expandFolders(child, expanded);
            }
        }
    }
    /** Reports asynchronous dispatch failures to the application's JavaFX exception handler. */
    private static void reportFailure(Throwable failure) {
        Platform.runLater(() -> {
            var thread = Thread.currentThread();
            thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
        });
    }
    /** Checks availability at invocation time and dispatches by name without blocking the UI. */
    private void executeCommand(TreeItem<CommandDef> node) {
        if (isDisposed() || node == null || !node.isLeaf() || node.getValue() == null
                || !(context().tag() instanceof CommandTreeSource source)) {
            return;
        }
        String name = node.getValue().name();
        if (source.canExecute().test(name)) {
            source.execute().apply(name).whenComplete((result, failure) -> {
                if (failure != null) {
                    reportFailure(failure);
                }
            });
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
        setTop(new ToolBar(
                createButton("arrow_out.png", "Expand", () -> expandFolders(tree.getRoot(), true)),
                createButton("arrow_in.png", "Collapse", () -> expandFolders(tree.getRoot(), false)),
                createButton("lightning.png", "Execute", () -> executeCommand(tree.getSelectionModel().getSelectedItem()))));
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
