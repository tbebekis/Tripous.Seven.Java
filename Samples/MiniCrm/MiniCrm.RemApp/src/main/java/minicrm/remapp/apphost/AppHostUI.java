/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.scene.control.ComboBox;
import minicrm.desktop.MainWindow;
import tripous.Json;
import tripous.Sys;
import tripous.data.ConfigDialogChanges;
import tripous.data.ConfigDialogPacket;
import tripous.data.ConfigScope;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

/** Coordinates the signed-in user's remote settings and the shared theme selector. */
final class AppHostUI {
    private final URI address;
    private String theme;
    private ComboBox<String> selector;
    private boolean editing;
    private boolean settingsSaved;
    private CompletionStage<Void> pendingTheme = CompletableFuture.completedStage(null);

    //  ● Settings packets
    /** Extracts the effective user preference without consulting local configuration. */
    private static String readTheme(String text) {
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
        throw new IllegalStateException("The API returned no user theme setting.");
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
    /** Refreshes the workspace only after the committed editor has closed. */
    private CompletionStage<Void> refreshSettings(MainWindow main) {
        if (!settingsSaved || !main.isShowing())
            return CompletableFuture.completedStage(null);
        return load().thenApply(AppHostUI::readTheme).thenAcceptAsync(value -> {
            if (main.isShowing()) {
                main.setThemeSelection(value);
                theme = value;
            }
        }, Platform::runLater).exceptionallyComposeAsync(error -> {
            Sys.logWarn("Could not reload or apply the saved Mini CRM settings.");
            return main.isShowing()
                    ? MessageBox.info("Settings saved. Sign in again to apply the changes.", main)
                    : CompletableFuture.completedStage(null);
        }, Platform::runLater);
    }
    /** Applies a toolbar choice only after the API confirms it. */
    private void changeTheme() {
        String next = selector.getValue();
        if (editing || selector.isDisabled() || next == null || next.equals(theme))
            return;
        selector.setDisable(true);
        var changes = new ConfigDialogChanges(ConfigScope.User, Map.of(Ui.THEME, next));
        pendingTheme = save(Json.serialize(changes)).handleAsync((ignored, error) -> {
            try {
                if (selector.getScene() == null || selector.getScene().getWindow() == null
                        || !selector.getScene().getWindow().isShowing() || selector.getScene().getRoot().isDisabled())
                    return null;
                if (error == null) {
                    theme = next;
                    Ui.applyTheme(theme);
                } else {
                    selector.setValue(theme);
                    DesktopExceptionHandler.observe(MessageBox.error("Could not save the selected theme.", selector));
                }
            } finally {
                selector.setDisable(editing);
            }
            return null;
        }, Platform::runLater);
        DesktopExceptionHandler.observe(pendingTheme);
    }

    //  ● Construction
    /** Keeps the current endpoint separate from the preference for the next sign-in. */
    AppHostUI(URI address) {
        this.address = address;
    }

    //  ● Workspace
    /** Applies the signed-in user's theme before creating the desktop. */
    CompletionStage<Void> applyStartupSettings() {
        return load().thenApply(AppHostUI::readTheme).thenAcceptAsync(value -> {
            theme = value;
            Ui.applyTheme(theme);
        }, Platform::runLater);
    }
    /** Wires the action after setting the initial selection. */
    void initializeThemeSelector(ComboBox<String> selector) {
        this.selector = selector;
        selector.getItems().setAll(Ui.supportedThemes());
        selector.setValue(theme);
        selector.setOnAction(event -> changeTheme());
    }
    /** Opens the latest settings and edits the next server address independently. */
    CompletionStage<Void> showApplicationSettings(MainWindow main) {
        if (editing)
            return CompletableFuture.completedStage(null);
        editing = true;
        selector.setDisable(true);
        settingsSaved = false;
        return pendingTheme.thenCompose(ignored -> load()).thenComposeAsync(text -> {
            if (!main.isShowing() || main.getScene().getRoot().isDisabled())
                return CompletableFuture.completedStage(null);
            return ConfigDialog.showJsonModal(text, changes -> save(changes)
                    .thenRunAsync(() -> settingsSaved = true, Platform::runLater), main,
                    dialog -> AppHost.connectionSettings.editAsync(dialog, address));
        }, Platform::runLater).thenComposeAsync(ignored -> refreshSettings(main), Platform::runLater)
                .whenCompleteAsync((ignored, error) -> {
                    editing = false;
                    selector.setDisable(false);
                }, Platform::runLater);
    }
}
