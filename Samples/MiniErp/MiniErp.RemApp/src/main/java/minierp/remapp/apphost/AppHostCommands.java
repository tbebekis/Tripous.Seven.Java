/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import minierp.desktop.common.AppDashboardForm;
import minierp.desktop.common.MainWindow;
import minierp.desktop.common.SelectViewForm;
import minierp.remapp.RemoteAppUsersForm;
import minierp.remapp.RemoteDataForm;
import minierp.remapp.RemoteDocumentForm;
import minierp.remapp.RemoteProductForm;
import minierp.remapp.RemoteReadModels;
import tripous.*;
import tripous.data.DbServerType;
import tripous.data.SelectViewDef;
import tripous.desktop.fx.*;

/** Resolves the session's desktop definitions without modifying the local registries. */
final class AppHostCommands {
    private final DesktopSessionRegistry desktop;
    private final SelectViewDef[] views;
    private final boolean openDashboard;
    private final DefList<CommandDef> definitions = new DefList<>(CommandDef.class);
    private final UserContext context;
    private final CommandRegistry registry = new CommandRegistry();
    private final List<CommandDef> toolbar = new ArrayList<>();
    private final List<CommandDef> menu = new ArrayList<>();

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
    /** Binds the shared forms to this session without consulting the local data registry. */
    private void registerQueries(AppHostForms forms) {
        var api = AppHost.api();
        AppDashboardForm.Source dashboard = () -> RemoteReadModels.dashboardAsync(api);
        definitions.add(registry.register("Dashboard", "Dashboard", "book_open.png", CommandPlace.TreeView,
                () -> forms.openQuery("Dashboard", Texts.L("Dashboard"), AppDashboardForm.class, dashboard))
                .setGroup("General"));
        for (var view : views) {
            if (!view.canAccess(context.currentUser()))
                continue;
            var command = registry.register(view.name(), view.titleKey(), "book_open.png", CommandPlace.TreeView, user -> {
                var source = new SelectViewForm.Source(view,
                        filters -> RemoteReadModels.selectViewAsync(api, view.name(), filters));
                forms.openQuery(view.name(), view.title(), SelectViewForm.class, source);
                return CompletableFuture.completedStage(null);
            }, view.securityLevel());
            definitions.add(command.setGroup("Views"));
        }
    }
    /** Binds only supported actions, using the permissions and placement supplied by the API. */
    private void register(MainWindow main, AppHostForms forms, AppHostUI ui) {
        registry.register(definitions.get("ShowAppFolder").setSync(false).setAsync(true), user -> main.showAppFolder());
        registry.register(definitions.get("ApplicationSettings"), user -> ui.showApplicationSettings(main));
        registry.register(definitions.get("ChangePassword"), user -> changePassword(main));
        registry.register(definitions.get("ToggleLog"), main::toggleLog);
        registry.register(definitions.get("ClearLog"), LogBox::clear);
        registry.register(definitions.get("ToggleCommands"), main::toggleLeftSidebar);
        registry.register(definitions.get("Logout"), () -> AppHost.close(main));
        var sql = definitions.find("LogSql");
        if (sql != null)
            registry.register(sql, user -> toggleSql());
        var resources = definitions.find("StringResources");
        if (resources != null)
            registry.register(resources, forms::openTranslations);
        var connection = definitions.find("ConnectionInfo");
        if (connection != null)
            registry.register(connection, user -> connectionInfo(main));
        var about = registry.register("About", "About", "emotion_question.png", CommandPlace.ToolBar,
                user -> TripousAboutDialog.showAsync(main, "Mini ERP Remote",
                        "Explore sales, purchases, inventory and accounting workflows.", AppHost.class));
        definitions.insertBefore("Logout", about.setGroup("General"));
        registerQueries(forms);
        for (var form : desktop.forms()) {
            var command = form.createShowCommand("book_open.png").setPlaceIn(CommandPlace.TreeView)
                    .setGroup(form.group()).setSync(false).setAsync(true);
            definitions.add(registry.register(command, user -> forms.open(form.name())));
        }
    }
    /** Places the main navigation groups first and the other groups in alphabetical order. */
    private static int groupOrder(String group) {
        return switch (group.toUpperCase(Locale.ROOT)) {
            case "GENERAL" -> 0;
            case "SYSTEM" -> 1;
            case "SETUP" -> 2;
            default -> 3;
        };
    }
    /** Filters both surfaces and keeps declaration order within each group after Exit. */
    private void buildNavigation(Iterable<CommandDef> definitions) {
        var order = Comparator.comparingInt(AppHostCommands::groupOrder).thenComparing(String.CASE_INSENSITIVE_ORDER);
        var groups = new TreeMap<String, List<CommandDef>>(order);
        for (var definition : definitions) {
            if (!registry.canAccess(definition.name(), context.currentUser())) {
                continue;
            }
            if (definition.placeIn().contains(CommandPlace.TreeView)) {
                var children = groups.computeIfAbsent(definition.group(), key -> new ArrayList<>());
                if ("Logout".equalsIgnoreCase(definition.name())) {
                    children.addFirst(definition);
                } else {
                    children.add(definition);
                }
            }
            if (definition.placeIn().contains(CommandPlace.ToolBar)) {
                toolbar.add(definition);
            }
        }
        groups.forEach((name, children) -> menu.add(registry.createGroup(name, name, CommandPlace.TreeView,
                context, children.toArray(CommandDef[]::new))));
    }

    //  ● Construction
    /** Restores the role, language and isolated definitions from the authenticated response. */
    AppHostCommands(String userName, Map<String, Object> packet) {
        var level = UserLevel.valueOf((String) packet.get("UserLevel"));
        context = new UserContext(AppUser.builder().userName(userName).userLevel(level)
                .cultureCode((String) packet.get("CultureCode")).isActive(true).build());
        openDashboard = Boolean.TRUE.equals(packet.get("OpenDashboard"));
        views = packet.get("SelectViews") == null ? new SelectViewDef[0]
                : Json.deserialize(Json.serialize(packet.get("SelectViews")), SelectViewDef[].class);
        desktop = DesktopSessionRegistry.loadJson(Json.serialize(packet.get("Registry")));
        for (var command : Json.deserialize(Json.serialize(packet.get("Commands")), CommandDef[].class))
            definitions.add(command);
        for (var form : desktop.forms()) {
            var module = desktop.findModule(form.module());
            var type = switch (module.name().toUpperCase(Locale.ROOT)) {
                case "PRODUCT" -> RemoteProductForm.class;
                case "SYSAPPUSERS" -> RemoteAppUsersForm.class;
                case "SYSLANG" -> SysLanguagesForm.class;
                default -> switch (module.table().name().toUpperCase(Locale.ROOT)) {
                    case "TRADE", "PAYMENT", "STOCKTRADE", "STOCKCOUNT", "JOURNALENTRY" -> RemoteDocumentForm.class;
                    default -> RemoteDataForm.class;
                };
            };
            form.setClassName(type.getName());
            var structure = module.factBoxes().find("Structure");
            if (structure != null)
                structure.setDesktopControlClassName(ItemStructureFactBoxControl.class.getName());
        }
    }

    //  ● Session
    /** Returns the authenticated identity shared by commands and form contexts. */
    UserContext context() {
        return context;
    }
    /** Resolves local form types and actions before the main window is displayed. */
    AppHostForms bind(MainWindow main, AppHostUI ui) {
        TypeStore.register(AppDashboardForm.class);
        TypeStore.register(SelectViewForm.class);
        TypeStore.register(RemoteDataForm.class);
        TypeStore.register(RemoteDocumentForm.class);
        TypeStore.register(RemoteProductForm.class);
        TypeStore.register(SysLanguagesForm.class);
        TypeStore.register(RemoteAppUsersForm.class);
        var forms = new AppHostForms(main, desktop, context);
        register(main, forms, ui);
        buildNavigation(definitions);
        return forms;
    }
    /** Returns the dashboard preference supplied with the authenticated registry. */
    boolean openDashboard() {
        return openDashboard;
    }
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
