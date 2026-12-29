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
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import minierp.remapp.StartupMainWindow;
import tripous.StartupInfo;
import tripous.desktop.fx.MessageBox;

/** Coordinates address selection and anonymous startup discovery on JavaFX. */
final class AppHostStartup {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private final StartupMainWindow owner;
    private CompletableFuture<Void> readiness;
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
    /** Keeps the current connection if the user dismisses the change dialog. */
    private void changeServer(URI current) {
        AppHost.connectionSettings.promptAsync(owner, current).thenAcceptAsync(selected -> {
            if (!cancelled && selected != null)
                selectServer(selected);
        }, Platform::runLater);
    }
    /** Retries recoverable failures through the shared address dialog. */
    private void selectServer(URI selected) {
        owner.setChangeServerAction(null);
        owner.setStatus("Select the Mini ERP Web API address.");
        AppHost.connectionSettings.connectAsync(owner, this::connect, selected, () -> cancelled)
                .whenCompleteAsync((connection, failure) -> {
                    if (cancelled)
                        return;
                    if (failure != null) {
                        MessageBox.error("Could not connect to the Mini ERP Web API.", owner)
                                .thenRunAsync(owner::close, Platform::runLater);
                    } else if (connection == null) {
                        owner.close();
                    } else {
                        connected(connection.address(), connection.result());
                    }
                }, Platform::runLater);
    }
    /** Displays the startup step reported by the selected API. */
    private void connected(URI address, StartupInfo info) {
        String status = switch (info.step()) {
            case RequiresConnectionSetup -> "Database setup is required.";
            case PreparingDatabase -> "The database is being prepared.";
            case RequiresFirstRun -> "First-run setup is required.";
            case RequiresLogin -> "Sign-in is required.";
            case Ready -> "Ready.";
        };
        owner.setStatus("Connected to " + address + " " + status);
        owner.setChangeServerAction(() -> changeServer(address));
    }

    //  ● Construction
    /** Associates the connection flow with its startup window. */
    AppHostStartup(StartupMainWindow owner) {
        this.owner = owner;
    }

    //  ● Lifetime
    /** Starts with a remembered address or the default prompt. */
    void start() {
        if (!cancelled)
            selectServer(null);
    }
    /** Stops readiness polling and prevents late completions from opening more windows. */
    void cancel() {
        cancelled = true;
        if (readiness != null)
            readiness.cancel(true);
        AppHost.disconnect();
    }
}
