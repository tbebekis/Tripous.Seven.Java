/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.stage.Modality;
import javafx.stage.Stage;
import minierp.app.StartupMainWindow;
import minierp.desktop.DesktopFormRegistry;
import minierp.lib.AppSettings;
import minierp.lib.Registry;
import minierp.lib.SampleData;
import tripous.AppUser;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Strings;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.AppUserAccounts;
import tripous.data.DataTableDef;
import tripous.data.Config;
import tripous.data.Db;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbConnections;
import tripous.data.DbServerType;
import tripous.data.SqlParams;
import tripous.data.SqlStores;
import tripous.data.SysStrResLocalizer;
import tripous.data.SystemSchema;
import tripous.desktop.fx.DbConnectionEditDialog;
import tripous.desktop.fx.FirstRunDialog;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.LoginBoxData;
import tripous.desktop.fx.LoginDialog;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.PleaseWaitDialog;
import tripous.desktop.fx.Ui;
import tripous.samples.DesktopDemo;

/** Coordinates database preparation and authentication on the startup window. */
final class AppHostStartup {
    private static final Pattern sensitive = Pattern.compile(
            "(?i)jdbc:|://[^/\\s]*@|\\b(?:password|passwd|pwd|token|secret|authorization|credentials?)\\b"
            + "|(?:user(?:[ _-]?(?:name|id))?|uid|access[ _-]?token|api[ _-]?key|connection[ _-]?string"
            + "|password|secret|token)[\"']?\\s*[:=]|\\b(?:for user|login failed for)\\s");
    private final StartupMainWindow owner;
    private boolean desktopDemo;
    private AppUserAccounts accounts;

    //  ● Background work
    /** Runs blocking work off the UI thread and resumes on JavaFX even on failure. */
    private <T> CompletionStage<T> run(String message, Callable<T> work) {
        return run(owner, message, work);
    }
    /** Keeps the progress dialog attached to the window that started the operation. */
    private static <T> CompletionStage<T> run(Stage owner, String message, Callable<T> work) {
        var wait = new PleaseWaitDialog(message);
        wait.initOwner(owner);
        wait.initModality(Modality.WINDOW_MODAL);
        wait.show();
        return background(work).whenCompleteAsync((value, error) -> wait.closeDialog(), Platform::runLater);
    }
    /** Performs database work without holding the JavaFX thread. */
    private static <T> CompletionStage<T> background(Callable<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.call();
            } catch (Exception failure) {
                throw new CompletionException(failure);
            }
        });
    }

    //  ● Connection setup
    /** Sets the SQLite file using the provider's connection string adapter. */
    private static void setFile(DbConnectionInfo info, String path) {
        info.setDbServerType(DbServerType.Sqlite);
        info.setConnectionString(info.getConnectionStringAdapter().createConnectionString(null, path, null, null));
    }
    /** Uses only the local SQLite file in demo mode and preserves normal connection selection otherwise. */
    private StartupStep loadConnections() throws IOException, SQLException {
        desktopDemo = DesktopDemo.isEnabled(AppHost.class);
        if (desktopDemo) {
            SysConfig.setAppName("Tripous.MiniErp.Java.Demo");
        }
        var folder = SysConfig.appFolderPath();
        if (folder.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(folder, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(folder);
        }
        String name = DbConfig.defaultConnectionName();
        if (desktopDemo) {
            var local = new DbConnectionInfo();
            local.setName(name);
            setFile(local, folder.resolve("mini-erp.db3").toString());
            Db.connections().remove(name);
            Db.connections().add(local);
            return StartupStep.PreparingDatabase;
        }
        Db.connections().load();
        String path = System.getenv("TRIPOUS_MINI_ERP_JAVA_CONNECTION");
        if (!Strings.isBlank(path)) {
            var info = new DbConnectionInfo();
            info.setName(name);
            setFile(info, path);
            Db.connections().remove(name);
            Db.connections().add(info);
        }
        var info = Db.connections().find(name);
        boolean setup = info == null || Strings.isBlank(info.connectionString());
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
                && Strings.isBlank(draft.connectionString())) {
            setFile(draft, Sys.getAppFilePath("mini-erp.db3").toString());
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
    /** Merges the accepted connection into the latest file without changing the running session. */
    private static void saveConnection(DbConnectionInfo info) throws IOException {
        var file = Sys.getAppFilePath(DbConfig.connectionsFileName());
        var saved = new DbConnections();
        saved.load(file);
        saved.remove(info.name());
        saved.add(info);
        var temporary = Files.createTempFile(file.getParent(), "connections-", ".tmp");
        try {
            saved.save(temporary);
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    /** Establishes the database services before deciding which account dialog is needed. */
    private CompletionStage<Void> prepare(boolean save) {
        return run("Preparing the database and schemas.", () -> {
            var info = Db.getDefaultConnectionInfo();
            var provider = info.getSqlProvider();
            if (provider.canCreateDatabases() && !provider.databaseExists(info)) {
                provider.createDatabase(info);
            }
            provider.ensureConnection(info);
            SystemSchema.register(info.name()).execute();
            Registry.registerSchemas(info.name()).execute();
            accounts = new AppUserAccounts(info);
            if (desktopDemo) {
                prepareDemoData(info);
            }
            if (save) {
                saveConnection(info);
            }
            AppHost.enableLogging(info.name());
            AppHost.store = SqlStores.createDefaultSqlStore();
            Texts.setCurrent(new SysStrResLocalizer(AppHost.store));
            Registry.registerDescriptors();
            AppSettings.registerDesktopPreferences();
            return StartupInfo.resolve(false, accounts.hasUsers(), false).step();
        }).thenCompose(step -> {
            DesktopFormRegistry.registerForms();
            if (step == StartupStep.RequiresFirstRun) {
                return firstRun();
            }
            if (desktopDemo) {
                return signIn(null);
            }
            return run("Checking sign-in settings.", DevelopmentLogin::signIn).thenCompose(this::signIn);
        });
    }
    /** Resumes an interrupted installation using an active God account without resetting its password. */
    private void prepareDemoData(DbConnectionInfo info) throws SQLException {
        if (!SampleData.isPending(info)) {
            return;
        }
        String userId;
        if (!accounts.hasUsers()) {
            userId = accounts.createFirstAdministrator("admin", "Demo Administrator", "tripous").id();
        } else {
            String table = DbConfig.sysAppUserTableName();
            DataTableDef.validateIdentifier(table);
            var store = SqlStores.createDefaultSqlStore();
            userId = store.stringResult("select Id from " + table
                    + " where UserLevelId = :Level and IsActive <> 0 order by UserName", null,
                    new SqlParams().add("Level", UserLevel.God.value()));
            if (Strings.isBlank(userId)) {
                throw new IllegalStateException("The demo database needs an active administrator to install its sample data.");
            }
        }
        SampleData.load(info, userId);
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
                    return accounts.createFirstAdministrator(data.userName(), data.fullName(), data.password());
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
        record Preferences(String theme, boolean dashboard) {
        }
        return run("Loading preferences.", () -> new Preferences(Ui.getConfiguredTheme(context),
                Boolean.parseBoolean(Strings.trim(Config.getValue(AppSettings.OpenDashboardOnStartup, context)))))
                .thenAccept(settings -> {
                    AppHost.signedIn(context, settings.theme(), settings.dashboard());
                    if (!desktopDemo) {
                        var window = AppHost.mainWindow();
                        var connection = Db.getDefaultConnectionInfo();
                        Ui.post(() -> offerSampleData(window, connection, user));
                    }
                });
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
                    return accounts.authenticate(data.userName(), data.password(), data.cultureCode());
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

    //  ● Optional sample data
    /** Offers only pending versions after the workspace opens. Declining leaves the version marker unchanged. */
    private static CompletionStage<Void> offerSampleData(Stage window, DbConnectionInfo connection, AppUser user) {
        if (!window.isShowing()) {
            return CompletableFuture.completedStage(null);
        }
        return background(() -> SampleData.getPendingVersions(connection)).thenComposeAsync(pending -> {
            if (pending.length == 0 || !window.isShowing()) {
                return CompletableFuture.<Void>completedStage(null);
            }
            String versions = Arrays.stream(pending).mapToObj(Integer::toString).collect(Collectors.joining("\n"));
            String missing = Texts.L("MissingSampleDataVersions", "The following versions of sample data are not added to the database yet.");
            String confirm = Texts.L("ConfirmAddSampleDataVersions", "Do you want to add those versions of sample data to the database?");
            // Let JavaFX finish hiding the question before opening a second modal window.
            return MessageBox.yesNo(missing + "\n\n" + versions + "\n\n" + confirm, window).thenComposeAsync(yes -> {
                if (!yes || !window.isShowing()) {
                    return CompletableFuture.completedStage(null);
                }
                return installSampleData(window, connection, user);
            }, Platform::runLater);
        }, Platform::runLater).exceptionallyComposeAsync(error -> {
            String message = startupMessage(error);
            LogBox.appendLine(message);
            return window.isShowing() ? MessageBox.error(message, window) : CompletableFuture.completedStage(null);
        }, Platform::runLater);
    }
    /** Installs all pending versions atomically and requests a restart only after a successful commit. */
    private static CompletionStage<Void> installSampleData(Stage window, DbConnectionInfo connection, AppUser user) {
        String progress = Texts.L("AddingSampleDataPleaseWait", "Adding sample data. Please wait...");
        LogBox.appendLine(progress);
        return run(window, progress, () -> {
            SampleData.load(connection, user.id());
            return null;
        }).thenCompose(ignored -> {
            if (!window.isShowing()) {
                return CompletableFuture.completedStage(null);
            }
            String message = Texts.L("Done", "DONE") + ".\n\n" + Texts.L("ApplicationWillTerminateRestart",
                    "The application will now terminate. Please restart the application.");
            LogBox.appendLine(message);
            // Close the owner on a separate event turn after the native dialog has been released.
            return MessageBox.info(message, window).thenRunAsync(() -> {
                if (window.isShowing()) {
                    window.close();
                }
            }, Platform::runLater);
        });
    }

    //  ● Startup diagnostics
    /** Some drivers echo a connection value without its property name. */
    private static boolean containsCredential(String text) {
        var info = Db.connections().find(DbConfig.defaultConnectionName());
        if (info == null || Strings.isBlank(info.connectionString())) {
            return false;
        }
        try {
            var properties = info.jdbcConnectionSettings().properties();
            String password = properties.getProperty("password", "");
            String user = properties.getProperty("user", "");
            return (!password.isEmpty() && text.contains(password)) || (!user.isEmpty() && text.contains(user));
        } catch (RuntimeException invalidSettings) {
            // A malformed connection cannot be safely inspected.
            return true;
        }
    }
    /** Withholds the entire message when it could contain quoted or multiline credentials. */
    private static String safeMessage(Throwable error) {
        String text = error.getMessage();
        if (text == null || text.isBlank()) {
            return error.getClass().getSimpleName();
        }
        if (sensitive.matcher(text).find() || containsCredential(text)) {
            return error.getClass().getSimpleName() + " (sensitive details omitted)";
        }
        return text;
    }
    /** Formats frames separately so nested exceptions cannot reintroduce raw messages. */
    private static void appendTrace(StringBuilder result, Throwable error, Set<Throwable> visited) {
        if (!visited.add(error)) {
            result.append("[circular or repeated exception]\n");
            return;
        }
        result.append(error.getClass().getName()).append(": ").append(safeMessage(error)).append('\n');
        for (var frame : error.getStackTrace()) {
            result.append("\tat ").append(frame).append('\n');
        }
        for (var suppressed : error.getSuppressed()) {
            result.append("Suppressed: ");
            appendTrace(result, suppressed, visited);
        }
        if (error.getCause() != null) {
            result.append("Caused by: ");
            appendTrace(result, error.getCause(), visited);
        }
    }
    /** Unwraps background failures and includes the complete trace only in development. */
    static String startupMessage(Throwable error) {
        while (error instanceof CompletionException && error.getCause() != null) {
            error = error.getCause();
        }
        if (!Sys.debugMode()) {
            return safeMessage(error);
        }
        var result = new StringBuilder();
        appendTrace(result, error, Collections.newSetFromMap(new IdentityHashMap<>()));
        return result.toString().stripTrailing();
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
                .exceptionallyCompose(error -> MessageBox.error(startupMessage(error), owner)
                        .thenCompose(ignored -> cancel()));
    }
}
