/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import javafx.application.Platform;
import javafx.stage.Window;
import tripous.Json;
import tripous.Strings;
import tripous.Sys;
import tripous.SysConfig;
import tripous.Texts;

/** Manages a desktop client's Web API address and interactive connection attempts. */
public final class RemoteConnectionSettings {
    /** Couples the successful address with the application's connection result. */
    public record Connection<T>(URI address, T result) {
    }

    private final Path file;
    private final URI defaultAddress;

    //  ● Addresses
    /** Accepts a complete HTTPS base address and retains exactly one trailing slash. */
    private static URI parse(String text) {
        try {
            URI uri = URI.create(Strings.trim(text));
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getPort() > 65535
                    || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return null;
            }
            String address = uri.toASCIIString();
            int end = address.length();
            while (address.charAt(end - 1) == '/') {
                end--;
            }
            return URI.create(address.substring(0, end) + "/");
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
    /** Validates caller-supplied addresses before file or network operations. */
    private static URI requireAddress(String text) {
        URI address = parse(text);
        if (address == null) {
            throw new IllegalArgumentException("A complete HTTPS API address is required.");
        }
        return address;
    }
    /** Reads the exact BaseUrl property while isolating JSON conversion errors. */
    private static URI readAddress(String text) {
        try {
            var settings = Json.deserialize(text, Map.class);
            return settings != null && settings.get("BaseUrl") instanceof String value ? parse(value) : null;
        } catch (RuntimeException invalid) {
            Sys.logWarn("Could not read the local API connection settings.");
            return null;
        }
    }

    //  ● Preference editing
    /** Repeats the input prompt only while its owner is visible. */
    private CompletionStage<URI> prompt(Window owner, String text, String message, BooleanSupplier cancelled) {
        if (!owner.isShowing()) {
            return CompletableFuture.completedStage(null);
        }
        return InputBox.showModal(message, text, owner).thenComposeAsync(input -> {
            if (!input.result() || !owner.isShowing() || cancelled.getAsBoolean()) {
                return CompletableFuture.completedStage(null);
            }
            URI address = parse(input.value());
            return address != null ? CompletableFuture.completedStage(address)
                    : prompt(owner, input.value(), Texts.L("Enter a complete HTTPS address for the Web API."), cancelled);
        }, Platform::runLater);
    }
    /** Persists a preference off the UI thread and reports the outcome to the owner. */
    private CompletionStage<Void> savePreference(Window owner, URI address) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                save(address);
                return true;
            } catch (IOException | SecurityException failure) {
                return false;
            }
        }).thenComposeAsync(success -> {
            if (!owner.isShowing()) {
                return CompletableFuture.completedStage(null);
            }
            return success ? MessageBox.info(Texts.L("The API address will be used the next time you open the application."), owner)
                    : MessageBox.error(Texts.L("Could not save the local API connection settings."), owner);
        }, Platform::runLater);
    }

    //  ● Connection attempts
    /** Runs the host callback on JavaFX and resumes there even after a background completion. */
    private <T> CompletionStage<Connection<T>> attempt(Window owner, Function<URI, ? extends CompletionStage<T>> connect,
                                                      URI address, BooleanSupplier cancelled) {
        if (address == null || !owner.isShowing() || cancelled.getAsBoolean()) {
            return CompletableFuture.completedStage(null);
        }
        CompletionStage<T> operation;
        try {
            operation = Objects.requireNonNull(connect.apply(address), "connection stage");
        } catch (RuntimeException failure) {
            operation = CompletableFuture.failedStage(failure);
        }
        return operation.<CompletionStage<Connection<T>>>handleAsync((result, failure) -> {
            if (!owner.isShowing() || cancelled.getAsBoolean()) {
                return CompletableFuture.completedStage(null);
            }
            if (failure == null) {
                return CompletableFuture.completedStage(new Connection<>(address, result));
            }
            Throwable cause = failure;
            while ((cause instanceof CompletionException || cause instanceof ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            // CancellationException is an IllegalStateException. Caller cancellation was checked above.
            if (!(cause instanceof IOException || cause instanceof UncheckedIOException
                    || cause instanceof TimeoutException || cause instanceof IllegalStateException
                    || Json.isJsonException(cause))) {
                return CompletableFuture.failedStage(cause);
            }
            String retry = Texts.L("Check that the Web API is running, then retry or change the address.");
            return MessageBox.error(Texts.L("Could not connect to the Web API at") + " " + address, owner)
                    .thenComposeAsync(ignored -> cancelled.getAsBoolean() ? CompletableFuture.completedStage(null)
                            : prompt(owner, address.toString(), retry, cancelled), Platform::runLater)
                    .thenCompose(next -> attempt(owner, connect, next, cancelled));
        }, Platform::runLater).thenCompose(Function.identity());
    }

    //  ● Construction
    /** Captures the application settings location and the initial prompt address. */
    public RemoteConnectionSettings(String defaultAddress) {
        this.defaultAddress = requireAddress(defaultAddress);
        Path folder = SysConfig.appFolderPath();
        if (!folder.isAbsolute()) {
            folder = SysConfig.configurationFolder().resolve(folder);
        }
        file = folder.resolve("connection.json");
    }

    //  ● Local settings
    /** Reads the legacy text file only when the JSON settings file is absent. */
    public URI load() {
        try {
            if (Files.notExists(file)) {
                Path legacy = file.resolveSibling("api-address.txt");
                return Files.exists(legacy) ? parse(Files.readString(legacy)) : null;
            }
            return readAddress(Files.readString(file));
        } catch (IOException | SecurityException failure) {
            Sys.logWarn("Could not read the local API connection settings.");
            return null;
        }
    }
    /** Replaces the preference only after writing a complete, validated JSON file. */
    public void save(URI address) throws IOException {
        URI valid = requireAddress(Objects.requireNonNull(address, "address").toString());
        Path folder = Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(folder, "connection.", ".tmp");
        try {
            Json.saveToFile(Map.of("BaseUrl", valid.toASCIIString()), temporary);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    /** Keeps a successful sign-in usable when the preference cannot be written. */
    public void remember(URI address) {
        try {
            save(address);
        } catch (IOException | SecurityException failure) {
            Sys.logWarn("Could not save the local API connection settings.");
        }
    }

    //  ● Address dialogs
    /** Prompts with the configured default address. */
    public CompletionStage<URI> promptAsync(Window owner) {
        return promptAsync(owner, null);
    }
    /** Prompts with the current address when available. */
    public CompletionStage<URI> promptAsync(Window owner, URI current) {
        return promptAsync(owner, current, Texts.L("Enter the Web API HTTPS address."));
    }
    /** Keeps invalid input available for correction and returns null on cancellation. */
    public CompletionStage<URI> promptAsync(Window owner, URI current, String message) {
        AppForm.checkFxThread();
        return prompt(owner, current == null ? defaultAddress.toString() : current.toString(), message, () -> false);
    }
    /** Edits the address for the next sign-in without changing the active connection. */
    public CompletionStage<Void> editAsync(Window owner, URI current) {
        AppForm.checkFxThread();
        return CompletableFuture.supplyAsync(this::load).thenComposeAsync(saved -> {
            URI previous = saved != null ? saved : current;
            return promptAsync(owner, previous, Texts.L("Web API address for the next sign-in.")).thenCompose(address -> {
                if (address == null || address.equals(previous)) {
                    return CompletableFuture.completedStage(null);
                }
                return savePreference(owner, address);
            });
        }, Platform::runLater);
    }

    //  ● Connection
    /** Starts with the saved address or asks the user to supply one. */
    public <T> CompletionStage<Connection<T>> connectAsync(Window owner, Function<URI, ? extends CompletionStage<T>> connect) {
        return connectAsync(owner, connect, null);
    }
    /** Uses a selected address in preference to the saved one. */
    public <T> CompletionStage<Connection<T>> connectAsync(Window owner, Function<URI, ? extends CompletionStage<T>> connect,
                                                         URI selectedAddress) {
        return connectAsync(owner, connect, selectedAddress, () -> false);
    }
    /**
     * Returns null on cancellation. The host decides when to remember a confirmed connection.
     * Offers retry for IO, timeout, JSON and illegal state failures, including a cancelled attempt.
     * Caller cancellation stops the flow between asynchronous steps without prompting again.
     */
    public <T> CompletionStage<Connection<T>> connectAsync(Window owner, Function<URI, ? extends CompletionStage<T>> connect,
                                                         URI selectedAddress, BooleanSupplier cancelled) {
        AppForm.checkFxThread();
        Objects.requireNonNull(connect, "connect");
        if (!owner.isShowing() || cancelled.getAsBoolean()) {
            return CompletableFuture.completedStage(null);
        }
        CompletionStage<URI> initial = selectedAddress == null ? CompletableFuture.supplyAsync(this::load)
                : CompletableFuture.completedStage(requireAddress(selectedAddress.toString()));
        return initial.thenComposeAsync(address -> {
            if (address == null && !cancelled.getAsBoolean()) {
                return prompt(owner, defaultAddress.toString(), Texts.L("Enter the Web API HTTPS address."), cancelled);
            }
            return CompletableFuture.completedStage(address);
        }, Platform::runLater).thenCompose(address -> attempt(owner, connect, address, cancelled));
    }
}
