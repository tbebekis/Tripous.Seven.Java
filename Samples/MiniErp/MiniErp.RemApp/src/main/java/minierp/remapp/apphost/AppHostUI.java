/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.scene.control.ComboBox;
import minierp.desktop.common.MainWindow;
import tripous.Json;
import tripous.Sys;
import tripous.data.ConfigDialogChanges;
import tripous.data.ConfigDialogPacket;
import tripous.data.ConfigScope;
import tripous.desktop.fx.CommandTreeViewForm;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

/** Coordinates the signed-in user's remote settings and the shared theme selector. */
final class AppHostUI {
    private final URI address;
    private String theme;
    private ComboBox<String> cboTheme;
    private boolean editing;
    private boolean settingsSaved;
    private CompletionStage<Void> pendingTheme = CompletableFuture.completedStage(null);

    //  ● Settings packets
    /** Extracts the effective user preference without consulting local configuration. */
    static String readTheme(String text) {
        var packet = Json.deserialize(text, ConfigDialogPacket.class);
        var entries = packet.scopes().get(ConfigScope.User);
        if (entries != null) {
            for (var entry : entries) {
                if (Ui.THEME.equalsIgnoreCase(entry.definition().name())) {
                    return Ui.standardThemes().stream().filter(name -> name.equalsIgnoreCase(entry.value()))
                            .findFirst().orElse(Ui.DARK_THEME);
                }
            }
        }
        return Ui.DARK_THEME;
    }
    /** Retains the complete packet for the JSON editor. */
    private static CompletionStage<String> load() {
        return AppHost.operation("Settings.Load").thenApply(result -> {
            if (!(result.get("Settings") instanceof Map<?, ?> settings))
                throw new IllegalStateException("The API returned no settings.");
            return Json.serialize(settings);
        });
    }
    /** Sends Changes as a nested JSON object. */
    private static CompletionStage<Void> save(String text) {
        return AppHost.operation("Settings.Save", Map.of("Changes", Json.deserialize(text, Object.class)))
                .thenAccept(ignored -> { });
    }
    /** Ignores asynchronous results during and after logout. */
    private static boolean active(MainWindow main) {
        return main.isShowing() && !main.getScene().getRoot().isDisabled();
    }
    /** Refreshes the workspace only after the committed editor has closed. */
    private CompletionStage<Void> refreshSettings(MainWindow main) {
        if (!settingsSaved || !active(main))
            return CompletableFuture.completedStage(null);
        return loadTheme().thenAcceptAsync(value -> {
            if (active(main)) {
                main.setThemeSelection(value);
                theme = value;
            }
        }, Platform::runLater).exceptionallyComposeAsync(error -> {
            Sys.logWarn("Could not reload or apply the saved Mini ERP settings.");
            return active(main)
                    ? MessageBox.info("Settings saved. Sign in again to apply the changes.", main)
                    : CompletableFuture.completedStage(null);
        }, Platform::runLater);
    }

    //  ● Theme selector
    /** Applies a toolbar choice only after the API confirms it. */
    private void changeTheme(MainWindow main) {
        String next = cboTheme.getValue();
        if (editing || cboTheme.isDisabled() || next == null || next.equals(theme))
            return;
        cboTheme.setDisable(true);
        var changes = new ConfigDialogChanges(ConfigScope.User, Map.of(Ui.THEME, next));
        pendingTheme = save(Json.serialize(changes)).handleAsync((ignored, error) -> {
            try {
                if (!active(main))
                    return null;
                if (error == null) {
                    applyTheme(next);
                } else {
                    cboTheme.setValue(theme);
                    DesktopExceptionHandler.observe(MessageBox.error("Could not save the selected theme.", cboTheme));
                }
            } finally {
                cboTheme.setDisable(editing);
            }
            return null;
        }, Platform::runLater);
        DesktopExceptionHandler.observe(pendingTheme);
    }
    /** Wires the action after setting the initial selection. */
    private void initializeThemeSelector(MainWindow main, ComboBox<String> cboTheme) {
        this.cboTheme = cboTheme;
        cboTheme.getItems().setAll(Ui.supportedThemes());
        cboTheme.setValue(theme);
        cboTheme.setOnAction(event -> changeTheme(main));
    }

    //  ● Construction
    /** Keeps the current endpoint separate from the preference for the next sign-in. */
    AppHostUI(URI address) {
        this.address = address;
    }

    //  ● Workspace
    /** Reads the effective theme before the registry is loaded. */
    static CompletionStage<String> loadTheme() {
        return load().thenApply(AppHostUI::readTheme);
    }
    /** Stores the accepted preference and applies it to the open windows. */
    void applyTheme(String value) {
        theme = value;
        Ui.applyTheme(theme);
    }
    /** Builds navigation from the same user context displayed in the status bar. */
    void configure(MainWindow main, AppHostCommands commands) {
        var user = commands.context().currentUser();
        main.updateSessionStatus(Sys.getReleaseVersion(AppHost.class), address.getAuthority(),
                user.userName(), user.userLevel().name(), user.cultureCode());
        var forms = commands.bind(main, this);
        main.configureUi(commands.toolBarCommands(), commands::canExecute, commands::executeAsync,
                selector -> initializeThemeSelector(main, selector), (sidebar, content) -> {
                    AppHost.contentPager = content;
                    forms.setContent(content);
                    sidebar.showAppForm(CommandTreeViewForm.createFormContext(commands.menuCommands(),
                            commands::canExecute, commands::executeAsync));
                    if (commands.openDashboard()) {
                        Platform.runLater(() -> {
                            if (active(main) && commands.canExecute("Dashboard"))
                                DesktopExceptionHandler.observe(commands.executeAsync("Dashboard"));
                        });
                    }
                });
    }
    /** Opens the latest settings and edits the next server address independently. */
    CompletionStage<Void> showApplicationSettings(MainWindow main) {
        if (editing)
            return CompletableFuture.completedStage(null);
        editing = true;
        cboTheme.setDisable(true);
        settingsSaved = false;
        return pendingTheme.thenCompose(ignored -> active(main) ? load() : CompletableFuture.completedStage(null))
                .thenComposeAsync(text -> {
                    if (text == null || !active(main))
                        return CompletableFuture.completedStage(null);
                    return ConfigDialog.showJsonModal(text, changes -> save(changes)
                            .thenRunAsync(() -> settingsSaved = true, Platform::runLater), main,
                            dialog -> AppHost.connectionSettings.editAsync(dialog, address));
                }, Platform::runLater).thenComposeAsync(ignored -> refreshSettings(main), Platform::runLater)
                .whenCompleteAsync((ignored, error) -> {
                    editing = false;
                    cboTheme.setDisable(false);
                }, Platform::runLater);
    }
}
