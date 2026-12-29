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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minierp.desktop.common.MainWindow;
import minierp.remapp.StartupMainWindow;
import minierp.remapp.WebApiClient;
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

/** Owns the Mini ERP remote application's transport and startup services. */
public final class AppHost {
    static RemoteConnectionSettings connectionSettings;
    static AppFormPagerHandler contentPager;
    private static FileLogListener listener;
    private static HttpClient http;
    private static WebApiClient api;
    private static CompletableFuture<Void> logout;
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

    //  ● Diagnostics
    /** Forwards SQL and application diagnostics when the desktop log is available. */
    static void log(String text) {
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

    /** Executes an application operation against the current session. */
    static CompletionStage<Map<String, Object>> operation(String name) {
        return operation(name, Map.of());
    }
    /** Attaches structured parameters and preserves validation messages from the API. */
    static CompletionStage<Map<String, Object>> operation(String name, Map<String, Object> parameters) {
        return send(name, parameters).thenApply(result -> checked(result, "Could not execute " + name + "."));
    }
    /** Transfers ownership only after the session definitions and commands are ready. */
    static void signedIn(StartupMainWindow startup, AppHostUI ui, AppHostCommands commands) throws IOException {
        var main = new MainWindow();
        main.setTitle("Mini ERP Remote");
        ui.configure(main, commands);
        main.setOnCloseRequest(event -> {
            event.consume();
            close(main);
        });
        // Stage.hide() and programmatic Stage.close() bypass the close request.
        main.setOnHiding(event -> {
            if (api != null)
                disconnectAfterLogout(CompletableFuture.completedFuture(true));
        });
        Ui.setMainWindow(main);
        try {
            main.show();
        } catch (RuntimeException failure) {
            Ui.setMainWindow(startup);
            throw failure;
        }
        startup.setOnHiding(null);
        startup.close();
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
    /** Confirms all pending input before disabling the workspace and revoking the session. */
    static void close(MainWindow owner) {
        if (signingOut || !owner.isShowing())
            return;
        signingOut = true;
        var answer = contentPager == null ? CompletableFuture.completedStage(true)
                : contentPager.confirmDiscardChangesAsync("Close Mini ERP Remote and discard unsaved changes?");
        DesktopExceptionHandler.observe(answer.whenCompleteAsync((yes, error) -> {
            if (!Boolean.TRUE.equals(yes)) {
                signingOut = false;
                return;
            }
            owner.getScene().getRoot().setDisable(true);
            signOut(CompletableFuture.completedFuture(true)).whenCompleteAsync((ignored, failure) -> {
                disconnect();
                owner.close();
            }, Platform::runLater);
        }, Platform::runLater));
    }
    /** Includes in-flight authentication in the three-second budget and revokes at most once. */
    static CompletableFuture<Void> signOut(CompletionStage<Boolean> authentication) {
        if (logout == null) {
            var client = api;
            if (authentication == null || client == null)
                return CompletableFuture.completedFuture(null);
            logout = authentication.handle((ok, failure) -> Boolean.TRUE.equals(ok))
                    .thenCompose(ok -> ok ? client.signOutAsync() : CompletableFuture.<Void>completedStage(null))
                    .toCompletableFuture().orTimeout(3, TimeUnit.SECONDS).exceptionally(failure -> {
                        Sys.logWarn("The Mini ERP API did not confirm logout.");
                        return null;
                    });
        }
        return logout;
    }
    /** Keeps JavaFX running while the last window's session is revoked. */
    static void disconnectAfterLogout(CompletionStage<Boolean> authentication) {
        var client = api;
        var pending = signOut(authentication);
        if (pending.isDone()) {
            disconnect();
            return;
        }
        boolean implicitExit = Platform.isImplicitExit();
        if (implicitExit)
            Platform.setImplicitExit(false);
        pending.thenRunAsync(() -> {
            try {
                if (api == client)
                    disconnect();
            } finally {
                if (implicitExit)
                    Platform.setImplicitExit(true);
            }
        }, Platform::runLater);
    }
    /** Stops outstanding requests without blocking JavaFX. */
    static void disconnect() {
        if (http != null)
            http.shutdownNow();
        http = null;
        api = null;
        if (Texts.current() instanceof SessionLocalizer)
            Texts.setCurrent(null);
        logout = null;
        contentPager = null;
        signingOut = false;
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
