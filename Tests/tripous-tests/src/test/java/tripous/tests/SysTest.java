/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.PropertyChangedArgs;
import tripous.Strings;
import tripous.Sys;
import tripous.SysConfig;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises shared configuration and population without writing to the user's settings folder. */
class SysTest {
    private final String originalFormats = Json.serialize(Sys.settings());
    private final String originalFileName = Sys.sysGlobalSettingsFileName();
    private final String originalName = SysConfig.appName();
    private final boolean originalDebug = Sys.debugMode();

    //  ● Version
    /** Loads a separate copy of Strings from a JAR with optional implementation metadata. */
    private static String readJarVersion(Path file, String version) throws IOException, ClassNotFoundException {
        Manifest manifest = new Manifest();
        var attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (version != null) {
            attributes.put(Attributes.Name.IMPLEMENTATION_VERSION, version);
        }
        try (var jar = new JarOutputStream(Files.newOutputStream(file), manifest);
             var input = Strings.class.getResourceAsStream("Strings.class")) {
            assertNotNull(input);
            jar.putNextEntry(new JarEntry("tripous/Strings.class"));
            input.transferTo(jar);
        }
        try (var loader = new URLClassLoader(new URL[]{file.toUri().toURL()}, null)) {
            return Sys.getReleaseVersion(loader.loadClass(Strings.class.getName()));
        }
    }
    /** Keeps prerelease labels and removes everything from the first plus sign. */
    @Test
    void readsJarReleaseVersion(@TempDir Path folder) throws Exception {
        assertEquals("2.1-rc1", readJarVersion(folder.resolve("rc.jar"), "2.1-rc1+abc+123"));
        assertEquals("2.1", readJarVersion(folder.resolve("release.jar"), "2.1"));
        assertNull(readJarVersion(folder.resolve("unknown.jar"), null));
        assertNull(Sys.getReleaseVersion(null));
        assertNull(Sys.getReleaseVersion(int.class));
    }
    /** Uses the runtime module version when the package has no implementation version. */
    @Test
    void readsNamedModuleVersion() {
        String version = String.class.getModule().getDescriptor().rawVersion().orElseThrow();
        assertEquals(version.split("\\+", 2)[0], Sys.getReleaseVersion(String.class));
    }

    //  ● Values
    /** Shares the null and Unicode comparison rules of Strings. */
    @Test
    void comparesNullableText() {
        assertTrue(Sys.isSameText("CustomerID", "customerid"));
        assertTrue(Sys.isSameText(null, null));
        assertFalse(Sys.isSameText(null, ""));
        assertTrue(Sys.isSameText("I", "\u0131"));
    }
    /** Preserves nonzero flags even outside the range of Java integral primitives. */
    @Test
    void readsIntegerBooleans() {
        assertFalse(Sys.toBoolean(null));
        for (var value : List.of(false, 0, 0L, " 0 ", "False", BigInteger.ZERO, BigDecimal.ZERO)) {
            assertFalse(Sys.toBoolean(value));
        }
        for (var value : List.of(true, -1, 2, Long.MIN_VALUE, 1L << 32, " -1 ", "TRUE", "+2",
                "18446744073709551615", BigInteger.ONE.shiftLeft(100), new BigDecimal("2.0"))) {
            assertTrue(Sys.toBoolean(value));
        }
        for (var value : List.of("", "invalid", "0.5", "1e2", new Object())) {
            assertThrows(IllegalArgumentException.class, () -> Sys.toBoolean(value));
        }
    }

    //  ● Test isolation
    /** Restores the startup settings after each test. */
    @AfterEach
    void restoreSettings() {
        Sys.setDebugMode(originalDebug);
        SysConfig.setAppName(originalName);
        SysConfig.setAppFolderPath(null);
        Sys.setSysGlobalSettingsFileName(originalFileName);
        Json.populateObject(Sys.settings(), originalFormats);
    }

    //  ● Configuration
    /** The default folder follows the application name until explicitly overridden. */
    @Test
    void resolvesPathsAndSharesDebugMode(@TempDir Path folder) {
        assertEquals("Tripous", SysConfig.appName());
        assertEquals("SysGlobalSettings.json", Sys.sysGlobalSettingsFileName());
        Path root = SysConfig.configurationFolder();
        assertEquals(root.resolve("Tripous"), SysConfig.appFolderPath());
        Path relative = Path.of("clients", "Orders");
        SysConfig.setAppFolderPath(relative);
        assertEquals(relative, SysConfig.appFolderPath());
        assertEquals(relative.resolve("file.json"), Sys.getAppFilePath("file.json"));
        assertEquals(root, SysConfig.configurationFolder());
        SysConfig.setAppFolderPath(null);
        SysConfig.setAppName("Customers");
        assertEquals(root.resolve("Customers"), SysConfig.appFolderPath());
        SysConfig.setAppFolderPath(folder);
        SysConfig.setAppName("Orders");
        assertEquals(folder.resolve("file.json"), Sys.getAppFilePath("file.json"));
        assertThrows(IllegalArgumentException.class, () -> Sys.getAppFilePath("  "));
        SysConfig.setAppFolderPath(null);
        assertEquals(root.resolve("Orders"), SysConfig.appFolderPath());
        SysConfig.setAppName(" ");
        assertEquals("Tripous", SysConfig.appName());
        Sys.setDebugMode(true);
        assertTrue(SysConfig.debugMode());
        SysConfig.setDebugMode(false);
        assertFalse(Sys.debugMode());
    }

    //  ● Settings
    /** Population restores missing and blank formats using setters on the shared instance. */
    @Test
    void resetsMissingFormatsAndRetainsListeners() {
        var settings = Sys.settings();
        settings.setDateFormat("dd/MM/yyyy");
        settings.setDateTimeFormat("dd/MM/yyyy HH:mm");
        settings.setNumericFormat("N5");
        var events = new ArrayList<PropertyChangedArgs>();
        Consumer<PropertyChangedArgs> listener = events::add;
        settings.addPropertyChangedListener(listener);
        try {
            Json.populateObject(settings, "{\"NumericFormat\":null,\"DateFormat\":\"  \"}");
            assertSame(settings, Sys.settings());
            assertEquals("N2", settings.numericFormat());
            assertEquals("yyyy-MM-dd", settings.dateFormat());
            assertEquals("yyyy-MM-dd HH:mm", settings.dateTimeFormat());
            assertEquals(List.of("dateFormat", "dateTimeFormat", "numericFormat"),
                    events.stream().map(PropertyChangedArgs::propertyName).sorted().toList());
            events.forEach(event -> assertSame(settings, event.source()));
            events.clear();
            Json.populateObject(settings, "{}");
            assertTrue(events.isEmpty());
            Json.populateObject(settings, "{\"numericFormat\":\"N3\"}");
            assertEquals("N3", settings.numericFormat());
            assertEquals(1, events.size());
        } finally {
            settings.removePropertyChangedListener(listener);
        }
    }
    /** Invalid input must fail before any prepared setter or notification runs. */
    @Test
    void rejectsInvalidFormatBeforeApplyingChanges() {
        var settings = Sys.settings();
        var events = new ArrayList<PropertyChangedArgs>();
        Consumer<PropertyChangedArgs> listener = events::add;
        settings.addPropertyChangedListener(listener);
        try {
            assertThrows(RuntimeException.class, () -> Json.populateObject(settings,
                    "{\"NumericFormat\":\"N6\",\"DateFormat\":{},\"DateTimeFormat\":\"HH:mm\"}"));
            assertEquals(originalFormats, Json.serialize(settings));
            assertTrue(events.isEmpty());
        } finally {
            settings.removePropertyChangedListener(listener);
        }
    }

    //  ● Files
    /** Saving is explicit and loading a missing file leaves settings unchanged. */
    @Test
    void usesConfiguredFolderAndFileName(@TempDir Path folder) throws IOException {
        SysConfig.setAppFolderPath(folder);
        Sys.setSysGlobalSettingsFileName("config/formats.json");
        var settings = Sys.settings();
        settings.setNumericFormat("N3");
        settings.load();
        assertEquals("N3", settings.numericFormat());
        assertFalse(Files.exists(folder.resolve("config")));
        settings.save();
        assertTrue(Files.exists(folder.resolve("config/formats.json")));
        settings.setNumericFormat("N5");
        settings.load();
        assertEquals("N3", settings.numericFormat());
    }
    /** C# writes PascalCase names and a UTF-8 byte order mark. */
    @Test
    void loadsCSharpFormatsAndReloadsSavedValues(@TempDir Path folder) throws IOException {
        Path input = folder.resolve("sys.json");
        try (var source = getClass().getResourceAsStream("/csharp/sys.json")) {
            assertNotNull(source);
            Files.copy(source, input);
        }
        var settings = Sys.settings();
        settings.load(input);
        assertEquals("N4", settings.numericFormat());
        assertEquals("dd/MM/yyyy", settings.dateFormat());
        assertEquals("dd/MM/yyyy HH:mm:ss", settings.dateTimeFormat());
        Path output = folder.resolve("java.json");
        settings.save(output);
        Json.populateObject(settings, "{}");
        settings.load(output);
        assertEquals("N4", settings.numericFormat());
        assertEquals("dd/MM/yyyy", settings.dateFormat());
        assertEquals("dd/MM/yyyy HH:mm:ss", settings.dateTimeFormat());
    }
}
