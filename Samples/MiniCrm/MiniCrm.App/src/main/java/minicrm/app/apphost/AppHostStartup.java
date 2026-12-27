/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.app.apphost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import javafx.application.Platform;
import javafx.stage.Modality;
import minicrm.app.AppDb;
import minicrm.app.StartupMainWindow;
import minicrm.lib.AppSettings;
import minicrm.lib.Registry;
import tripous.AppUser;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.data.SqlStores;
import tripous.data.SysStrResLocalizer;
import tripous.data.SystemSchema;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.LoginBoxData;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.Ui;

/** Coordinates database preparation and authentication on the startup window. */
final class AppHostStartup {
    private final StartupMainWindow owner;
    private final AppDb database = new AppDb();

    //  ● Background work
    /** Runs blocking work off the UI thread and resumes on JavaFX even on failure. */
    private <T> CompletionStage<T> run(String message, Callable<T> work) {
        var wait = new PleaseWaitDialog(message);
        wait.initOwner(owner);
        wait.initModality(Modality.WINDOW_MODAL);
        wait.show();
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.call();
            } catch (Exception failure) {
                throw new CompletionException(failure);
            }
        }).whenCompleteAsync((value, error) -> wait.closeDialog(), Platform::runLater);
    }

    //  ● Connection setup
    /** Sets the SQLite file using the provider's connection string adapter. */
    private static void setFile(DbConnectionInfo info, String path) {
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString(info.getConnectionStringAdapter().createConnectionString(null, path, null, null));
    }
    /** Loads saved connections and applies the optional process-local SQLite path. */
    private StartupStep loadConnections() throws IOException, SQLException {
        var folder = SysConfig.appFolderPath();
        if (folder.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(folder, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(folder);
        }
        Db.connections().load();
        String name = DbConfig.defaultConnectionName();
        String path = System.getenv("TRIPOUS_MINI_CRM_JAVA_CONNECTION");
        if (path != null && !path.isBlank()) {
            var info = new DbConnectionInfo();
            info.setName(name);
            setFile(info, path);
            Db.connections().remove(name);
            Db.connections().add(info);
        }
        var info = Db.connections().find(name);
        boolean setup = info == null || info.connectionString() == null || info.connectionString().isBlank();
        if (!setup) {
            var provider = info.getSqlProvider();
            setup = provider.canCreateDatabases() && !provider.databaseExists(info);
        }
        return StartupInfo.resolve(setup, null, false).step();
    }
    /** Keeps the registered connection intact until the operator accepts the draft. */
    private CompletionStage<Void> configure(StartupStep step) {
        if (step != StartupStep.RequiresConnectionSetup) {
            return prepare(false);
        }
        String name = DbConfig.defaultConnectionName();
        var current = Db.connections().find(name);
        var draft = new DbConnectionInfo();
        draft.setName(name);
        if (current != null) {
            draft.setDbServerType(current.dbServerType());
            draft.setConnectionString(current.connectionString());
            draft.setCommandTimeoutSeconds(current.commandTimeoutSeconds());
            draft.setTransactionIsolationLevel(current.transactionIsolationLevel());
        } else {
            draft.setDbServerType(DbServerType.Sqlite);
            draft.setCommandTimeoutSeconds(Db.settings().defaultCommandTimeoutSeconds());
        }
        if (draft.dbServerType() == DbServerType.Sqlite
                && (draft.connectionString() == null || draft.connectionString().isBlank())) {
            setFile(draft, Sys.getAppFilePath("mini-crm.db3").toString());
        }
        return DbConnectionEditDialog.showModal(draft, owner).thenCompose(accepted -> {
            if (!accepted) {
                return cancel();
            }
            draft.setName(name);
            Db.connections().remove(name);
            Db.connections().add(draft);
            return prepare(true);
        });
    }
    /** Replaces the connection file atomically, retaining the other named connections. */
    private static void saveConnections() throws IOException {
        var file = Sys.getAppFilePath(DbConfig.connectionsFileName());
        var temporary = Files.createTempFile(file.getParent(), "connections-", ".tmp");
        try {
            Db.connections().save(temporary);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    /** Establishes the database services before deciding which account dialog is needed. */
    private CompletionStage<Void> prepare(boolean save) {
        return run("Preparing the database and schemas.", () -> {
            var info = Db.getDefaultConnectionInfo();
            database.initialize(info);
            if (save) {
                saveConnections();
            }
            AppHost.enableLogging(info.name());
            AppHost.store = SqlStores.createDefaultSqlStore();
            Texts.setCurrent(new SysStrResLocalizer(AppHost.store));
            Registry.registerDescriptors();
            AppSettings.registerDesktopPreferences();
            DevelopmentLogin.registerSettings();
            return StartupInfo.resolve(false, database.getAccounts().hasUsers(), false).step();
        }).thenCompose(step -> {
            AppHostForms.registerForms();
            if (step == StartupStep.RequiresFirstRun) {
                return firstRun();
            }
            return run("Checking sign-in settings.", DevelopmentLogin::signIn).thenCompose(this::signIn);
        });
    }

    //  ● Authentication
    /** Creates the initial administrator only through the account service. */
    private CompletionStage<Void> firstRun() {
        return FirstRunDialog.showModal(owner).thenCompose(data -> {
            if (!data.result()) {
                data.setPassword(null);
                return cancel();
            }
            return run("Creating the first account.", () -> {
                try {
                    return database.getAccounts().createFirstAdministrator(data.userName(), data.fullName(), data.password());
                } finally {
                    data.setPassword(null);
                }
            }).thenCompose(this::signIn);
        });
    }
    /** Requests credentials when startup has not established a session. */
    private CompletionStage<Void> signIn(AppUser user) {
        if (user == null) {
            return login(new LoginBoxData().setSupportedCultures("en-US", "el-GR"), 3);
        }
        var context = new UserContext(user, SystemSchema.DEFAULT_COMPANY_ID);
        Ui.setSupportedThemes(Ui.standardThemes());
        return run("Loading preferences.", () -> Ui.getConfiguredTheme(context))
                .thenAccept(theme -> AppHost.signedIn(context, theme));
    }
    /** Preserves the user name and culture across attempts and clears each password. */
    private CompletionStage<Void> login(LoginBoxData login, int remaining) {
        if (remaining == 0) {
            return MessageBox.error("Sign-in failed after three attempts.", owner).thenCompose(ignored -> cancel());
        }
        return LoginDialog.showModal(login, owner).thenCompose(data -> {
            if (!data.result()) {
                data.setPassword(null);
                return cancel();
            }
            return run("Signing in.", () -> {
                try {
                    return database.getAccounts().authenticate(data.userName(), data.password(), data.cultureCode());
                } finally {
                    data.setPassword(null);
                }
            }).thenCompose(user -> user != null ? signIn(user)
                    : login(data.setMessage("Invalid user name or password."), remaining - 1));
        });
    }
    /** Lets the dialog finish closing before closing its owner on the next JavaFX turn. */
    private CompletionStage<Void> cancel() {
        return CompletableFuture.runAsync(owner::close, Platform::runLater);
    }

    //  ● Construction
    /** Uses one owner for every startup dialog. */
    AppHostStartup(StartupMainWindow owner) {
        this.owner = owner;
    }

    //  ● Startup
    /** Closes the application after a failed startup. */
    CompletionStage<Void> start() {
        return run("Loading database connections.", this::loadConnections)
                .thenCompose(this::configure)
                .exceptionallyCompose(error -> {
                    var cause = error instanceof CompletionException ? error.getCause() : error;
                    String message = cause instanceof SQLException ? "Database initialization or sign-in failed."
                            : cause instanceof IOException ? "Could not read or write the application settings."
                            : "Could not start Mini CRM (" + cause.getClass().getSimpleName() + ").";
                    return MessageBox.error(message, owner).thenCompose(ignored -> cancel());
                });
    }
}
