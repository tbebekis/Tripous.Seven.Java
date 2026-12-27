/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import minicrm.lib.AppSettings;
import minicrm.lib.MiniCrmCommands;
import minicrm.lib.WebApiUserSessions;
import tripous.Command;
import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.CommandRegistry;
import tripous.UserContext;
import tripous.data.AppUserAccounts;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.desktop.fx.*;

/** Binds one user's local actions and builds the toolbar and grouped command tree. */
final class AppHostCommands {
    private final CommandRegistry registry = new CommandRegistry();
    private final List<CommandDef> menu = new ArrayList<>();
    private final List<CommandDef> toolbar = new ArrayList<>();
    private final UserContext context;

    //  ● Account and application settings
    /** Changes the local password and invalidates remote sessions in the same transaction. */
    private CompletionStage<Void> changePassword() {
        var owner = AppHost.mainWindow();
        return ChangePasswordDialog.showModal(context.currentUser().userName(), owner).thenCompose(dialog -> {
            if (!dialog.result()) {
                return CompletableFuture.completedFuture(null);
            }
            String current = dialog.currentPassword();
            String replacement = dialog.newPassword();
            return CompletableFuture.runAsync(() -> {
                var connection = Db.getDefaultConnectionInfo();
                var sessions = new WebApiUserSessions(connection);
                try {
                    new AppUserAccounts(connection).changePassword(context, current, replacement, sessions::revokeForUser);
                } catch (SQLException failure) {
                    throw new CompletionException(failure);
                }
            }).thenComposeAsync(ignored -> MessageBox.info("Password changed.", owner), Platform::runLater)
                    .exceptionallyComposeAsync(error -> {
                        var cause = error instanceof CompletionException ? error.getCause() : error;
                        return MessageBox.error(cause instanceof SQLException ? "Password change failed." : cause.getMessage(), owner);
                    }, Platform::runLater);
        });
    }
    /** Applies saved preferences only after the settings transaction succeeds. */
    private CompletionStage<Void> saveSettings(String changes) {
        var window = AppHost.mainWindow();
        return CompletableFuture.supplyAsync(() -> {
            try {
                AppSettings.saveJson(changes, context, true);
                return Ui.getConfiguredTheme(context);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }).thenAcceptAsync(window::setThemeSelection, Platform::runLater);
    }
    /** Opens the shared settings editor with the local settings included. */
    private CompletionStage<Void> showApplicationSettings(UserContext user) {
        var owner = AppHost.mainWindow();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return AppSettings.loadJson(user, true);
            } catch (SQLException failure) {
                throw new CompletionException(failure);
            }
        }).thenComposeAsync(text -> ConfigDialog.showJsonModal(text, this::saveSettings, owner), Platform::runLater);
    }

    //  ● Registration
    /** Attaches local actions to the shared command definitions. */
    private void registerCommands() {
        var definitions = MiniCrmCommands.create(true);
        var window = AppHost.mainWindow();
        var about = registry.register("About", "About", "emotion_question.png", CommandPlace.ToolBar,
                user -> TripousAboutDialog.showAsync(window, "Mini CRM", "Manage customers, contacts and activities.",
                        AppHost.class));
        definitions.insertBefore("Logout", about.setGroup("General"));
        definitions.get("ShowAppFolder").setSync(false).setAsync(true);
        registry.register(definitions.get("ShowAppFolder"), user -> window.showAppFolder());
        registry.register(definitions.get("ApplicationSettings"), this::showApplicationSettings);
        registry.register(Command.builder(definitions.get("ChangePassword"))
                .canExecuteFunc((command, user) -> user != null && user.currentUser() != null && user.currentUser().isActive())
                .executeAsyncFunc((command, user) -> changePassword().thenApply(ignored -> null)).build());
        var resources = definitions.get("StringResources");
        registry.register(Command.builder(resources).executeFunc((command, user) -> {
            var form = FormContext.create(ResourceTranslationsForm.class, FormDisplayMode.TabItem,
                    window, DbConfig.defaultConnectionName());
            form.setTitle(resources.title()).setUserContext(user);
            return AppHost.contentHandler().showAppForm(form);
        }).build());
        registry.register(definitions.get("ConnectionInfo"), user -> {
            var info = Db.getDefaultConnectionInfo();
            return DbConnectionEditDialog.showInfo(info.name(), info.dbServerType(), info.commandTimeoutSeconds(), window);
        });
        registry.register(definitions.get("ToggleLog"), window::toggleLog);
        registry.register(definitions.get("ClearLog"), LogBox::clear);
        registry.register(definitions.get("ToggleCommands"), window::toggleLeftSidebar);
        registry.register(definitions.get("LogSql"), user -> {
            var settings = Db.settings();
            settings.setLogSqlStatements(!settings.logSqlStatements());
            LogBox.appendLine("SQL Statements Logging is now: " + (settings.logSqlStatements() ? "ON" : "OFF") + ".");
            return CompletableFuture.completedFuture(null);
        });
        registry.register(definitions.get("Logout"), window::close);
        for (var form : AppHost.sessionRegistry().forms()) {
            var definition = CommandRegistryExtensions.registerDataFormCommand(registry, form, form.titleKey(),
                    "book_open.png", CommandPlace.TreeView, AppHostForms::showForm);
            definition.setGroup("System".equals(form.group()) || "Setup".equals(form.group()) ? form.group() : "CRM");
            definitions.add(definition);
        }
        buildNavigation(definitions);
    }
    /** Preserves declaration order and removes inaccessible commands from both surfaces. */
    private void buildNavigation(Iterable<CommandDef> definitions) {
        var groups = new LinkedHashMap<String, List<CommandDef>>();
        for (var definition : definitions) {
            if (!registry.canAccess(definition.name(), context.currentUser())) {
                continue;
            }
            if (definition.placeIn().contains(CommandPlace.TreeView)) {
                groups.computeIfAbsent(definition.group(), key -> new ArrayList<>()).add(definition);
            }
            if (definition.placeIn().contains(CommandPlace.ToolBar)) {
                toolbar.add(definition);
            }
        }
        groups.forEach((name, children) -> menu.add(registry.createGroup(name, name, CommandPlace.TreeView,
                context, children.toArray(CommandDef[]::new))));
    }

    //  ● Construction
    /** Registers the commands once the session registry and window are available. */
    AppHostCommands(UserContext context) {
        this.context = context;
        registerCommands();
    }

    //  ● Session
    /** Returns the grouped tree definitions. */
    List<CommandDef> menuCommands() {
        return List.copyOf(menu);
    }
    /** Returns the visible toolbar definitions. */
    List<CommandDef> toolBarCommands() {
        return List.copyOf(toolbar);
    }
    /** Rechecks access and current availability. */
    boolean canExecute(String name) {
        return registry.canExecute(name, context);
    }
    /** Executes either kind of command with the authenticated context. */
    CompletionStage<Object> executeAsync(String name) {
        return registry.executeAsync(name, context);
    }
}
