/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package todo.apphost;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.desktop.fx.CommandRegistryExtensions;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DataFormAction;
import tripous.desktop.fx.DataFormContext;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.TripousDesktopException;

/** Defines the commands shared by the ToDo menu, toolbar and sidebar. */
final class AppHostCommands {
    //  ● Actions
    /** Opens the requested data form or selects its existing tab. */
    private static DataForm showForm(String name) {
        try {
            return AppHost.contentHandler().showDataForm(name);
        } catch (SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Opens the application's own data folder in the system file manager. */
    private static void showAppFolder() {
        try {
            var folder = Files.createDirectories(SysConfig.appFolderPath());
            if (System.getProperty("os.name").equalsIgnoreCase("Linux")) {
                // AWT's native GTK launcher can block indefinitely inside a JavaFX application.
                var opener = new ProcessBuilder("xdg-open", folder.toAbsolutePath().toString())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                if (!opener.waitFor(15, TimeUnit.SECONDS)) {
                    opener.destroy();
                    throw new IOException("Folder opener timed out.");
                }
                if (opener.exitValue() != 0) {
                    throw new IOException("xdg-open failed with exit code " + opener.exitValue());
                }
            } else {
                Desktop.getDesktop().open(folder.toFile());
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new TripousDesktopException(failure);
        } catch (IOException | UnsupportedOperationException failure) {
            throw new TripousDesktopException("Could not open " + SysConfig.appFolderPath(), failure);
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppHostCommands() {
    }

    //  ● Registration
    /** Builds General and Modules groups and the toolbar actions. */
    static void registerCommands() {
        var commands = AppHost.commands;
        var places = EnumSet.of(CommandPlace.TreeView, CommandPlace.ToolBar);
        var todo = commands.register("ToDo", "ToDo", "book_open.png", places, () -> showForm("TodoTask"));
        var modal = commands.register("ToDo Modal", "ToDo Modal", "application_go.png", places,
                context -> DataFormContext.showFormModal("TodoTask", DataFormAction.List, null, AppHost.mainWindow())
                        .thenAccept(result -> {}));
        var folder = commands.register("ShowAppFolder", "ShowAppFolder", "folder.png", places,
                context -> CompletableFuture.runAsync(AppHostCommands::showAppFolder));
        var settings = commands.register("Application Settings", "Application Settings", "setting_tools.png", places,
                context -> ConfigDialog.showApplicationSettings(AppHost.mainWindow()));
        var connection = commands.register("ConnectionInfo", "ConnectionInfo", "database_edit.png", places,
                context -> DbConnectionEditDialog.showModal(Db.getDefaultConnectionInfo(), AppHost.mainWindow())
                        .thenAccept(result -> {}));
        var toggle = commands.register("ToggleLog", "ToggleLog", "file_extension_log.png", places,
                () -> AppHost.mainWindow().toggleLog());
        var clear = commands.register("ClearLog", "ClearLog", "draw_eraser.png", places, LogBox::clear);
        var sql = commands.register("Log Sql", "Log Sql", "file_extension_log.png", places,
                () -> AppHost.mainWindow().toggleLogSqlStatements());
        sql.setToggle(true);
        var exit = commands.register("Exit", "Exit", "door_out.png", places, () -> AppHost.mainWindow().close());

        var general = commands.createGroup("General", "General", CommandPlace.TreeView,
                AppHost.commandContext, folder, settings, connection, toggle, clear, sql, exit);
        var forms = new ArrayList<CommandDef>();
        for (var form : DesktopRegistry.forms()) {
            forms.add(CommandRegistryExtensions.registerDataFormCommand(commands, form, form.titleKey(),
                    "book_open.png", CommandPlace.TreeView, (command, user) -> showForm(command.definition().form())));
        }
        var modules = commands.createGroup("Modules", "Modules", CommandPlace.TreeView,
                AppHost.commandContext, forms.toArray(CommandDef[]::new));
        AppHost.menuCommands = List.of(general, modules);
        AppHost.toolBarCommands = List.of(todo, modal, folder, settings, connection, toggle, clear, sql, exit);
    }
}
