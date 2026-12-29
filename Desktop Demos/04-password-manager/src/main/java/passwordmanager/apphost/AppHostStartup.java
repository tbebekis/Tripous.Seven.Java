/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.apphost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import passwordmanager.CreateMasterPasswordDialog;
import passwordmanager.MainWindow;
import passwordmanager.UnlockVaultDialog;
import passwordmanager.data.Registry;
import passwordmanager.services.VaultService;
import tripous.Sys;
import tripous.SysConfig;
import tripous.data.ConfigScope;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbServerType;
import tripous.data.SqlStores;
import tripous.data.SystemSchema;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;

/** Sequences database work and the two independent application windows. */
final class AppHostStartup {
    //  ● Database
    /** Creates the local SQLite connection only when the connection list is empty. */
    private static String loadConnectionStrings() {
        try {
            Files.createDirectories(SysConfig.appFolderPath());
            Db.connections().load();
            if (!Db.connections().list().isEmpty()) {
                return null;
            }
            var info = new DbConnectionInfo();
            info.setName(DbConfig.defaultConnectionName());
            info.setDbServerType(DbServerType.Sqlite);
            String path = Sys.getAppFilePath("password-manager.db3").toString();
            info.setConnectionString(info.getConnectionStringAdapter().createConnectionString(null, path, null, null));
            var file = Sys.getAppFilePath(DbConfig.connectionsFileName());
            var temporary = Files.createTempFile(file.getParent(), "connections-", ".tmp");
            try {
                var defaults = new DbConnections();
                defaults.add(info);
                defaults.save(temporary);
                // Keep any connections supplied while the default file was being prepared.
                Db.connections().load(file);
                if (!Db.connections().list().isEmpty()) {
                    return null;
                }
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                Db.connections().add(info);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return "A default SQLite connection has been created.\n\n" + info.connectionString();
        } catch (IOException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Provisions a missing database through the configured provider. */
    private static String createDatabase() {
        try {
            var info = Db.getDefaultConnectionInfo();
            var provider = info.getSqlProvider();
            if (!provider.databaseExists(info) && provider.canCreateDatabases() && provider.createDatabase(info)) {
                return "An empty database has been created.\n\n" + provider.getDatabaseName(info);
            }
            return null;
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Applies both schema histories before registering the modules and forms. */
    private static void initializeLibraries() {
        try {
            SystemSchema.register(DbConfig.defaultConnectionName()).execute();
            Registry.registerSchemas().execute();
            AppHost.store = SqlStores.createDefaultSqlStore();
            Registry.registerDescriptors();
            Ui.registerThemeSetting(EnumSet.of(ConfigScope.System));
            Ui.initializeLocalLanguage();
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }

    //  ● Windows
    /** Keeps first-run notices modal to the visible startup window. */
    private static CompletionStage<Void> showNotice(String message) {
        if (!AppHost.startupMainWindow().isShowing()) {
            return CompletableFuture.failedStage(new IllegalStateException("Startup window closed."));
        }
        return message == null ? CompletableFuture.completedFuture(null)
                : MessageBox.info(message, AppHost.startupMainWindow());
    }
    /** Checks the stored parameters before offering first-time setup. */
    private static boolean hasMasterPassword() {
        try {
            return VaultService.hasMasterPassword();
        } catch (SQLException failure) {
            throw new CompletionException(failure);
        }
    }
    /** Keeps one visible owner across creation, unlock and cancellation. */
    private static CompletionStage<Boolean> unlockVault(boolean existing) {
        var owner = AppHost.startupMainWindow();
        if (!owner.isShowing()) {
            return CompletableFuture.completedStage(false);
        }
        return existing ? UnlockVaultDialog.showModal(owner) : CreateMasterPasswordDialog.showModal(owner);
    }
    /** Creates a fresh workspace for every successful unlock. */
    private static void showMainWindow(boolean accepted) {
        if (!accepted || !AppHost.startupMainWindow().isShowing()) {
            VaultService.lock();
            AppHost.startupMainWindow().close();
            return;
        }
        try {
            if (AppHost.toolBarCommands == null) {
                AppHostCommands.registerCommands();
            }
            AppHost.mainWindow = new MainWindow();
            AppHost.mainWindow.setOnHidden(event -> AppHost.workspaceClosed());
            Ui.setMainWindow(AppHost.mainWindow);
            AppHost.mainWindow.show();
            AppHost.mainWindow.initializeUi();
            AppHost.startupMainWindow().hide();
        } catch (IOException | SQLException failure) {
            throw new TripousDesktopException(failure);
        }
    }
    /** Keeps the startup window available until the error is acknowledged. */
    private static CompletionStage<Void> startupFailed(Throwable failure) {
        VaultService.lock();
        if (AppHost.mainWindow != null) {
            AppHost.mainWindow.close();
        }
        var startup = AppHost.startupMainWindow();
        if (!startup.isShowing()) {
            return CompletableFuture.completedFuture(null);
        }
        Ui.setMainWindow(startup);
        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
        return MessageBox.error(cause.getMessage() == null ? cause.toString() : cause.getMessage(), startup)
                .whenCompleteAsync((ignored, error) -> startup.close(), Platform::runLater);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppHostStartup() {
    }

    //  ● Startup
    /** Runs file and database work off the UI thread and returns to JavaFX for each dialog. */
    static CompletionStage<Void> start() {
        if (!AppHost.startupMainWindow().isShowing()) {
            return CompletableFuture.completedFuture(null);
        }
        SysConfig.setAppName("Tripous.PasswordManager.Java");
        return CompletableFuture.supplyAsync(AppHostStartup::loadConnectionStrings)
                .thenComposeAsync(AppHostStartup::showNotice, Platform::runLater)
                .thenApplyAsync(ignored -> createDatabase())
                .thenComposeAsync(AppHostStartup::showNotice, Platform::runLater)
                .thenRunAsync(AppHostStartup::initializeLibraries)
                .thenApplyAsync(ignored -> hasMasterPassword())
                .thenComposeAsync(AppHostStartup::unlockVault, Platform::runLater)
                .thenAcceptAsync(AppHostStartup::showMainWindow, Platform::runLater)
                .exceptionallyComposeAsync(AppHostStartup::startupFailed, Platform::runLater);
    }
    /** Shows the startup owner before retiring the previous window and key. */
    static CompletionStage<Void> lockVault() {
        var previous = AppHost.mainWindow();
        VaultService.lock();
        AppHost.startupMainWindow().show();
        previous.close();
        return unlockVault(true)
                .thenAcceptAsync(AppHostStartup::showMainWindow, Platform::runLater)
                .exceptionallyComposeAsync(AppHostStartup::startupFailed, Platform::runLater);
    }
}
