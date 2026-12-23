/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToolBar;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.FormContext;
import tripous.desktop.fx.FormDisplayMode;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the command sidebar through the host callbacks and JavaFX controls. */
public class CommandTreeViewFormTest extends FxTest {
    //  ● Private methods
    /** Builds a named command or folder with a separate display title. */
    private static CommandDef command(String name, CommandDef... children) {
        var definition = new CommandDef();
        definition.setName(name);
        definition.setTitleKey("Title " + name);
        definition.children().addAll(List.of(children));
        return definition;
    }
    /** Returns the command tree from the sidebar. */
    @SuppressWarnings("unchecked")
    private static TreeView<CommandDef> tree(FormContext context) {
        return (TreeView<CommandDef>) context.form().getCenter();
    }
    /** Locates a toolbar action by its accessible name. */
    private static Button button(FormContext context, String title) {
        var bar = (ToolBar) context.form().getTop();
        return bar.getItems().stream().map(Button.class::cast)
                .filter(btn -> title.equals(btn.getAccessibleText())).findFirst().orElseThrow();
    }
    /** Finds the actual rendered cell for a definition. */
    private static TreeCell<?> cell(FormContext context, CommandDef definition) {
        for (var node : tree(context).lookupAll(".tree-cell")) {
            if (node instanceof TreeCell<?> cell && cell.getItem() == definition) {
                return cell;
            }
        }
        throw new AssertionError("Missing row: " + definition.name());
    }
    /** Sends a click to a rendered row. */
    private static void click(TreeCell<?> cell, MouseButton button, int count) {
        cell.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, button, count,
                false, false, false, false, false, false, false, false, false, true, null));
    }

    //  ● Sidebar
    /** Preserves folder order and protects the sidebar from user closure. */
    @Test
    void hostsNestedCommands() throws Exception {
        onFx(() -> {
            var leaf = command("Edit");
            var group = command("Sales", command("Orders", leaf), command("Customers"));
            var context = CommandTreeViewForm.createFormContext(List.of(group, command("Help")),
                    name -> fail("No check expected"), name -> fail("No dispatch expected"));
            var handler = new AppFormPagerHandler(new TabPane());
            var form = handler.showAppForm(context);
            try {
                assertInstanceOf(CommandTreeViewForm.class, form);
                assertEquals(FormDisplayMode.TabItem, context.displayMode());
                assertEquals("Commands", form.parentTabPage().getText());
                assertFalse(form.parentTabPage().isClosable());
                assertSame(form, handler.showAppForm(context));
                var tree = tree(context);
                assertFalse(tree.isShowRoot());
                assertEquals(2, tree.getExpandedItemCount());
                var sales = tree.getTreeItem(0);
                assertSame(group, sales.getValue());
                assertEquals("Help", tree.getTreeItem(1).getValue().name());
                button(context, "Execute").fire();
                tree.getSelectionModel().select(sales);
                button(context, "Execute").fire();
                for (String title : List.of("Expand", "Collapse", "Execute")) {
                    var btn = button(context, title);
                    assertEquals(title, btn.getTooltip().getText());
                    assertFalse(((ImageView) btn.getGraphic()).getImage().isError());
                }
                button(context, "Expand").fire();
                assertEquals(5, tree.getExpandedItemCount());
                assertSame(leaf, tree.getTreeItem(2).getValue());
                button(context, "Collapse").fire();
                assertFalse(sales.isExpanded());
                assertFalse(sales.getChildren().getFirst().isExpanded());
                assertEquals(2, tree.getExpandedItemCount());
            } finally {
                handler.closeForm(form.formId());
            }
            assertTrue(form.isDisposed());
            return null;
        });
    }
    /** Checks every activation and never dispatches a selected leaf for a folder click. */
    @Test
    void checksAvailabilityForBothActions() throws Exception {
        onFx(() -> {
            var leaf = command("Sales.Edit");
            var group = command("Sales", leaf);
            var allowed = new AtomicBoolean();
            var checks = new ArrayList<String>();
            var calls = new ArrayList<String>();
            var pending = new CompletableFuture<Object>();
            var context = CommandTreeViewForm.createFormContext(List.of(group), name -> {
                checks.add(name);
                return allowed.get();
            }, name -> {
                calls.add(name);
                return pending;
            });
            var pager = new TabPane();
            var form = new AppFormPagerHandler(pager).showAppForm(context);
            var stage = new Stage();
            try {
                button(context, "Expand").fire();
                stage.setScene(new Scene(pager, 420, 300));
                stage.show();
                var row = cell(context, leaf);
                assertEquals(leaf.title(), row.getText());
                assertInstanceOf(ImageView.class, row.getGraphic());
                assertInstanceOf(ImageView.class, cell(context, group).getGraphic());
                tree(context).getSelectionModel().select(1);
                click(cell(context, group), MouseButton.PRIMARY, 2);
                click(row, MouseButton.PRIMARY, 1);
                click(row, MouseButton.SECONDARY, 2);
                assertTrue(checks.isEmpty());
                button(context, "Execute").fire();
                click(row, MouseButton.PRIMARY, 2);
                assertTrue(calls.isEmpty());
                allowed.set(true);
                click(row, MouseButton.PRIMARY, 2);
                assertEquals(List.of("Sales.Edit"), calls);
                assertFalse(pending.isDone());
                pending.complete("Done");
                button(context, "Execute").fire();
                assertEquals(List.of("Sales.Edit", "Sales.Edit"), calls);
                assertEquals(4, checks.size());
                form.closeForm();
                button(context, "Execute").fire();
                assertEquals(4, checks.size());
            } finally {
                form.closeForm();
                stage.close();
            }
            return null;
        });
    }
    /** A host can dispatch through its own registry and replace bindings while the sidebar stays open. */
    @Test
    void followsHostRegistryChanges() throws Exception {
        onFx(() -> {
            var commands = new CommandRegistry();
            var user = new UserContext(null);
            var calls = new ArrayList<String>();
            var edit = commands.register("Edit", "Edit", null, CommandPlace.TreeView, () -> calls.add("First"));
            var group = commands.createGroup("Sales", "Sales", CommandPlace.TreeView, user, edit);
            var context = CommandTreeViewForm.createFormContext(List.of(group),
                    name -> commands.canExecute(name, user), name -> commands.executeAsync(name, user));
            var form = new AppFormPagerHandler(new TabPane()).showAppForm(context);
            try {
                button(context, "Expand").fire();
                tree(context).getSelectionModel().select(1);
                var btnExecute = button(context, "Execute");
                btnExecute.fire();
                commands.remove("Edit");
                btnExecute.fire();
                commands.register(edit, () -> calls.add("Second"));
                btnExecute.fire();
                assertEquals(List.of("First", "Second"), calls);
            } finally {
                form.closeForm();
            }
            return null;
        });
    }
    /** A background failure reaches the JavaFX error handler instead of being silently dropped. */
    @Test
    void reportsAsyncFailure() throws Exception {
        var pending = new CompletableFuture<Void>();
        var observed = new CompletableFuture<Throwable>();
        var error = new IllegalArgumentException("Print failed");
        var context = CommandTreeViewForm.createFormContext(List.of(command("Print")), name -> true, name -> pending);
        var previous = onFx(() -> {
            new AppFormPagerHandler(new TabPane()).showAppForm(context);
            tree(context).getSelectionModel().select(0);
            button(context, "Execute").fire();
            var thread = Thread.currentThread();
            var saved = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((source, failure) -> {
                if (failure == error && Platform.isFxApplicationThread()) {
                    observed.complete(failure);
                } else {
                    saved.uncaughtException(source, failure);
                }
            });
            return saved;
        });
        try {
            pending.completeExceptionally(error);
            assertSame(error, observed.get(5, TimeUnit.SECONDS));
        } finally {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler(previous);
                context.form().closeForm();
                return null;
            });
        }
    }
}
