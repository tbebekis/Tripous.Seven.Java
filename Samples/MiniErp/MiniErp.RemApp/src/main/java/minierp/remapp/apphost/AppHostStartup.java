/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package minierp.remapp.apphost;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minierp.remapp.StartupMainWindow;
import tripous.StartupInfo;
import tripous.StartupStep;
import tripous.Strings;
import tripous.Sys;
import tripous.data.DbConfig;
import tripous.data.DbConnectionInfo;
import tripous.data.DbServerType;
import tripous.desktop.fx.*;

/** Coordinates connection, installation and interactive sign-in on JavaFX. */
final class AppHostStartup {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private final StartupMainWindow owner;
    private CompletableFuture<Void> readiness;
    private URI address;
    private String failureMessage;
    private CompletionStage<Boolean> authentication;
    private CompletableFuture<Void> logout;
    private boolean signedIn;
    private boolean cancelled;

    //  ● Connection
    /** Loads the trust store away from the JavaFX thread. */
    private static HttpClient transport(URI target) {
        try {
            var builder = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NEVER);
            DevelopmentConnection.configure(builder, target);
            return builder.build();
        } catch (IOException | GeneralSecurityException failure) {
            throw new IllegalStateException("Could not load the Mini ERP client trust store.", failure);
        }
    }
    /** Shares one deadline between readiness and anonymous startup information. */
    private CompletionStage<StartupInfo> connect(URI target) {
        owner.setStatus("Waiting to connect to the Mini ERP Web API…");
        AppHost.disconnect();
        return CompletableFuture.supplyAsync(() -> transport(target)).thenComposeAsync(client -> {
            if (cancelled) {
                client.shutdownNow();
                throw new CancellationException();
            }
            var api = AppHost.useServer(client, target);
            readiness = api.waitUntilReadyAsync(TIMEOUT).toCompletableFuture();
            return readiness.thenCompose(ignored -> api.getStartupInfo(false))
                    .orTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                    .whenCompleteAsync((info, failure) -> {
                        if (failure != null && AppHost.api() == api)
                            AppHost.disconnect();
                        readiness = null;
                    }, Platform::runLater);
        }, Platform::runLater);
    }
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
    /** Starts a fresh login for each selected server. */
    private CompletionStage<Void> selectServer(URI selected) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        failureMessage = "Could not connect to the Mini ERP Web API.";
        owner.setStatus("Select the Mini ERP Web API address.");
        return AppHost.connectionSettings.connectAsync(owner, this::connect, selected, () -> cancelled)
                .thenComposeAsync(connection -> {
                    if (cancelled || connection == null)
                        return CompletableFuture.completedStage(null);
                    address = connection.address();
                    return prepare(connection.result(), new LoginBoxData().setCanChangeServer(true));
                }, Platform::runLater);
    }

    //  ● Installation
    /** Allows local setup only when the server also grants permission. */
    private CompletionStage<Void> prepare(StartupInfo info, LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        if (info.step() == StartupStep.RequiresConnectionSetup && info.canSetUpDatabase() && isLocal())
            return database(info, login);
        if (info.step() == StartupStep.RequiresFirstRun && info.canCreateFirstAccount() && isLocal())
            return firstAccount(login);
        if (info.step() != StartupStep.RequiresLogin)
            return MessageBox.error("Complete setup on the Mini ERP Web API host.", owner);
        var cultures = info.supportedCultures();
        if (cultures != null)
            login.setSupportedCultures(cultures);
        return promptLogin(login);
    }
    /** The path and connection test belong to the server even when both processes are local. */
    private CompletionStage<Void> database(StartupInfo info, LoginBoxData login) {
        failureMessage = "Could not prepare the Mini ERP database on the API host.";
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
                failureMessage = "Could not load startup information from the Mini ERP API.";
                return api.getStartupInfo(false).thenComposeAsync(next -> prepare(next, login), Platform::runLater);
            }, Platform::runLater);
        }, Platform::runLater);
    }
    /** Rechecks startup if another client created the first account in the meantime. */
    private CompletionStage<Void> firstAccount(LoginBoxData login) {
        failureMessage = "Could not complete first-run setup on the Mini ERP API.";
        owner.setStatus("First-run setup is required.");
        return FirstRunDialog.showModal(owner).thenComposeAsync(data -> {
            try {
                if (cancelled || !data.result())
                    return CompletableFuture.completedStage(null);
                login.setUserName(Strings.trim(data.userName()));
                var api = AppHost.api();
                authentication = api.createFirstAccountAsync(login.userName(), data.fullName(), data.password());
                return authentication.thenComposeAsync(accepted -> {
                    if (cancelled)
                        return CompletableFuture.completedStage(null);
                    if (accepted)
                        return finish(login);
                    return api.getStartupInfo(false).thenComposeAsync(next -> prepare(next, login), Platform::runLater);
                }, Platform::runLater);
            } finally {
                data.setPassword(null);
            }
        }, Platform::runLater);
    }

    //  ● Authentication
    /** Retains the user name and culture across retries without retaining the password. */
    private CompletionStage<Void> promptLogin(LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        failureMessage = "Could not sign in to the Mini ERP API.";
        owner.setStatus("Connected to the Mini ERP Web API. Sign in to continue.");
        return LoginDialog.showModal(login, owner).thenComposeAsync(data -> {
            try {
                if (cancelled)
                    return CompletableFuture.completedStage(null);
                if (data.changeServerRequested())
                    return AppHost.connectionSettings.promptAsync(owner, address).thenComposeAsync(next ->
                            next == null ? promptLogin(login) : selectServer(next), Platform::runLater);
                if (!data.result())
                    return CompletableFuture.completedStage(null);
                owner.setStatus("Signing in…");
                authentication = AppHost.api().signInAsync(data.userName(), data.password(), data.cultureCode());
                return authentication.handleAsync((accepted, failure) -> {
                    if (failure != null)
                        data.setMessage(failureMessage);
                    else if (!accepted)
                        data.setMessage("Invalid user name or password.");
                    return Boolean.TRUE.equals(accepted);
                }, Platform::runLater).thenComposeAsync(accepted ->
                        accepted ? finish(data) : promptLogin(data), Platform::runLater);
            } finally {
                data.setPassword(null);
            }
        }, Platform::runLater);
    }
    /** Remembers the server only after the authenticated startup check succeeds. */
    private CompletionStage<Void> finish(LoginBoxData login) {
        if (cancelled)
            return CompletableFuture.completedStage(null);
        failureMessage = "Could not initialize the signed-in Mini ERP session.";
        owner.setStatus("Checking the Mini ERP session…");
        return AppHost.api().getStartupInfo(true).thenAcceptAsync(info -> {
            if (cancelled)
                return;
            if (info.step() != StartupStep.Ready)
                throw new IllegalStateException("The API did not accept the signed-in session.");
            AppHost.connectionSettings.remember(address);
            owner.setStatus("Signed in as " + login.userName() + ".");
            signedIn = true;
        }, Platform::runLater);
    }
    /** Includes in-flight authentication in the three-second budget and revokes at most once. */
    private CompletableFuture<Void> signOut() {
        if (logout == null) {
            var api = AppHost.api();
            if (authentication == null || api == null)
                return CompletableFuture.completedFuture(null);
            logout = authentication.handle((ok, failure) -> Boolean.TRUE.equals(ok))
                    .thenCompose(ok -> ok ? api.signOutAsync() : CompletableFuture.<Void>completedStage(null))
                    .toCompletableFuture().orTimeout(3, TimeUnit.SECONDS).exceptionally(failure -> {
                        Sys.logWarn("The Mini ERP API did not confirm logout.");
                        return null;
                    });
        }
        return logout;
    }

    //  ● Construction
    /** Associates the startup dialogs with their owner. */
    AppHostStartup(StartupMainWindow owner) {
        this.owner = owner;
    }

    //  ● Lifetime
    /** Closes cancelled prompts and revokes any session acquired before startup failed. */
    void start() {
        if (cancelled)
            return;
        selectServer(null).whenCompleteAsync((ignored, failure) -> {
            if (cancelled || signedIn)
                return;
            if (failure == null) {
                owner.close();
            } else {
                var revocation = signOut();
                var message = MessageBox.error(failureMessage, owner).toCompletableFuture();
                CompletableFuture.allOf(revocation, message).thenRunAsync(owner::close, Platform::runLater);
            }
        }, Platform::runLater);
    }
    /** Keeps JavaFX alive while a pending login or active session is being closed. */
    void cancel() {
        cancelled = true;
        if (readiness != null)
            readiness.cancel(true);
        var client = AppHost.api();
        var pending = signOut();
        if (pending.isDone()) {
            AppHost.disconnect();
            return;
        }
        boolean implicitExit = Platform.isImplicitExit();
        if (implicitExit)
            Platform.setImplicitExit(false);
        pending.thenRunAsync(() -> {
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
