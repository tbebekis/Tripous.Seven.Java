/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;

import minierp.remapp.StartupMainWindow;
import minierp.remapp.WebApiClient;
import tripous.Sys;
import tripous.SysConfig;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.RemoteConnectionSettings;
import tripous.desktop.fx.Ui;
import tripous.logging.FileLogListener;
import tripous.logging.Logger;

/** Owns the Mini ERP remote application's transport and startup services. */
public final class AppHost {
    static RemoteConnectionSettings connectionSettings;
    private static FileLogListener listener;
    private static HttpClient http;
    private static WebApiClient api;

    //  ● Diagnostics
    /** Forwards SQL and application diagnostics when the desktop log is available. */
    private static void log(String text) {
        if (LogBox.isInitialized())
            LogBox.appendLine(text);
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppHost() {
    }

    //  ● Startup
    /** Installs the owner before displaying any address prompts. */
    public static void start() throws IOException {
        Sys.setDebugMode(DevelopmentConnection.DEBUG_MODE);
        SysConfig.setAppName(DevelopmentConnection.APP_NAME);
        Logger.initialize();
        listener = new FileLogListener(null, "MiniErp.RemApp.log");
        Sys.setUiLogProc(AppHost::log);
        Ui.setSupportedThemes(Ui.standardThemes());
        Ui.applyTheme(Ui.DARK_THEME);
        connectionSettings = new RemoteConnectionSettings("https://localhost:8543/");
        var startup = new StartupMainWindow();
        var flow = new AppHostStartup(startup);
        startup.setOnHiding(event -> flow.cancel());
        startup.setOnShown(event -> Ui.post(flow::start));
        Ui.setMainWindow(startup);
        startup.show();
    }
    /** Installs the transport dedicated to one server address. */
    static WebApiClient useServer(HttpClient client, URI address) {
        http = client;
        api = new WebApiClient(client, address, AppHost::log);
        return api;
    }
    /** Returns the current remote client, if connected. */
    public static WebApiClient api() {
        return api;
    }

    //  ● Shutdown
    /** Stops outstanding requests without blocking JavaFX. */
    static void disconnect() {
        if (http != null)
            http.shutdownNow();
        http = null;
        api = null;
    }
    /** Releases network and logging services at the end of the application lifetime. */
    public static void stop() {
        disconnect();
        if (listener != null) {
            Logger.flush();
            listener.unregister();
            listener = null;
        }
        connectionSettings = null;
    }
}
