/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.nio.file.Path;
import java.util.Objects;

/** Central access to application files and shared display settings. */
public final class Sys {
    private static final SysGlobalSettings settings = new SysGlobalSettings();
    private static volatile String sysGlobalSettingsFileName = "SysGlobalSettings.json";

    //  ● Construction
    /** Prevents instantiation. */
    private Sys() {
    }

    //  ● Files
    /** Resolves a file against the application folder, preserving absolute paths. */
    public static Path getAppFilePath(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("An application file name is required.");
        }
        return SysConfig.appFolderPath().resolve(fileName);
    }

    //  ● Properties
    /** Returns the shared display settings. */
    public static SysGlobalSettings settings() {
        return settings;
    }
    /** Returns the file name used by the parameterless settings operations. */
    public static String sysGlobalSettingsFileName() {
        return sysGlobalSettingsFileName;
    }
    /** Sets the file name used by the parameterless settings operations. */
    public static void setSysGlobalSettingsFileName(String value) {
        sysGlobalSettingsFileName = Objects.requireNonNull(value, "value");
    }
    /** Returns the debug flag maintained by SysConfig. */
    public static boolean debugMode() {
        return SysConfig.debugMode();
    }
    /** Updates the debug flag maintained by SysConfig. */
    public static void setDebugMode(boolean value) {
        SysConfig.setDebugMode(value);
    }
}
