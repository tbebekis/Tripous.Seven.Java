/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import minicrm.desktop.MainWindow;
import minicrm.remapp.RemoteAppUsersForm;
import tripous.*;
import tripous.data.DbServerType;
import tripous.desktop.fx.*;

/** Builds the remote workspace from the API's role-filtered desktop packet. */
final class AppHostCommands {
    private final DesktopSessionRegistry registry;
    private final DefList<CommandDef> definitions = new DefList<>(CommandDef.class);
    private final UserContext context;
    private final AppHostUI ui;
    private final RemAppCommandRegistry commands;

    //  ● Server actions
    /** Changes the signed-in user's password while retaining the initiating session. */
    private CompletionStage<Void> changePassword(MainWindow main) {
        return ChangePasswordDialog.showModal(context.currentUser().userName(), main).thenCompose(dialog -> {
            if (!dialog.result())
                return CompletableFuture.completedStage(null);
            return AppHost.accountOperation("AppUser.ChangePassword", Map.of(
                    "CurrentPassword", dialog.currentPassword(), "NewPassword", dialog.newPassword()))
                    .handle((ignored, failure) -> failure instanceof CompletionException ? failure.getCause() : failure)
                    .thenComposeAsync(error -> {
                        if (!main.isShowing() || main.getScene().getRoot().isDisabled())
                            return CompletableFuture.completedStage(null);
                        return error == null ? MessageBox.info(Texts.L("Password changed."), main)
                                : MessageBox.error(error.getMessage(), main);
                    }, Platform::runLater);
        });
    }
    /** Shows only the connection metadata returned by the API. */
    private CompletionStage<Void> connectionInfo(MainWindow main) {
        return AppHost.operation("App.ConnectionInfo").thenComposeAsync(result -> {
            if (!main.isShowing() || main.getScene().getRoot().isDisabled())
                return CompletableFuture.completedStage(null);
            return DbConnectionEditDialog.showInfo((String) result.get("Name"),
                    DbServerType.valueOf((String) result.get("Provider")),
                    ((Number) result.get("CommandTimeout")).intValue(), main);
        }, Platform::runLater);
    }
    /** Requests statement diagnostics only after the server confirms the new state. */
    private CompletionStage<Void> toggleSql() {
        var api = AppHost.api();
        return AppHost.operation("App.ToggleLogSql").thenAcceptAsync(result -> {
            boolean enabled = (boolean) result.get("Enabled");
            api.setIncludeSqlLog(enabled);
            AppHost.log("API SQL statement logging is now: " + (enabled ? "ON" : "OFF") + ".");
        }, Platform::runLater);
    }

    //  ● Navigation
    /** Binds local actions only to known commands and adds the desktop About dialog. */
    private void register(MainWindow main, AppHostForms forms) {
        commands.registerLocal(definitions.get("ShowAppFolder"), main::showAppFolder);
        commands.registerLocal(definitions.get("ApplicationSettings"), () -> ui.showApplicationSettings(main));
        commands.registerLocal(definitions.get("ChangePassword"), () -> changePassword(main));
        commands.registerLocal(definitions.get("ToggleLog"), main::toggleLog);
        commands.registerLocal(definitions.get("ClearLog"), LogBox::clear);
        commands.registerLocal(definitions.get("ToggleCommands"), main::toggleLeftSidebar);
        commands.registerLocal(definitions.get("Logout"), AppHost::close);
        if (definitions.find("StringResources") != null)
            commands.registerLocal(definitions.get("StringResources"), forms::openTranslations);
        if (definitions.find("ConnectionInfo") != null)
            commands.registerLocal(definitions.get("ConnectionInfo"), () -> connectionInfo(main));
        if (definitions.find("LogSql") != null)
            commands.registerLocal(definitions.get("LogSql"), this::toggleSql);
        var about = new CommandDef();
        about.setName("About");
        about.setTitleKey("About");
        about.setGroup("General").setPlaceIn(CommandPlace.ToolBar).setImageFileName("emotion_question.png");
        commands.registerLocal(about, () -> TripousAboutDialog.showAsync(main, "Mini CRM Remote",
                "Manage customers, contacts and activities.", AppHost.class));
        definitions.insertBefore("Logout", about);
        for (var form : registry.forms()) {
            definitions.add(commands.registerForm(form, forms));
        }
    }

    //  ● Construction
    /** Resolves definitions in isolation before publishing the authenticated window. */
    AppHostCommands(UserContext context, Map<String, Object> packet, AppHostUI ui) {
        this.ui = ui;
        this.context = context;
        commands = new RemAppCommandRegistry(context);
        registry = DesktopSessionRegistry.loadJson(Json.serialize(packet.get("Registry")));
        for (var definition : Json.deserialize(Json.serialize(packet.get("Commands")), CommandDef[].class))
            definitions.add(definition);
        var users = registry.findForm("SysAppUsers");
        if (users != null) {
            TypeStore.register(RemoteAppUsersForm.class);
            users.setClassName(RemoteAppUsersForm.class.getName());
        }
        var customer = registry.findModule("Customer");
        var structure = customer == null ? null : customer.factBoxes().find("Structure");
        if (structure != null)
            structure.setDesktopControlClassName(ItemStructureFactBoxControl.class.getName());
    }

    //  ● Workspace
    /** Preserves the API order within each group and places CRM last. */
    void configure(MainWindow main) {
        var forms = new AppHostForms(main, registry, context);
        register(main, forms);
        var toolbar = new ArrayList<CommandDef>();
        var groups = new LinkedHashMap<String, List<CommandDef>>();
        for (var definition : definitions) {
            if (!commands.canExecute(definition.name()))
                continue;
            if (definition.placeIn().contains(CommandPlace.ToolBar))
                toolbar.add(definition);
            if (definition.placeIn().contains(CommandPlace.TreeView)) {
                String group = definition.group();
                String key = groups.keySet().stream().filter(group::equalsIgnoreCase).findFirst().orElse(group);
                groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(definition);
            }
        }
        var menu = groups.entrySet().stream().sorted(Comparator.comparing(group -> "CRM".equalsIgnoreCase(group.getKey())))
                .map(group -> commands.createGroup(group.getKey(), group.getValue())).toList();
        main.configureUi(toolbar, commands::canExecute, commands::executeAsync, ui::initializeThemeSelector,
                (sidebar, content) -> {
                    AppHost.contentPager = content;
                    forms.setContent(content);
                    sidebar.showAppForm(CommandTreeViewForm.createFormContext(menu,
                            commands::canExecute, commands::executeAsync));
                });
    }
}
