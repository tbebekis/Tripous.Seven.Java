/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minicrm.desktop.MainWindow;
import minicrm.remapp.StartupMainWindow;
import minicrm.remclient.WebApiClient;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;
import tripous.desktop.fx.AppFormPagerHandler;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.RemoteConnectionSettings;
import tripous.desktop.fx.Ui;
import tripous.logging.FileLogListener;
import tripous.logging.Logger;
import tripous.remoteops.RemoteClientType;
import tripous.remoteops.RemoteRequest;

/** Owns the remote Mini CRM windows, transport and signed-in session. */
public final class AppHost {
    static RemoteConnectionSettings connectionSettings;
    static AppFormPagerHandler contentPager;
    private static FileLogListener listener;
    private static StartupMainWindow startup;
    private static MainWindow mainWindow;
    private static HttpClient http;
    private static WebApiClient api;
    private static boolean signingOut;

    //  ● API transport
    /** Builds a desktop request for the active session. */
    private static CompletionStage<Map<String, Object>> send(String name, Map<String, Object> parameters) {
        var request = new RemoteRequest();
        request.setId(UUID.randomUUID().toString());
        request.setClientType(RemoteClientType.Desktop);
        request.setOperationName(name);
        parameters.forEach(request::setParam);
        return api.executeAsync(request);
    }
    /** Preserves the business error supplied by the API. */
    private static Map<String, Object> checked(Map<String, Object> result, String fallback) {
        if (!Boolean.TRUE.equals(result.get("IsSuccess")))
            throw new IllegalStateException(result.get("ErrorText") instanceof String message
                    && !message.isBlank() ? message : fallback);
        return result;
    }

    //  ● Construction
    /** Prevents instantiation. */
    private AppHost() {
    }

    //  ● Startup
    /** Installs the startup owner before opening connection or login dialogs. */
    public static void start() throws IOException {
        Sys.setDebugMode(DevelopmentLogin.DEBUG_MODE);
        SysConfig.setAppName(DevelopmentLogin.APP_NAME);
        Logger.initialize();
        listener = new FileLogListener(null, "MiniCrm.RemApp.log");
        Sys.setUiLogProc(AppHost::log);
        Ui.setSupportedThemes(Ui.standardThemes());
        Ui.applyTheme(Ui.DARK_THEME);
        connectionSettings = new RemoteConnectionSettings("https://localhost:8443/");
        startup = new StartupMainWindow();
        var flow = new AppHostStartup(startup);
        startup.setOnHiding(event -> flow.cancel());
        startup.setOnShown(event -> Ui.post(flow::start));
        Ui.setMainWindow(startup);
        startup.show();
    }
    /** Replaces the transport only when the user starts a new connection attempt. */
    static void useServer(HttpClient client, URI address) {
        disconnect();
        http = client;
        api = new WebApiClient(client, address, AppHost::log);
    }
    /** Releases outstanding HTTP work without waiting on the JavaFX thread. */
    static void disconnect() {
        if (http != null)
            http.shutdownNow();
        http = null;
        api = null;
        if (Texts.current() instanceof SessionLocalizer)
            Texts.setCurrent(null);
    }
    /** Sends a desktop operation and rejects business failures before consuming its result. */
    static CompletionStage<Map<String, Object>> operation(String name) {
        return operation(name, Map.of());
    }
    /** Attaches structured parameters before the client serializes the request. */
    static CompletionStage<Map<String, Object>> operation(String name, Map<String, Object> parameters) {
        return send(name, parameters).thenApply(result -> checked(result, "Could not execute " + name + "."));
    }
    /** Switches owners only after the new session has been accepted by the server. */
    static void signedIn(URI address, String user, String level, String culture,
                         AppHostCommands commands) throws IOException {
        var main = new MainWindow();
        main.setTitle("Mini CRM — " + user);
        main.updateSessionStatus(Sys.getReleaseVersion(AppHost.class), "https://" + address.getAuthority(),
                user, level, culture);
        commands.configure(main);
        connectionSettings.remember(address);
        main.setOnCloseRequest(event -> {
            event.consume();
            close();
        });
        mainWindow = main;
        Ui.setMainWindow(main);
        main.show();
        startup.setOnHiding(null);
        startup.close();
        startup = null;
    }

    //  ● Accounts
    /** Keeps transport and serialization details out of account dialogs and logs. */
    static CompletionStage<Void> accountOperation(String name, Map<String, Object> parameters) {
        return CompletableFuture.completedStage(name).thenCompose(operation -> send(operation, parameters))
                .handle((result, failure) -> {
                    if (failure != null)
                        throw new IllegalStateException("The account operation could not reach the API.");
                    checked(result, "The account operation failed.");
                    return null;
                });
    }
    /** Creates a standard user through the signed-in administrator's session. */
    public static CompletionStage<Void> createUser(String userName, String fullName, String password) {
        return accountOperation("AppUser.Create", Map.of(
                "UserName", userName, "FullName", fullName, "Password", password));
    }
    /** Asks the API to reset the selected account and revoke its sessions. */
    public static CompletionStage<Void> resetPassword(String userId, String password) {
        return accountOperation("AppUser.ResetPassword", Map.of("UserId", userId, "NewPassword", password));
    }

    //  ● Shutdown
    /** Allows at most three seconds for server revocation, including any token refresh. */
    static CompletableFuture<Void> signOut() {
        return api.signOutAsync().toCompletableFuture().orTimeout(3, TimeUnit.SECONDS).exceptionally(failure -> {
            Sys.logWarn("The Mini CRM API did not confirm logout.");
            return null;
        });
    }
    /** Confirms all pending input before disabling the workspace and revoking the session. */
    public static void close() {
        if (signingOut || mainWindow == null || !mainWindow.isShowing())
            return;
        signingOut = true;
        var owner = mainWindow;
        var answer = contentPager == null ? CompletableFuture.completedStage(true)
                : contentPager.confirmDiscardChangesAsync("Close Mini CRM Remote and discard unsaved changes?");
        DesktopExceptionHandler.observe(answer.whenCompleteAsync((yes, error) -> {
            if (!Boolean.TRUE.equals(yes)) {
                signingOut = false;
                return;
            }
            owner.getScene().getRoot().setDisable(true);
            signOut().whenCompleteAsync((ignored, failure) -> {
                disconnect();
                owner.close();
            }, Platform::runLater);
        }, Platform::runLater));
    }
    /** Detaches application services when the JavaFX lifetime ends. */
    public static void stop() {
        disconnect();
        if (listener != null) {
            Logger.flush();
            listener.unregister();
            listener = null;
        }
        connectionSettings = null;
        startup = null;
        mainWindow = null;
        contentPager = null;
        signingOut = false;
    }

    //  ● Services
    /** Returns the current remote session client. */
    public static WebApiClient api() {
        return api;
    }
    /** Returns the signed-in workspace. */
    public static MainWindow mainWindow() {
        return mainWindow;
    }
    /** Forwards diagnostics to the shared window once its log is available. */
    public static void log(String text) {
        if (LogBox.isInitialized())
            LogBox.appendLine(text);
    }
}
