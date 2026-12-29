/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.app.apphost;

import java.io.IOException;
import java.util.Locale;

import minierp.app.StartupMainWindow;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;
import tripous.UserContext;
import tripous.data.SqlStore;
import tripous.data.logging.DbLogListener;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.Ui;
import tripous.logging.Logger;

/** Owns the local Mini ERP application lifetime and authenticated context. */
public final class AppHost {
    static SqlStore store;
    private static StartupMainWindow startup;
    private static DbLogListener listener;
    private static UserContext commandContext;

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
    static void signedIn(UserContext context, String theme) {
        var user = context.currentUser();
        if (user.cultureCode() != null && !user.cultureCode().isBlank()) {
            Locale.setDefault(Locale.Category.DISPLAY, Locale.forLanguageTag(user.cultureCode()));
        }
        Ui.applyTheme(theme);
        commandContext = context;
        startup.setMessage("Signed in as " + user.userName());
    }
    /** Releases the session and database logging callbacks. */
    public static void stop() {
        if (listener != null) {
            Logger.flush();
            listener.unregister();
            listener = null;
        }
        Texts.setCurrent(null);
        commandContext = null;
        store = null;
        startup = null;
    }

    //  ● Application services
    /** Returns the dialog owner during startup. */
    public static StartupMainWindow startupMainWindow() {
        return startup;
    }
    /** Returns the local SQL store. */
    public static SqlStore store() {
        return store;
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
