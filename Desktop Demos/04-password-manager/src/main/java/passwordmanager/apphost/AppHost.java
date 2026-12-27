/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package passwordmanager.apphost;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import passwordmanager.MainWindow;
import passwordmanager.StartupMainWindow;
import passwordmanager.services.VaultService;
import tripous.CommandDef;
import tripous.CommandRegistry;
import tripous.Sys;
import tripous.UserContext;
import tripous.data.Config;
import tripous.data.SqlStore;
import tripous.desktop.fx.AppForm;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;

/** Holds the Password Manager application state and exposes its commands and startup sequence. */
public final class AppHost {
    static final CommandRegistry commands = new CommandRegistry();
    static final UserContext commandContext = new UserContext(null);
    static List<CommandDef> menuCommands;
    static List<CommandDef> toolBarCommands;
    static MainWindow mainWindow;
    static SqlStore store;
    private static StartupMainWindow startupMainWindow;
    private static AppFormPagerHandler sideBarHandler;
    private static AppFormPagerHandler contentHandler;

    //  ● Construction
    /** Prevents instantiation. */
    private AppHost() {
    }

    //  ● Startup
    /** Displays the first dialog owner before starting database work. */
    public static void start() throws IOException {
        Sys.setUiLogProc(AppHost::log);
        Ui.setSupportedThemes(Ui.standardThemes());
        Ui.applyTheme(Ui.DARK_THEME);
        startupMainWindow = new StartupMainWindow();
        Ui.setMainWindow(startupMainWindow);
        startupMainWindow.setOnShown(event -> {
            startupMainWindow.setOnShown(null);
            Ui.post(AppHostStartup::start);
        });
        startupMainWindow.show();
    }
    /** Connects the two page areas and optionally opens the credential list. */
    public static void initializeUi(AppFormPagerHandler sideBar, AppFormPagerHandler content) throws SQLException {
        if (sideBarHandler == null) {
            sideBarHandler = sideBar;
            contentHandler = content;
            showSideBarPages();
            if (Sys.toBoolean(Config.getValue("PasswordManager.AutoOpenCredentialList"))) {
                contentHandler.showDataForm("Credential");
            }
        }
    }
    /** Releases form subscriptions before the next vault session. */
    static void closePages(AppFormPagerHandler handler) {
        if (handler != null) {
            for (var tab : List.copyOf(handler.pager().getTabs())) {
                if (tab.getContent() instanceof AppForm form) {
                    form.closeForm();
                }
            }
        }
    }
    /** Drops references to the retired workspace on both Lock and Exit. */
    static void workspaceClosed() {
        VaultService.lock();
        mainWindow = null;
        Ui.setMainWindow(startupMainWindow);
        LogBox.shutdown();
        try {
            closePages(contentHandler);
            closePages(sideBarHandler);
        } finally {
            contentHandler = null;
            sideBarHandler = null;
        }
    }
    /** Appends messages once the log control is available. */
    public static void log(String text) {
        if (LogBox.isInitialized()) {
            LogBox.appendLine(text);
        }
    }

    //  ● Commands
    /** Shows the command tree. */
    public static void showSideBarPages() {
        AppHostUI.showSideBarPages();
    }
    /** Checks whether the current user can run a command. */
    public static boolean canExecute(String name) {
        return mainWindow != null && VaultService.isUnlocked() && commands.canExecute(name, commandContext);
    }
    /** Executes a named command on behalf of the current user. */
    public static CompletionStage<Object> executeAsync(String name) {
        if (!canExecute(name)) {
            return CompletableFuture.failedStage(new IllegalStateException("Command unavailable."));
        }
        return commands.executeAsync(name, commandContext);
    }

    //  ● Properties
    /** Returns the window that owns startup dialogs. */
    public static StartupMainWindow startupMainWindow() {
        return startupMainWindow;
    }
    /** Returns the independent main window after initialization. */
    public static MainWindow mainWindow() {
        return mainWindow;
    }
    /** Returns the application's default store. */
    public static SqlStore store() {
        return store;
    }
    /** Returns the command tree pager. */
    public static AppFormPagerHandler sideBarHandler() {
        return sideBarHandler;
    }
    /** Returns the data form pager. */
    public static AppFormPagerHandler contentHandler() {
        return contentHandler;
    }
    /** Returns the commands in toolbar order. */
    public static List<CommandDef> toolBarCommands() {
        return toolBarCommands;
    }
}
