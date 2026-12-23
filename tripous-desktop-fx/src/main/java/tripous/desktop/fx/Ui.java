/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javafx.application.Platform;
import javafx.event.EventTarget;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

/** Shared JavaFX services for desktop hosts, dialogs and controls. */
public final class Ui {
    private static final UiGlobalSettings settings = new UiGlobalSettings();
    private static volatile String uiGlobalSettingsFileName = "UiGlobalSettings.json";
    private static Window mainWindow;
    private static PleaseWaitDialog waitDialog;

    //  ● Private methods
    /** Builds native filters from nonempty extensions and suggests the first one for saving. */
    private static FileChooser createFileChooser(boolean save, String[] extensions) {
        var chooser = new FileChooser();
        chooser.setTitle(save ? "Save file" : "Open file");
        String initialName = "file";
        if (extensions != null) {
            for (var extension : extensions) {
                if (extension == null) {
                    continue;
                }
                String ext = extension.strip().replaceFirst("^\\.+", "").strip().toLowerCase(Locale.ROOT);
                if (ext.isEmpty()) {
                    continue;
                }
                if (chooser.getExtensionFilters().isEmpty()) {
                    initialName += "." + ext;
                }
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                        ext.toUpperCase(Locale.ROOT) + " files", "*." + ext));
            }
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("All files", "*.*"));
        if (save) {
            chooser.setInitialFileName(initialName);
        }
        return chooser;
    }
    /** Schedules the native picker on JavaFX and returns the selected local path. */
    private static CompletionStage<String> fileDialog(boolean save, EventTarget caller, String[] extensions) {
        var owner = getOwnerWindow(caller);
        if (owner == null) {
            return CompletableFuture.completedStage(null);
        }
        var chooser = createFileChooser(save, extensions);
        return CompletableFuture.supplyAsync(() -> {
            var file = save ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
            return file == null ? null : file.getAbsolutePath();
        }, Platform::runLater).minimalCompletionStage();
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Ui() {
    }

    //  ● Settings
    /** Returns the shared desktop settings, including any existing subscriptions. */
    public static UiGlobalSettings settings() {
        return settings;
    }
    /** Returns the file name used by the parameterless settings operations. */
    public static String uiGlobalSettingsFileName() {
        return uiGlobalSettingsFileName;
    }
    /** Sets the settings file name relative to the application folder. */
    public static void setUiGlobalSettingsFileName(String value) {
        uiGlobalSettingsFileName = Objects.requireNonNull(value, "value");
    }

    //  ● Ownership
    /** Returns the main window assigned by the desktop host. */
    public static Window mainWindow() {
        return mainWindow;
    }
    /** Sets the application's fallback owner, or clears it with null. */
    public static void setMainWindow(Window value) {
        AppForm.checkFxThread();
        mainWindow = value;
    }
    /** Returns the caller's actual window or null when the caller is detached. */
    public static Window getParentWindow(EventTarget caller) {
        AppForm.checkFxThread();
        if (caller instanceof Tab tab) {
            caller = tab.getTabPane();
        }
        if (caller instanceof Node node) {
            caller = node.getScene();
        }
        if (caller instanceof Scene scene) {
            caller = scene.getWindow();
        }
        return caller instanceof Window window ? window : null;
    }
    /** Resolves the caller's window, then the main window and finally the focused stage. */
    public static Window getOwnerWindow(EventTarget caller) {
        var parent = getParentWindow(caller);
        if (parent != null) {
            return parent;
        }
        if (mainWindow != null) {
            return mainWindow;
        }
        for (var window : Window.getWindows()) {
            if (window instanceof Stage && window.isFocused()) {
                return window;
            }
        }
        return null;
    }
    /** Centers a sized dialog over its visible owner, leaving ownerless placement to JavaFX. */
    static void center(Stage dialog) {
        var owner = dialog.getOwner();
        if (owner != null && owner.isShowing()) {
            dialog.setX(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2);
            dialog.setY(owner.getY() + (owner.getHeight() - dialog.getHeight()) / 2);
        }
    }

    //  ● Dialogs
    /** Prompts for a value with an empty initial draft. */
    public static CompletionStage<InputBoxData> inputBox(String message) {
        return inputBox(message, "", null);
    }
    /** Prompts for a value using the default owner. */
    public static CompletionStage<InputBoxData> inputBox(String message, String value) {
        return inputBox(message, value, null);
    }
    /** Prompts for a value on behalf of the specified caller. */
    public static CompletionStage<InputBoxData> inputBox(String message, String value, EventTarget caller) {
        return InputBox.showModal(message, value, caller);
    }
    /** Shows a shared progress window without an additional message. */
    public static PleaseWaitDialog pleaseWait() {
        return pleaseWait(null, null);
    }
    /** Shows or updates the shared progress window. */
    public static PleaseWaitDialog pleaseWait(String message) {
        return pleaseWait(message, null);
    }
    /** Reuses the current wait window and retains its original owner until closed. */
    public static PleaseWaitDialog pleaseWait(String message, Window owner) {
        AppForm.checkFxThread();
        if (waitDialog != null) {
            waitDialog.setMessage(message);
            return waitDialog;
        }
        var dialog = new PleaseWaitDialog(message);
        dialog.initOwner(getOwnerWindow(owner));
        dialog.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> {
            if (waitDialog == dialog) {
                waitDialog = null;
            }
        });
        waitDialog = dialog;
        try {
            dialog.show();
            return dialog;
        } catch (RuntimeException | Error failure) {
            waitDialog = null;
            throw failure;
        }
    }
    /** Returns the selected file path or null on cancellation or when no owner exists. */
    public static CompletionStage<String> openFileDialog(EventTarget caller, String... extensions) {
        return fileDialog(false, caller, extensions);
    }
    /** Returns the requested save path or null on cancellation or when no owner exists. */
    public static CompletionStage<String> saveFileDialog(EventTarget caller, String... extensions) {
        return fileDialog(true, caller, extensions);
    }

    //  ● Dispatch
    /** Delivers asynchronous failures to the JavaFX application's error handler. */
    static void reportFailure(Throwable failure) {
        Platform.runLater(() -> {
            var thread = Thread.currentThread();
            thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
        });
    }
    /** Queues an action from any thread, including the JavaFX thread. */
    public static void post(Runnable action) {
        if (action != null) {
            Platform.runLater(action);
        }
    }
    /** Queues the start of an asynchronous operation and observes its failure. */
    public static void post(Supplier<? extends CompletionStage<?>> action) {
        if (action != null) {
            Platform.runLater(() -> action.get().whenComplete((result, failure) -> {
                if (failure != null) {
                    reportFailure(failure);
                }
            }));
        }
    }

    //  ● Wait cursor
    /** Runs an action with a wait cursor on the default owner. */
    public static void showWaitCursor(Runnable action) {
        showWaitCursor(action, null);
    }
    /** Restores the previous scene cursor even when the action throws. */
    public static void showWaitCursor(Runnable action, EventTarget caller) {
        Objects.requireNonNull(action, "action");
        var owner = getOwnerWindow(caller);
        var scene = owner == null ? null : owner.getScene();
        if (scene == null || scene.cursorProperty().isBound()) {
            action.run();
            return;
        }
        var previous = scene.getCursor();
        scene.setCursor(Cursor.WAIT);
        try {
            action.run();
        } finally {
            if (!scene.cursorProperty().isBound()) {
                scene.setCursor(previous);
            }
        }
    }
    /** Passes the argument to the action using the default owner. */
    public static <T> void showWaitCursor(Consumer<T> action, T info) {
        showWaitCursor(action, info, null);
    }
    /** Passes the argument to the action with the caller's wait cursor. */
    public static <T> void showWaitCursor(Consumer<T> action, T info, EventTarget caller) {
        showWaitCursor(() -> action.accept(info), caller);
    }

    //  ● Tree views
    /** Changes all displayed branches, keeping an invisible root expanded. */
    public static void expandAll(TreeView<?> tree, boolean expanded) {
        if (tree != null && tree.getRoot() != null) {
            var root = tree.getRoot();
            root.setExpanded(!tree.isShowRoot() || expanded);
            expandAll(root, expanded);
        }
    }
    /** Changes descendants without changing the supplied node itself. */
    public static void expandAll(TreeItem<?> node, boolean expanded) {
        if (node != null) {
            for (var child : node.getChildren()) {
                child.setExpanded(expanded);
                expandAll(child, expanded);
            }
        }
    }
}
