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
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import tripous.desktop.fx.InputBox;
import tripous.desktop.fx.ModalResult;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared desktop services with real JavaFX windows and scenes. */
public class UiTest extends FxTest {
    //  ● Ownership and dialogs
    /** Parent lookup is exact. Only owner lookup falls back to the main window. */
    @Test
    void resolvesCallerBeforeMainWindow() throws Exception {
        onFx(() -> {
            var main = new Stage();
            var other = new Stage();
            var tab = new Tab();
            var pane = new TabPane(tab);
            var detached = new Button();
            main.setScene(new Scene(new Button(), 240, 150));
            other.setScene(new Scene(pane, 240, 150));
            Ui.setMainWindow(main);
            try {
                main.show();
                other.show();
                assertSame(main, Ui.mainWindow());
                assertNull(Ui.getParentWindow(detached));
                assertNull(Ui.getParentWindow(null));
                assertSame(main, Ui.getOwnerWindow(detached));
                assertSame(main, Ui.getOwnerWindow(null));
                for (var caller : List.<javafx.event.EventTarget>of(other, other.getScene(), pane, tab)) {
                    assertSame(other, Ui.getParentWindow(caller));
                    assertSame(other, Ui.getOwnerWindow(caller));
                }
                var result = Ui.inputBox("Name", "Customer").toCompletableFuture();
                var dialog = Window.getWindows().stream().filter(InputBox.class::isInstance)
                        .map(InputBox.class::cast).findFirst().orElseThrow();
                assertSame(main, dialog.getOwner());
                assertSame(main, dialog.info().caller());
                dialog.setModalResult(ModalResult.Cancel);
                assertEquals("Customer", result.getNow(null).value());
            } finally {
                Ui.setMainWindow(null);
                other.close();
                main.close();
            }
            return null;
        });
    }
    /** The wait window is shared only until closeDialog releases it. */
    @Test
    void reusesOneWaitDialogPerOperation() throws Exception {
        onFx(() -> {
            var main = new Stage();
            var secondary = new Stage();
            main.setScene(new Scene(new Button(), 300, 180));
            secondary.setScene(new Scene(new Button(), 300, 180));
            main.show();
            secondary.show();
            Ui.setMainWindow(main);
            try {
                var first = Ui.pleaseWait("Loading");
                try {
                    assertSame(main, first.getOwner());
                    assertTrue(first.isShowing());
                    assertSame(first, Ui.pleaseWait("Saving", secondary));
                    assertSame(main, first.getOwner());
                    assertEquals("Saving", first.message());
                    first.close();
                    assertSame(first, Ui.pleaseWait());
                    assertNull(first.message());
                } finally {
                    first.closeDialog();
                }
                var next = Ui.pleaseWait("Done", secondary);
                try {
                    assertNotSame(first, next);
                    assertSame(secondary, next.getOwner());
                } finally {
                    next.closeDialog();
                }
            } finally {
                Ui.setMainWindow(null);
                secondary.close();
                main.close();
            }
            return null;
        });
    }
    /** No picker can start without an owner. */
    @Test
    void returnsNullWhenNoOwnerExists() throws Exception {
        onFx(() -> {
            assertNull(Ui.getOwnerWindow(null));
            assertNull(Ui.openFileDialog(null, ".csv").toCompletableFuture().join());
            assertNull(Ui.saveFileDialog(null, (String[]) null).toCompletableFuture().join());
            var ran = new AtomicBoolean();
            Ui.showWaitCursor(() -> ran.set(true));
            assertTrue(ran.get());
            return null;
        });
    }

    //  ● Cursor and dispatch
    /** Each nested operation restores the previous cursor, including exception paths. */
    @Test
    void restoresCursorAfterNestedActions() throws Exception {
        onFx(() -> {
            var main = new Stage();
            var btn = new Button();
            var scene = new Scene(btn);
            main.setScene(scene);
            Ui.setMainWindow(main);
            try {
                scene.setCursor(Cursor.CROSSHAIR);
                var error = new IllegalArgumentException("Expected");
                var actual = assertThrows(IllegalArgumentException.class, () -> Ui.showWaitCursor(() -> {
                    assertSame(Cursor.WAIT, scene.getCursor());
                    Ui.showWaitCursor(value -> {
                        assertEquals(42, value);
                        assertSame(Cursor.WAIT, scene.getCursor());
                    }, 42, btn);
                    assertSame(Cursor.WAIT, scene.getCursor());
                    throw error;
                }));
                assertSame(error, actual);
                assertSame(Cursor.CROSSHAIR, scene.getCursor());
                scene.setCursor(null);
                Ui.showWaitCursor(() -> assertSame(Cursor.WAIT, scene.getCursor()), btn);
                assertNull(scene.getCursor());
            } finally {
                Ui.setMainWindow(null);
                main.close();
            }
            return null;
        });
    }
    /** Both overloads queue work and leave the UI responsive while a stage is pending. */
    @Test
    void postsInOrderFromEitherThread() throws Exception {
        var calls = new ArrayList<String>();
        var pending = new CompletableFuture<Void>();
        onFx(() -> {
            Ui.post(() -> {
                calls.add("first");
            });
            Ui.post(() -> {
                calls.add("async");
                return pending;
            });
            assertTrue(calls.isEmpty());
            return null;
        });
        var completed = new CompletableFuture<Boolean>();
        Ui.post(() -> {
            calls.add("last");
            completed.complete(Platform.isFxApplicationThread());
        });
        assertTrue(completed.get(5, TimeUnit.SECONDS));
        assertEquals(List.of("first", "async", "last"), calls);
        assertFalse(pending.isDone());
        pending.complete(null);
    }
    /** A failed asynchronous post reaches the application error handler on the UI thread. */
    @Test
    void reportsPostedFailure() throws Exception {
        var failure = new IllegalStateException("Expected");
        var observed = new CompletableFuture<Boolean>();
        var previous = onFx(() -> {
            var thread = Thread.currentThread();
            var saved = thread.getUncaughtExceptionHandler();
            thread.setUncaughtExceptionHandler((source, error) -> {
                if (error == failure) {
                    observed.complete(Platform.isFxApplicationThread());
                } else {
                    saved.uncaughtException(source, error);
                }
            });
            return saved;
        });
        try {
            Ui.post(() -> CompletableFuture.failedFuture(failure));
            assertTrue(observed.get(5, TimeUnit.SECONDS));
        } finally {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler(previous);
                return null;
            });
        }
    }

    //  ● Trees
    /** Branch operations leave the supplied parent untouched and tree operations respect hidden roots. */
    @Test
    void expandsTreeAndSubtree() throws Exception {
        onFx(() -> {
            var root = new TreeItem<>("Root");
            var branch = new TreeItem<>("Branch");
            var nested = new TreeItem<>("Nested");
            nested.getChildren().add(new TreeItem<>("Leaf"));
            branch.getChildren().add(nested);
            root.getChildren().add(branch);
            var tree = new TreeView<>(root);
            Ui.expandAll(tree, true);
            assertEquals(4, tree.getExpandedItemCount());
            Ui.expandAll(branch, false);
            assertTrue(branch.isExpanded());
            assertFalse(nested.isExpanded());
            Ui.expandAll(tree, false);
            assertFalse(root.isExpanded());
            tree.setShowRoot(false);
            Ui.expandAll(tree, true);
            assertEquals(3, tree.getExpandedItemCount());
            Ui.expandAll(tree, false);
            assertTrue(root.isExpanded());
            assertEquals(1, tree.getExpandedItemCount());
            return null;
        });
    }
}
