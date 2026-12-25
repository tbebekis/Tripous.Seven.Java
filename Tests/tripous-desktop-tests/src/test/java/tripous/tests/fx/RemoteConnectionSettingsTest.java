/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.SysConfig;
import tripous.desktop.fx.InputBox;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.RemoteConnectionSettings;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises local files and JavaFX connection prompts with controlled connection attempts. */
public class RemoteConnectionSettingsTest extends FxTest {
    private static final URI DEFAULT = URI.create("https://localhost:7443/");
    private static final URI OTHER = URI.create("https://example.org/api/");
    private Path folder;
    private Path file;
    private Stage owner;
    private RemoteConnectionSettings settings;

    //  ● Fixture
    /** Captures a private application directory before creating any files. */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        folder = directory.resolve("client");
        file = folder.resolve("connection.json");
        Path previous = SysConfig.appFolderPath();
        try {
            SysConfig.setAppFolderPath(folder);
            settings = new RemoteConnectionSettings("  https://localhost:7443/// ");
        } finally {
            SysConfig.setAppFolderPath(previous);
        }
    }
    /** Opens the host window for the interactive tests. */
    private void open() throws Exception {
        onFx(() -> {
            owner = new Stage();
            owner.show();
            return null;
        });
    }
    /** Releases the owner and any open prompts. */
    @AfterEach
    void cleanup() throws Exception {
        if (owner != null) {
            onFx(() -> {
                owner.close();
                return null;
            });
        }
    }
    /** Locates an owned dialog when its default action becomes available. */
    private Button action(Class<? extends Stage> type) {
        return Window.getWindows().stream().filter(type::isInstance).map(type::cast)
                .filter(dialog -> dialog.getOwner() == owner)
                .flatMap(dialog -> dialog.getScene().getRoot().lookupAll(".button").stream())
                .filter(Button.class::isInstance).map(Button.class::cast)
                .filter(btn -> btn.isDefaultButton() && !btn.isDisabled()).findFirst().orElse(null);
    }
    /** Checks the proposed address, then accepts a replacement or cancels. */
    private void prompt(String expected, String replacement) throws Exception {
        awaitFx(() -> action(InputBox.class) != null, "Address prompt");
        onFx(() -> {
            var btn = action(InputBox.class);
            var edt = (TextField) btn.getScene().lookup(".text-field");
            assertEquals(expected, edt.getText());
            if (replacement == null) {
                btn.getScene().getWindow().hide();
            } else {
                edt.setText(replacement);
                btn.fire();
            }
            return null;
        });
    }
    /** Dismisses a connection error or update notification. */
    private void dismiss() throws Exception {
        awaitFx(() -> action(MessageBox.class) != null, "Connection notification");
        onFx(() -> {
            action(MessageBox.class).fire();
            return null;
        });
    }

    /** Runs with isolated user settings and a working directory unrelated to the application. */
    public static class RelativeFolder {
        //  ● Entry point
        /** Checks the legacy read and JSON replacement from the same relative application path. */
        public static void main(String[] args) throws IOException {
            Path relative = Path.of("clients", "MiniCrm");
            SysConfig.setAppFolderPath(relative);
            Path expected = SysConfig.configurationFolder().resolve(relative);
            assertTrue(expected.startsWith(Path.of(args[0])));
            Files.createDirectories(expected);
            Files.writeString(expected.resolve("api-address.txt"), DEFAULT.toString());
            var client = new RemoteConnectionSettings(OTHER.toString());
            assertEquals(DEFAULT, client.load());
            client.save(OTHER);
            assertTrue(Files.exists(expected.resolve("connection.json")));
            assertFalse(Files.exists(relative.resolve("connection.json")));
            assertEquals(OTHER, client.load());
        }
    }

    //  ● Storage
    /** Isolates platform-specific user directories without changing the test JVM's environment. */
    @Test
    void relativeApplicationFolder(@TempDir Path home) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + home, "-cp", System.getProperty("java.class.path"),
                RelativeFolder.class.getName(), home.toString());
        builder.directory(Files.createDirectory(home.resolve("working")).toFile());
        builder.environment().put("XDG_CONFIG_HOME", home.resolve("config").toString());
        builder.environment().put("APPDATA", home.resolve("roaming").toString());
        var process = builder.inheritIO().start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            process.destroyForcibly();
        }
    }
    /** D-0033 rejects unsuitable addresses before creating or replacing anything. */
    @Test
    void validatesBeforeWriting() throws Exception {
        var invalid = List.of("http://example.org", "file:///tmp", "relative", "https:/missing",
                "https://user@example.org", "https://example.org/?q", "https://example.org/#f",
                "https://example.org:65536/");
        assertThrows(NullPointerException.class, () -> settings.save(null));
        for (String text : invalid) {
            assertThrows(IllegalArgumentException.class, () -> new RemoteConnectionSettings(text));
            assertThrows(IllegalArgumentException.class, () -> settings.save(URI.create(text)));
        }
        assertFalse(Files.exists(folder));
        settings.save(URI.create("https://example.org/api///"));
        var original = Files.readAllBytes(file);
        assertEquals(Map.of("BaseUrl", OTHER.toString()), Json.deserialize(Files.readString(file), Map.class));
        for (String text : invalid) {
            assertThrows(IllegalArgumentException.class, () -> settings.save(URI.create(text)));
            assertArrayEquals(original, Files.readAllBytes(file));
        }
        assertEquals(OTHER, settings.load());
        settings.remember(DEFAULT);
        assertEquals(DEFAULT, settings.load());
        try (var files = Files.list(folder)) {
            assertEquals(List.of(file), files.toList());
        }
    }
    /** Existing invalid JSON must never revive a stale legacy address. */
    @Test
    void legacyFallback() throws Exception {
        assertNull(settings.load());
        Files.createDirectory(folder);
        Files.writeString(folder.resolve("api-address.txt"), "  https://example.org/api\n");
        assertEquals(OTHER, settings.load());
        for (String value : List.of("{", "null", "[]", "{}", "{\"BaseUrl\":42}", "{\"BaseUrl\":\"http://example.org\"}")) {
            Files.writeString(file, value);
            assertNull(settings.load());
        }
    }
    /** An unavailable target is reported by save and tolerated by remember. */
    @Test
    void failedReplacement() throws Exception {
        Files.createDirectories(file);
        Files.writeString(file.resolve("keep"), "original");
        assertThrows(IOException.class, () -> settings.save(DEFAULT));
        settings.remember(DEFAULT);
        assertEquals("original", Files.readString(file.resolve("keep")));
        try (var files = Files.list(folder)) {
            assertEquals(List.of(file), files.toList());
        }
    }

    //  ● Interaction
    /** Invalid text is available for correction and only a valid URI reaches the callback. */
    @Test
    void firstConnection() throws Exception {
        open();
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            assertTrue(Platform.isFxApplicationThread());
            return CompletableFuture.completedStage(123);
        }).toCompletableFuture());
        prompt(DEFAULT.toString(), "http://example.org");
        prompt("http://example.org", "https://example.org/api");
        assertEquals(new RemoteConnectionSettings.Connection<>(OTHER, 123), result.get(5, TimeUnit.SECONDS));
        assertNull(settings.load());
    }
    /** A failed saved address can be replaced without silently persisting the new one. */
    @Test
    void retryConnection() throws Exception {
        settings.save(DEFAULT);
        open();
        var attempts = new ArrayList<URI>();
        var pending = new CompletableFuture<String>();
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            attempts.add(address);
            return attempts.size() == 1 ? pending : CompletableFuture.completedStage("connected");
        }).toCompletableFuture());
        awaitFx(() -> !attempts.isEmpty(), "First connection attempt");
        pending.completeExceptionally(new IOException("Unavailable"));
        dismiss();
        prompt(DEFAULT.toString(), OTHER.toString());
        assertEquals(new RemoteConnectionSettings.Connection<>(OTHER, "connected"), result.get(5, TimeUnit.SECONDS));
        assertEquals(List.of(DEFAULT, OTHER), attempts);
        assertEquals(DEFAULT, settings.load());
    }
    /** A non-JSON response from the wrong endpoint permits correction after asynchronous decoding. */
    @Test
    void retryInvalidJson() throws Exception {
        open();
        var attempts = new ArrayList<URI>();
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            attempts.add(address);
            String response = address.equals(DEFAULT) ? "<html>Wrong endpoint</html>" : "42";
            return CompletableFuture.supplyAsync(() -> Json.deserialize(response, Integer.class));
        }, DEFAULT).toCompletableFuture());
        dismiss();
        prompt(DEFAULT.toString(), OTHER.toString());
        assertEquals(new RemoteConnectionSettings.Connection<>(OTHER, 42), result.get(5, TimeUnit.SECONDS));
        assertEquals(List.of(DEFAULT, OTHER), attempts);
    }
    /** A cancelled transport operation permits retry while the caller still wants to connect. */
    @Test
    void retryCancelledAttempt() throws Exception {
        open();
        var pending = new CompletableFuture<Integer>();
        var result = onFx(() -> settings.connectAsync(owner, address -> address.equals(DEFAULT)
                ? pending : CompletableFuture.completedStage(42), DEFAULT).toCompletableFuture());
        pending.cancel(false);
        dismiss();
        prompt(DEFAULT.toString(), OTHER.toString());
        assertEquals(new RemoteConnectionSettings.Connection<>(OTHER, 42), result.get(5, TimeUnit.SECONDS));
    }
    /** Explicit cancellation suppresses retry even when the response cannot be decoded. */
    @Test
    void cancelBeforeJsonFailure() throws Exception {
        open();
        var cancelled = new AtomicBoolean();
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            cancelled.set(true);
            return CompletableFuture.completedStage(Json.deserialize("<html>", Integer.class));
        }, DEFAULT, cancelled::get).toCompletableFuture());
        assertNull(result.get(5, TimeUnit.SECONDS));
    }
    /** An explicit address takes priority and cancellation suppresses further prompts. */
    @Test
    void cancelPending() throws Exception {
        settings.save(DEFAULT);
        open();
        var cancelled = new AtomicBoolean();
        var pending = new CompletableFuture<String>();
        var started = new CompletableFuture<URI>();
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            started.complete(address);
            return pending;
        }, OTHER, cancelled::get).toCompletableFuture());
        assertEquals(OTHER, started.get(5, TimeUnit.SECONDS));
        cancelled.set(true);
        pending.completeExceptionally(new IOException("Unavailable"));
        assertNull(result.get(5, TimeUnit.SECONDS));
    }
    /** Unexpected host failures propagate without presenting a misleading server prompt. */
    @Test
    void unexpectedFailure() throws Exception {
        open();
        var failure = new IllegalArgumentException("Invalid client configuration");
        var result = onFx(() -> settings.connectAsync(owner, address -> {
            throw failure;
        }, DEFAULT).toCompletableFuture());
        var error = assertThrows(java.util.concurrent.ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
        assertSame(failure, error.getCause());
    }
    /** Closing the prompt or owner stops the connection flow. */
    @Test
    void closePrompt() throws Exception {
        open();
        var result = onFx(() -> settings.connectAsync(owner, address -> fail("Unexpected connection")).toCompletableFuture());
        prompt(DEFAULT.toString(), null);
        assertNull(result.get(5, TimeUnit.SECONDS));
        onFx(() -> {
            owner.close();
            assertNull(settings.promptAsync(owner).toCompletableFuture().getNow(DEFAULT));
            return null;
        });
    }
    /** Settings prefer the saved value and only persist an accepted change. */
    @Test
    void editPreference() throws Exception {
        settings.save(OTHER);
        open();
        var unchanged = onFx(() -> settings.editAsync(owner, DEFAULT).toCompletableFuture());
        prompt(OTHER.toString(), "https://example.org/api///");
        unchanged.get(5, TimeUnit.SECONDS);
        var changed = onFx(() -> settings.editAsync(owner, DEFAULT).toCompletableFuture());
        prompt(OTHER.toString(), DEFAULT.toString());
        dismiss();
        changed.get(5, TimeUnit.SECONDS);
        assertEquals(DEFAULT, settings.load());
    }
}
