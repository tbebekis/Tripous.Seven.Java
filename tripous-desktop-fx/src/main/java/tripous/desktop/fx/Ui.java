/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.sql.SQLException;
import java.util.EnumSet;
import java.util.IllformedLocaleException;
import java.util.List;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Tab;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import tripous.Sys;
import tripous.UserContext;
import tripous.data.Config;
import tripous.data.ConfigScope;
import tripous.data.ConfigValueKind;
import tripous.data.DataRegistry;

/** Shared JavaFX services for desktop hosts, dialogs and controls. */
public final class Ui {
    public static final String THEME = "Ui.Theme";
    public static final String LANGUAGE = "Ui.Language";
    private static final Locale initialDisplayLocale = Locale.getDefault(Locale.Category.DISPLAY);
    public static final String DEFAULT_THEME = "Default";
    public static final String LIGHT_THEME = "Light";
    public static final String DARK_THEME = "Dark";
    public static final String SLATE_THEME = "Slate";
    public static final String FOREST_THEME = "Forest";
    public static final String COFFEE_THEME = "Coffee";
    private static final List<String> standardThemes = List.of(DEFAULT_THEME, LIGHT_THEME, DARK_THEME,
            SLATE_THEME, FOREST_THEME, COFFEE_THEME);
    private static volatile List<String> supportedThemes = List.of(DEFAULT_THEME);
    private static final UiGlobalSettings settings = new UiGlobalSettings();
    private static volatile String uiGlobalSettingsFileName = "UiGlobalSettings.json";
    private static Window mainWindow;
    private static PleaseWaitDialog waitDialog;

    static {
        if (Sys.uiLogProc() == null) {
            Sys.setUiLogProc(text -> {
                if (LogBox.isInitialized()) {
                    LogBox.appendLine(text);
                } else {
                    System.err.println(text);
                }
            });
        }
    }

    //  ● Private methods
    /** Changes only the JVM display language and preserves the previous locale for invalid input. */
    private static void applyLocalLanguage(String language) {
        if (language == null || language.isBlank()) {
            Locale.setDefault(Locale.Category.DISPLAY, initialDisplayLocale);
            return;
        }
        try {
            var locale = new Locale.Builder().setLanguageTag(language.strip()).build();
            if (!locale.getLanguage().isEmpty() && Locale.availableLocales().anyMatch(locale::equals)) {
                Locale.setDefault(Locale.Category.DISPLAY, locale);
                return;
            }
        } catch (IllformedLocaleException ignored) {
            // Report malformed and unavailable locales through the same desktop callback.
        }
        Sys.uiLog("The configured language '" + language + "' is not a recognized culture.");
    }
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

    //  ● Local language
    /** Registers and loads the system language for a desktop application without user accounts. */
    public static void initializeLocalLanguage() throws SQLException {
        var definition = DataRegistry.addConfigProperty(LANGUAGE);
        definition.setTitleKey("Language (culture code)");
        definition.setGroupName("Appearance");
        definition.setKind(ConfigValueKind.String);
        definition.setScopes(EnumSet.of(ConfigScope.System));
        definition.setApplyValueFunc((property, value) -> applyLocalLanguage(value));
        String language = Config.getValue(LANGUAGE);
        if (language != null && !language.isBlank()) {
            applyLocalLanguage(language);
        }
    }

    //  ● Themes
    /** Returns the six standard names in selector order. */
    public static List<String> standardThemes() {
        return standardThemes;
    }
    /** Returns the immutable set of names enabled by this host, initially Default only. */
    public static List<String> supportedThemes() {
        return supportedThemes;
    }
    /** Replaces the host's supported names, falling back to Default for an empty list. */
    public static void setSupportedThemes(List<String> value) {
        supportedThemes = value == null || value.isEmpty() ? List.of(DEFAULT_THEME) : List.copyOf(value);
    }
    /** Resolves a supported name without regard to case, falling back to Default. */
    public static String normalizeThemeName(String name) {
        for (String theme : supportedThemes) {
            if (theme.equalsIgnoreCase(name) && !theme.isBlank()) {
                return theme;
            }
        }
        return DEFAULT_THEME;
    }
    /** Applies a theme to open windows and future scenes on the JavaFX thread. */
    public static void applyTheme(String name) {
        AppForm.checkFxThread();
        UiThemes.apply(normalizeThemeName(name));
    }
    /** Registers the desktop appearance preference before the host reads configuration. */
    public static void registerThemeSetting(EnumSet<ConfigScope> scopes) {
        var definition = DataRegistry.addConfigProperty(THEME);
        definition.setTitleKey("Theme");
        definition.setGroupName("Appearance");
        definition.setKind(ConfigValueKind.String);
        definition.setScopes(scopes);
        definition.setDefaultValue(DARK_THEME);
    }
    /** Reads the application theme. */
    public static String getConfiguredTheme() throws SQLException {
        return getConfiguredTheme(null);
    }
    /** Returns a canonical standard name or Dark for unknown stored values. */
    public static String getConfiguredTheme(UserContext context) throws SQLException {
        String value = Config.getValue(THEME, context);
        for (String theme : standardThemes) {
            if (theme.equalsIgnoreCase(value)) {
                return theme;
            }
        }
        return DARK_THEME;
    }
    /** Persists and applies the application theme. */
    public static void saveConfiguredTheme(String theme) throws SQLException {
        saveConfiguredTheme(theme, null);
    }
    /** Persists the application or user preference before changing the display. */
    public static void saveConfiguredTheme(String theme, UserContext context) throws SQLException {
        AppForm.checkFxThread();
        if (context == null) {
            Config.setApplicationValue(THEME, theme);
        } else {
            Config.setValue(THEME, theme, ConfigScope.User, context);
        }
        applyTheme(theme);
    }
    /** Connects a selector to the application preference. */
    public static void initializeConfiguredThemeSelector(ComboBox<String> selector) throws SQLException {
        initializeConfiguredThemeSelector(selector, null);
    }
    /** Enables standard themes and binds the selector to this configuration context. */
    public static void initializeConfiguredThemeSelector(ComboBox<String> selector, UserContext context)
            throws SQLException {
        AppForm.checkFxThread();
        Objects.requireNonNull(selector, "selector");
        String theme = getConfiguredTheme(context);
        setSupportedThemes(standardThemes);
        UiThemes.initializeSelector(selector, context, theme);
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

    //  ● Diagnostics
    /** Writes debug text to the log box or to the console when no box is attached. */
    public static void debug(String text) {
        if (Sys.debugMode()) {
            if (LogBox.isInitialized()) {
                LogBox.appendLine(text);
            } else {
                System.err.println(text);
            }
        }
    }
    /** Includes the exception stack trace in debug output. */
    public static void debug(Throwable failure) {
        if (Sys.debugMode() && failure != null) {
            debug(LogBox.stackTrace(failure));
        }
    }

    //  ● Desktop notifications
    /** Displays a transient notification on the JavaFX thread. */
    public static DesktopNote note(String message, DesktopNoteType type) {
        return DesktopNote.show(message, type);
    }
    /** Displays an informational note. */
    public static DesktopNote infoNote(String message) {
        return note(message, DesktopNoteType.Information);
    }
    /** Displays a success note. */
    public static DesktopNote successNote(String message) {
        return note(message, DesktopNoteType.Success);
    }
    /** Displays a warning note. */
    public static DesktopNote warningNote(String message) {
        return note(message, DesktopNoteType.Warning);
    }
    /** Displays an error note. */
    public static DesktopNote errorNote(String message) {
        return note(message, DesktopNoteType.Error);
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
            Platform.runLater(() -> DesktopExceptionHandler.observe(action.get()));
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
    /** Creates a node with a five-pixel gap between its icon and caption. */
    public static <T> TreeNode<T> createTreeNode(String caption, FontWeight fontWeight, String iconFile, T value) {
        return createTreeNode(caption, fontWeight, iconFile, value, 5);
    }
    /** Creates a typed node for display by TreeNodeCell. */
    public static <T> TreeNode<T> createTreeNode(String caption, FontWeight fontWeight, String iconFile,
                                                 T value, double spacing) {
        return new TreeNode<>(caption, fontWeight, iconFile, value, spacing);
    }
    /** Creates a container without an associated value. */
    public static <T> TreeNode<T> createContainerNode(String caption) {
        return createContainerNode(caption, null);
    }
    /** Creates a container with its standard icon. */
    public static <T> TreeNode<T> createContainerNode(String caption, T value) {
        return createContainerNode(caption, value, "folder16.png");
    }
    /** Creates a container with a custom icon or no icon for a blank name. */
    public static <T> TreeNode<T> createContainerNode(String caption, T value, String iconFile) {
        return createContainerNode(caption, value, iconFile, 5);
    }
    /** Creates a container with custom icon spacing. */
    public static <T> TreeNode<T> createContainerNode(String caption, T value, String iconFile, double spacing) {
        return createTreeNode(caption, FontWeight.SEMI_BOLD, iconFile, value, spacing);
    }
    /** Creates a leaf without an associated value. */
    public static <T> TreeNode<T> createLeafNode(String caption) {
        return createLeafNode(caption, null);
    }
    /** Creates a leaf with its standard icon. */
    public static <T> TreeNode<T> createLeafNode(String caption, T value) {
        return createLeafNode(caption, value, "item16.png");
    }
    /** Creates a leaf with a custom icon or no icon for a blank name. */
    public static <T> TreeNode<T> createLeafNode(String caption, T value, String iconFile) {
        return createLeafNode(caption, value, iconFile, 5);
    }
    /** Creates a leaf with custom icon spacing. */
    public static <T> TreeNode<T> createLeafNode(String caption, T value, String iconFile, double spacing) {
        return createTreeNode(caption, FontWeight.NORMAL, iconFile, value, spacing);
    }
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
