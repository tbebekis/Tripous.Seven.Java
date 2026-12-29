/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletionStage;

import minierp.app.StartupMainWindow;
import minierp.desktop.common.MainWindow;
import tripous.CommandDef;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.Db;
import tripous.data.SqlStore;
import tripous.data.logging.DbLogListener;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.DesktopRegistryPacket;
import tripous.desktop.fx.DesktopSessionRegistry;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.TripousDesktopException;
import tripous.desktop.fx.Ui;
import tripous.logging.Logger;

/** Owns the local Mini ERP application lifetime and authenticated context. */
public final class AppHost {
    static SqlStore store;
    static AppHostCommands commands;
    private static StartupMainWindow startup;
    private static MainWindow mainWindow;
    private static DesktopSessionRegistry sessionRegistry;
    private static AppFormPagerHandler sideBarHandler;
    private static AppFormPagerHandler contentHandler;
    private static DbLogListener listener;
    private static UserContext commandContext;
    private static boolean openDashboard;

    //  ● Construction
    /** Prevents instantiation. */
    private AppHost() {
    }

    //  ● Startup
    /** Shows a dialog owner before attempting database access. */
    public static void start() throws IOException {
        Sys.setDebugMode(DevelopmentLogin.DEBUG_MODE);
        SysConfig.setAppName(DevelopmentLogin.APP_NAME);
        Logger.initialize();
        Sys.setUiLogProc(AppHost::log);
        Ui.setSupportedThemes(Ui.standardThemes());
        Ui.applyTheme(Ui.DARK_THEME);
        startup = new StartupMainWindow();
        Ui.setMainWindow(startup);
        startup.setOnShown(event -> Ui.post(new AppHostStartup(startup)::start));
        startup.show();
    }
    /** Starts database logging only after the system tables exist. */
    static void enableLogging(String connectionName) {
        listener = new DbLogListener(connectionName);
        listener.register();
        Logger.info("MiniErp", "Startup", "The system and Mini ERP schemas are ready.");
        Logger.flush();
    }
    /** Applies the signed-in user's display preferences. */
    static void signedIn(UserContext context, String theme, boolean dashboard) {
        openDashboard = dashboard;
        var user = context.currentUser();
        if (user.cultureCode() != null && !user.cultureCode().isBlank()) {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag(user.cultureCode()));
        }
        Ui.applyTheme(theme);
        commandContext = context;
        sessionRegistry = DesktopSessionRegistry.loadJson(DesktopRegistryPacket.exportLocalJson());
        try {
            mainWindow = new MainWindow();
        } catch (IOException failure) {
            throw new TripousDesktopException("Could not load the Mini ERP workspace.", failure);
        }
        commands = new AppHostCommands(context);
        var connection = Db.getDefaultConnectionInfo();
        mainWindow.updateSessionStatus(Sys.getReleaseVersion(AppHost.class),
                connection.name() + " · " + connection.dbServerType(), user.userName(),
                user.userLevel().toString(), user.cultureCode());
        mainWindow.configureUi(toolBarCommands(), AppHost::canExecute, AppHost::executeAsync,
                AppHostUI::initializeThemeSelector, AppHost::initializeUi);
        Ui.setMainWindow(mainWindow);
        mainWindow.show();
        startup.close();
        startup = null;
    }
    /** Connects the two pagers when the shared window first opens. */
    public static void initializeUi(AppFormPagerHandler sideBar, AppFormPagerHandler content) {
        if (sideBarHandler == null) {
            sideBarHandler = sideBar;
            contentHandler = content;
            showSideBarPages();
            if (openDashboard) {
                Ui.post(() -> {
                    if (contentHandler == content && mainWindow.isShowing()) {
                        DesktopExceptionHandler.observe(executeAsync("Dashboard"));
                    }
                });
            }
        }
    }
    /** Releases the session and database logging callbacks. */
    public static void stop() {
        if (listener != null) {
            Logger.flush();
            listener.unregister();
            listener = null;
        }
        Texts.setCurrent(null);
        openDashboard = false;
        commands = null;
        commandContext = null;
        sessionRegistry = null;
        mainWindow = null;
        sideBarHandler = null;
        contentHandler = null;
        store = null;
        startup = null;
    }

    //  ● Commands
    /** Displays the navigation tree for this session. */
    public static void showSideBarPages() {
        AppHostUI.showSideBarPages();
    }
    /** Reports whether the signed-in user can execute a command. */
    public static boolean canExecute(String name) {
        return commands != null && commands.canExecute(name);
    }
    /** Runs a command in the signed-in user's context. */
    public static CompletionStage<Object> executeAsync(String name) {
        return commands.executeAsync(name);
    }
    /** Returns the visible commands in toolbar order. */
    public static List<CommandDef> toolBarCommands() {
        return commands.toolBarCommands();
    }

    //  ● Application services
    /** Returns the dialog owner during startup. */
    public static StartupMainWindow startupMainWindow() {
        return startup;
    }
    /** Returns the authenticated workspace. */
    public static MainWindow mainWindow() {
        return mainWindow;
    }
    /** Returns the local SQL store. */
    public static SqlStore store() {
        return store;
    }
    /** Returns the session's desktop definitions. */
    static DesktopSessionRegistry sessionRegistry() {
        return sessionRegistry;
    }
    /** Returns the navigation pager. */
    public static AppFormPagerHandler sideBarHandler() {
        return sideBarHandler;
    }
    /** Returns the workspace pager. */
    public static AppFormPagerHandler contentHandler() {
        return contentHandler;
    }
    /** Returns the authenticated user and company for desktop commands. */
    public static UserContext commandContext() {
        return commandContext;
    }
    /** Forwards messages once the desktop log is available. */
    public static void log(String text) {
        if (LogBox.isInitialized()) {
            LogBox.appendLine(text);
        }
    }
}
