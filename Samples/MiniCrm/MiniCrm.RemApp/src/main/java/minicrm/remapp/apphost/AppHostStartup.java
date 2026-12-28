/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minicrm.remapp.apphost;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minicrm.remapp.StartupMainWindow;
import tripous.AppUser;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Strings;
import tripous.Sys;
import tripous.Texts;
import tripous.UserContext;
import tripous.UserLevel;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.desktop.fx.*;

/** Coordinates startup dialogs on JavaFX and delegates every database operation to the API. */
final class AppHostStartup {
    private final StartupMainWindow owner;
    private URI address;
    private boolean cancelled;
    private CompletableFuture<Void> logout;
    private String failureMessage = "Could not connect to the Mini CRM API.";

    //  ● Session cleanup
    /** Shares one bounded logout between startup failure and cancellation. */
    private CompletableFuture<Void> signOut() {
        if (logout == null)
            logout = AppHost.api() == null ? CompletableFuture.completedFuture(null) : AppHost.signOut();
        return logout;
    }

    //  ● Construction
    /** Associates all startup prompts with the first window. */
    AppHostStartup(StartupMainWindow owner) {
        this.owner = owner;
    }

    //  ● Connection
    /** Accepts localhost and literal loopback addresses without resolving arbitrary DNS names. */
    private boolean isLocal() {
        String host = address.getHost();
        if ("localhost".equalsIgnoreCase(host))
            return true;
        try {
            return InetAddress.ofLiteral(host).isLoopbackAddress();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
    /** Loads the trust store away from the application thread. */
    private static HttpClient transport(URI target) {
        try {
            var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10));
            DevelopmentLogin.configure(builder, target);
            return builder.build();
        } catch (IOException | GeneralSecurityException failure) {
            throw new IllegalStateException("Could not load the Mini CRM client trust store.", failure);
        }
    }
    /** Shares one ten-second network deadline between readiness and anonymous startup. */
    private CompletionStage<StartupInfo> connect(URI target) {
        owner.setStatus("Waiting to connect to the Mini CRM API…");
        AppHost.disconnect();
        return CompletableFuture.supplyAsync(() -> transport(target)).thenComposeAsync(client -> {
            if (cancelled) {
                client.shutdownNow();
                throw new CancellationException();
            }
            AppHost.useServer(client, target);
            var api = AppHost.api();
            return api.waitUntilReadyAsync(Duration.ofSeconds(10)).thenCompose(ignored -> api.getStartupInfo(false))
                    .toCompletableFuture().orTimeout(10, TimeUnit.SECONDS)
                    .whenComplete((info, failure) -> {
                        if (failure != null)
                            client.shutdownNow();
                    });
        }, Platform::runLater);
    }
    /** Starts a fresh login when the selected server changes. */
    private CompletionStage<Void> selectServer(URI selected) {
        failureMessage = "Could not connect to the Mini CRM API.";
        return AppHost.connectionSettings.connectAsync(owner, this::connect, selected, () -> cancelled)
                .thenComposeAsync(connection -> {
                    if (cancelled || connection == null)
                        return CompletableFuture.completedStage(null);
                    address = connection.address();
                    owner.setStatus("Connected to the Mini CRM API.");
                    return prepare(connection.result(), new LoginBoxData().setCanChangeServer(true));
                }, Platform::runLater);
    }

    //  ● Installation
    /** Follows the server's startup state and requires both local access and explicit permission. */
    private CompletionStage<Void> prepare(StartupInfo info, LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        if (info.step() == StartupStep.RequiresConnectionSetup && info.canSetUpDatabase() && isLocal())
            return database(info, login);
        if (info.step() == StartupStep.RequiresFirstRun && info.canCreateFirstAccount() && isLocal())
            return firstAccount(login);
        if (info.step() != StartupStep.RequiresLogin)
            return MessageBox.error("Complete first-run setup on the Mini CRM API host.", owner);
        login.setSupportedCultures(info.supportedCultures());
        login.setCultureCode(lastCulture(login.supportedCultures()));
        return DevelopmentLogin.signIn(AppHost.api(), address, login).handleAsync((accepted, failure) -> {
            if (failure != null)
                login.setMessage("Automatic sign-in was unavailable. Please enter your credentials.");
            return Boolean.TRUE.equals(accepted);
        }, Platform::runLater).thenCompose(accepted -> accepted ? finish(login) : promptLogin(login));
    }
    /** The path and connection test belong to the server even when both processes are local. */
    private CompletionStage<Void> database(StartupInfo info, LoginBoxData login) {
        failureMessage = "Could not prepare the Mini CRM database on the API host.";
        owner.setStatus("Database setup is required.");
        DbConnectionInfo connection;
        CompletionStage<Boolean> confirm;
        if (info.defaultDatabasePath() != null) {
            connection = new DbConnectionInfo();
            connection.setName(DbConfig.defaultConnectionName());
            connection.setDbServerType(DbServerType.Sqlite);
            connection.setConnectionString(connection.getConnectionStringAdapter()
                    .createConnectionString(null, info.defaultDatabasePath(), null, null));
            confirm = DbConnectionEditDialog.showModal(connection, owner, false);
        } else {
            connection = null;
            confirm = MessageBox.yesNo("Do you want to set up the configured database?", owner);
        }
        return confirm.thenComposeAsync(accepted -> {
            if (cancelled || !accepted)
                return CompletableFuture.completedStage(null);
            owner.setStatus("Preparing the demo database and schemas.");
            var api = AppHost.api();
            return api.setUpDatabase(connection).exceptionallyComposeAsync(error -> {
                var cause = error instanceof CompletionException ? error.getCause() : error;
                if (cancelled || !(cause instanceof IOException))
                    return CompletableFuture.failedStage(error);
                return MessageBox.error(failureMessage, owner);
            }, Platform::runLater).thenComposeAsync(ignored -> {
                if (cancelled)
                    return CompletableFuture.completedStage(null);
                // The server may have completed setup even if its response was lost.
                failureMessage = "Could not load startup information from the Mini CRM API.";
                return api.getStartupInfo(false).thenComposeAsync(next -> prepare(next, login), Platform::runLater);
            }, Platform::runLater);
        }, Platform::runLater);
    }
    /** A competing first account sends this client back through startup discovery. */
    private CompletionStage<Void> firstAccount(LoginBoxData login) {
        failureMessage = "Could not complete first-run setup on the Mini CRM API.";
        owner.setStatus("First-run setup is required.");
        return FirstRunDialog.showModal(owner).thenComposeAsync(data -> {
            if (cancelled || !data.result())
                return CompletableFuture.completedStage(null);
            login.setUserName(Strings.trim(data.userName()));
            try {
                var api = AppHost.api();
                return api.createFirstAccountAsync(login.userName(), data.fullName(), data.password())
                        .thenComposeAsync(ok -> ok ? finish(login) : api.getStartupInfo(false)
                                .thenComposeAsync(info -> prepare(info, login), Platform::runLater), Platform::runLater);
            } finally {
                data.setPassword(null);
            }
        }, Platform::runLater);
    }

    //  ● Authentication
    /** Restores only a language supported by this server. */
    private static String lastCulture(String[] supported) {
        try {
            String saved = Strings.trim(Files.readString(Sys.getAppFilePath("LoginCulture.txt")));
            for (String culture : supported) {
                if (culture.equalsIgnoreCase(saved))
                    return culture;
            }
        } catch (IOException | SecurityException ignored) {
            // The profile language is the default on first use.
        }
        return null;
    }
    /** An unavailable preference file must not prevent a successful sign-in. */
    private static void saveCulture(String culture) {
        try {
            var file = Sys.getAppFilePath("LoginCulture.txt");
            Files.createDirectories(file.getParent());
            Files.writeString(file, culture == null ? "" : culture);
        } catch (IOException | SecurityException failure) {
            Sys.logWarn("Could not save the selected login language.");
        }
    }
    /** Keeps retrying until the user signs in, changes servers or cancels. */
    private CompletionStage<Void> promptLogin(LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        owner.setStatus("Sign in to Mini CRM.");
        return LoginDialog.showModal(login, owner).thenComposeAsync(data -> {
            if (cancelled)
                return CompletableFuture.completedStage(null);
            if (data.changeServerRequested())
                return AppHost.connectionSettings.promptAsync(owner, address).thenComposeAsync(next ->
                        next == null ? promptLogin(login) : selectServer(next), Platform::runLater);
            if (!data.result())
                return CompletableFuture.completedStage(null);
            owner.setStatus("Signing in…");
            try {
                return AppHost.api().signInAsync(data.userName(), data.password(), data.cultureCode())
                        .handleAsync((accepted, failure) -> {
                            if (failure != null)
                                data.setMessage("Could not sign in to the Mini CRM API.");
                            else if (!accepted)
                                data.setMessage("Invalid user name or password.");
                            return Boolean.TRUE.equals(accepted);
                        }, Platform::runLater).thenCompose(accepted -> {
                            if (!accepted)
                                return promptLogin(data);
                            saveCulture(data.cultureCode());
                            return finish(data);
                        });
            } finally {
                data.setPassword(null);
            }
        }, Platform::runLater);
    }
    /** Verifies the authenticated state and reads the server's effective role and language. */
    private CompletionStage<Void> finish(LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        failureMessage = "Could not initialize the signed-in Mini CRM session.";
        owner.setStatus("Loading the Mini CRM session…");
        var api = AppHost.api();
        var ui = new AppHostUI(address);
        return api.getStartupInfo(true).thenComposeAsync(info -> {
            if (cancelled)
                throw new CancellationException();
            if (info.step() != StartupStep.Ready)
                throw new IllegalStateException("The API did not accept the signed-in session.");
            failureMessage = "Could not load the Mini CRM settings.";
            return ui.applyStartupSettings();
        }, Platform::runLater).thenComposeAsync(ignored -> {
            if (cancelled)
                throw new CancellationException();
            failureMessage = "Could not load the Mini CRM session profile.";
            return AppHost.operation("App.GetStringResources");
        }, Platform::runLater).thenComposeAsync(result -> {
            if (cancelled)
                return CompletableFuture.completedStage(null);
            Texts.setCurrent(new SessionLocalizer(result));
            var level = (String) result.get("UserLevel");
            var culture = (String) result.get("CultureCode");
            var user = AppUser.builder().userName(login.userName()).userLevel(UserLevel.valueOf(level))
                    .cultureCode(culture).isActive(true).build();
            owner.setStatus("Loading the desktop registry…");
            failureMessage = "Could not load the Mini CRM desktop registry.";
            return AppHost.operation("App.GetDesktopRegistry")
                    .thenApplyAsync(packet -> new AppHostCommands(new UserContext(user), packet, ui))
                    .thenAcceptAsync(commands -> {
                        if (cancelled)
                            return;
                        try {
                            AppHost.signedIn(address, login.userName(), level, culture, commands);
                        } catch (IOException failure) {
                            throw new CompletionException(failure);
                        }
                    }, Platform::runLater);
        }, Platform::runLater);
    }

    //  ● Lifetime
    /** Reports startup failures without displaying request bodies or connection credentials. */
    void start() {
        if (cancelled)
            return;
        selectServer(null).whenCompleteAsync((ignored, failure) -> {
            if (cancelled || !owner.isShowing())
                return;
            if (failure == null) {
                owner.close();
            } else {
                Sys.logWarn(failureMessage);
                var revocation = signOut();
                var message = MessageBox.error(failureMessage, owner).toCompletableFuture();
                CompletableFuture.allOf(revocation, message).whenCompleteAsync((result, error) -> owner.close(), Platform::runLater);
            }
        }, Platform::runLater);
    }
    /** Keeps JavaFX alive while the client revokes any session acquired during startup. */
    void cancel() {
        cancelled = true;
        var client = AppHost.api();
        boolean implicitExit = Platform.isImplicitExit();
        if (implicitExit)
            Platform.setImplicitExit(false);
        signOut().whenCompleteAsync((ignored, failure) -> {
            try {
                if (AppHost.api() == client)
                    AppHost.disconnect();
            } finally {
                if (implicitExit)
                    Platform.setImplicitExit(true);
            }
        }, Platform::runLater);
    }
}
