/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.nio.file.Path;
import java.util.Locale;

/** Application-wide conventions to configure before loading local settings. */
public final class SysConfig {
    private static volatile boolean debugMode;
    private static volatile String appName = "Tripous";
    private static volatile Path appFolderPath;

    //  ● Private methods
    /** Uses an absolute environment path when defined, otherwise the platform fallback. */
    private static Path environmentFolder(String variable, Path fallback) {
        String value = System.getenv(variable);
        if (value != null && !value.isBlank()) {
            Path path = Path.of(value);
            if (path.isAbsolute()) {
                return path;
            }
        }
        return fallback;
    }
    /** Resolves the current user's configuration directory without creating it. */
    private static Path configurationFolder() {
        Path home = Path.of(System.getProperty("user.home"));
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            return environmentFolder("APPDATA", home.resolve("AppData/Roaming"));
        }
        if (os.startsWith("mac") || os.startsWith("darwin")) {
            return home.resolve("Library/Application Support");
        }
        return environmentFolder("XDG_CONFIG_HOME", home.resolve(".config"));
    }

    //  ● Construction
    /** Prevents instantiation. */
    private SysConfig() {
    }

    //  ● Properties
    /** Returns the application's debug flag. */
    public static boolean debugMode() {
        return debugMode;
    }
    /** Sets the application's debug flag. */
    public static void setDebugMode(boolean value) {
        debugMode = value;
    }
    /** Returns the name used to derive the default application folder. */
    public static String appName() {
        return appName;
    }
    /** Sets the application name, using Tripous for null or blank input. */
    public static void setAppName(String value) {
        appName = value == null || value.isBlank() ? "Tripous" : value;
    }
    /** Returns the explicit folder or derives it from the current application name. */
    public static Path appFolderPath() {
        Path folder = appFolderPath;
        return folder != null ? folder : configurationFolder().resolve(appName);
    }
    /** Overrides the application folder. Null or an empty path restores automatic resolution. */
    public static void setAppFolderPath(Path value) {
        appFolderPath = value == null || value.toString().isBlank() ? null : value;
    }
}
