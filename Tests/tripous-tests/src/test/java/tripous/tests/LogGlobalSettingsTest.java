/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.PropertyChangedArgs;
import tripous.SysConfig;
import tripous.logging.LogGlobalSettings;
import tripous.logging.LogLevel;
import tripous.logging.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the shared settings view and C# JSON contract. */
class LogGlobalSettingsTest {
    private final LogGlobalSettings settings = Logger.settings();
    private final Path appFolder = SysConfig.appFolderPath();
    private final String fileName = Logger.logGlobalSettingsFileName();
    private final String original = Json.serialize(settings);
    private final List<String> changes = new ArrayList<>();
    private final Consumer<PropertyChangedArgs> listener = args -> {
        assertSame(settings, args.source());
        changes.add(args.propertyName());
    };

    //  ● Test isolation
    /** Restores the application and logging configuration after each test. */
    @AfterEach
    void restore() {
        settings.removePropertyChangedListener(listener);
        SysConfig.setAppFolderPath(appFolder);
        Logger.setLogGlobalSettingsFileName(fileName);
        Json.populateObject(settings, original);
        if (settings.logFolderPath().equals(appFolder.resolve("Logs").toString())) {
            Logger.setLogFolderPath(null);
        }
    }

    //  ● Settings
    /** Direct changes remain visible and only effective changes through the view notify. */
    @Test
    void reportsEffectiveChanges() {
        Logger.setMinLevel(LogLevel.Info);
        Logger.setRetainDays(7);
        Logger.setMaxSizeKiloBytes(512);
        settings.addPropertyChangedListener(listener);
        settings.setMinLevel(LogLevel.Error);
        settings.setMinLevel(LogLevel.Error);
        settings.setRetainDays(30);
        settings.setMaxSizeKiloBytes(5);
        assertEquals(LogLevel.Error, Logger.minLevel());
        assertEquals(30, Logger.retainDays());
        Logger.setMinLevel(LogLevel.Debug);
        assertEquals(LogLevel.Debug, settings.minLevel());
        assertEquals(List.of("minLevel", "retainDays"), changes);
    }
    /** Both file overloads retain subscriptions and use plain paths and named severity levels. */
    @Test
    void roundTripsSharedJson(@TempDir Path folder) throws IOException {
        SysConfig.setAppFolderPath(folder);
        Logger.setLogGlobalSettingsFileName("custom.json");
        Path logs = folder.resolve("Αρχεία");
        settings.setLogFolderPath(logs.toString());
        settings.setMinLevel(LogLevel.Warning);
        settings.setRetainPolicyCounter(123);
        settings.setRetainDays(21);
        settings.setMaxSizeKiloBytes(2048);
        settings.save();
        var expected = Map.of("LogFolderPath", logs.toString(), "MinLevel", "Warning",
                "RetainPolicyCounter", 123, "RetainDays", 21, "MaxSizeKiloBytes", 2048, "Active", true);
        assertEquals(expected, Json.loadFromFile(Map.class, folder.resolve("custom.json")));
        assertFalse(Files.exists(logs));
        settings.setMinLevel(LogLevel.Debug);
        settings.addPropertyChangedListener(listener);
        settings.load(folder.resolve("missing.json"));
        assertEquals(LogLevel.Debug, settings.minLevel());
        settings.load();
        assertSame(settings, Logger.settings());
        assertEquals(List.of("minLevel"), changes);
        Path other = folder.resolve("nested/settings.json");
        settings.save(other);
        Logger.setLogFolderPath(null);
        settings.load(other);
        assertEquals(logs, Logger.logFolderPath());
        assertEquals(List.of("minLevel", "logFolderPath"), changes);
    }
    /** Missing fields reset before normalization and repeated loads do not stack suspensions. */
    @Test
    void loadsPartialFileTwice(@TempDir Path folder) throws IOException {
        SysConfig.setAppFolderPath(folder);
        Path file = folder.resolve("partial.json");
        Files.writeString(file, "{\"RetainDays\":22}");
        Logger.setRetainPolicyCounter(200);
        Logger.setMaxSizeKiloBytes(1024);
        Logger.setLogFolderPath(folder.resolve("old"));
        settings.addPropertyChangedListener(listener);
        settings.load(file);
        assertFalse(Logger.active());
        assertEquals(LogLevel.None, Logger.minLevel());
        assertEquals(22, Logger.retainDays());
        assertEquals(100, Logger.retainPolicyCounter());
        assertEquals(512, Logger.maxSizeKiloBytes());
        assertEquals(folder.resolve("Logs").toString(), settings.logFolderPath());
        changes.clear();
        settings.load(file);
        assertTrue(changes.isEmpty());
        settings.setActive(true);
        assertTrue(Logger.active());
        assertEquals(List.of("active"), changes);
    }
    /** An invalid severity fails conversion before any setter runs. */
    @Test
    void rejectsInvalidLevelBeforeApplyingChanges(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("invalid.json");
        Files.writeString(file, "{\"Active\":false,\"MinLevel\":\"Unknown\"}");
        settings.addPropertyChangedListener(listener);
        assertThrows(RuntimeException.class, () -> settings.load(file));
        assertEquals(original, Json.serialize(settings));
        assertTrue(changes.isEmpty());
    }
}
