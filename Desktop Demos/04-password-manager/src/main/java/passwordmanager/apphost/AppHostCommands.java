/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.apphost;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Modality;
import passwordmanager.services.CredentialTransferService;
import passwordmanager.services.VaultService;
import tripous.CommandDef;
import tripous.CommandPlace;
import tripous.SysConfig;
import tripous.data.Db;
import tripous.desktop.fx.CommandRegistryExtensions;
import tripous.desktop.fx.ConfigDialog;
import tripous.desktop.fx.DataForm;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.DesktopRegistry;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.TripousDesktopException;

/** Defines the commands shared by the Password Manager menu, toolbar and sidebar. */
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
    /** Copies the generated value only on explicit request and keeps it out of the log. */
    private static CompletionStage<Void> generatePassword() {
        var content = new ClipboardContent();
        String password = VaultService.generatePassword();
        content.putString(password);
        boolean copied = Clipboard.getSystemClipboard().setContent(content);
        String message = copied ? "Generated password copied to clipboard:" : "Clipboard unavailable. Generated password:";
        return MessageBox.info(message + "\n" + password, AppHost.mainWindow());
    }
    /** Runs the file and database work while a modal progress dialog protects the workspace. */
    private static CompletionStage<Void> transfer(boolean importing) {
        var owner = AppHost.mainWindow();
        var wait = new PleaseWaitDialog(importing ? "Importing credentials…" : "Exporting credentials…");
        wait.initOwner(owner);
        wait.initModality(Modality.WINDOW_MODAL);
        wait.show();
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (importing) {
                    return "Encrypted credentials imported: " + CredentialTransferService.importCredentials(AppHost.store());
                }
                return "Encrypted credentials exported to:\n" + CredentialTransferService.export(AppHost.store());
            } catch (IOException | SQLException failure) {
                throw new CompletionException(failure);
            }
        }).handleAsync((message, failure) -> {
            wait.closeDialog();
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                return MessageBox.error(cause.getMessage(), owner);
            }
            if (importing) {
                AppHost.closePages(AppHost.contentHandler());
            }
            return MessageBox.info(message, owner);
        }, Platform::runLater).thenCompose(dialog -> dialog);
    }
    /** Obtains confirmation before replacing either table or discarding open edits. */
    private static CompletionStage<Void> importCredentials() {
        String prompt = "Import replaces all credentials and categories and closes open forms. "
                + "Unsaved edits will be lost. Continue?";
        return MessageBox.yesNo(prompt, AppHost.mainWindow()).thenComposeAsync(yes ->
                yes ? transfer(true) : CompletableFuture.completedStage(null), Platform::runLater);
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
        var credentials = commands.register("Credentials", "Credentials", "book_open.png", places,
                () -> showForm("Credential"));
        var categories = commands.register("Categories", "Categories", "folder.png", places,
                () -> showForm("Category"));
        var generate = commands.register("Generate Password", "Generate Password", "generate_ssl_certificate.png",
                places, context -> generatePassword());
        var export = commands.register("Export", "Export", "table_export.png", places, context -> transfer(false));
        var importCommand = commands.register("Import", "Import", "table_import.png", places, context -> importCredentials());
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
        var lock = commands.register("Lock", "Lock", "lock.png", places, context -> AppHostStartup.lockVault());
        var exit = commands.register("Exit", "Exit", "door_out.png", places, () -> AppHost.mainWindow().close());

        var general = commands.createGroup("General", "General", CommandPlace.TreeView,
                AppHost.commandContext, folder, settings, connection, toggle, clear, sql, lock, exit);
        var vault = commands.createGroup("Vault", "Vault", CommandPlace.TreeView,
                AppHost.commandContext, credentials, categories, generate, export, importCommand);
        var forms = new ArrayList<CommandDef>();
        for (var form : DesktopRegistry.forms()) {
            forms.add(CommandRegistryExtensions.registerDataFormCommand(commands, form, form.titleKey(),
                    "book_open.png", CommandPlace.TreeView, (command, user) -> showForm(command.definition().form())));
        }
        var modules = commands.createGroup("Modules", "Modules", CommandPlace.TreeView,
                AppHost.commandContext, forms.toArray(CommandDef[]::new));
        AppHost.menuCommands = List.of(general, vault, modules);
        AppHost.toolBarCommands = List.of(credentials, categories, generate, export, importCommand,
                folder, settings, connection, toggle, clear, sql, lock, exit);
    }
}
