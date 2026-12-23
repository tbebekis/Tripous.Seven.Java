/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/** Central access to application files, shared settings and optional logging callbacks. */
public final class Sys {
    private static final SysGlobalSettings settings = new SysGlobalSettings();
    private static volatile String sysGlobalSettingsFileName = "SysGlobalSettings.json";
    private static volatile Consumer<String> uiLogProc;
    private static volatile Consumer<Throwable> logExceptionProc;
    private static volatile Consumer<String> logErrorProc;
    private static volatile Consumer<String> logWarnProc;
    private static volatile Consumer<String> logInfoProc;

    //  ● Private methods
    /** Isolates callback failures so logging cannot replace the original exception. */
    private static <T> void invoke(Consumer<T> callback, T value) {
        if (callback != null) {
            try {
                callback.accept(value);
            } catch (RuntimeException ignored) {
                // Reporting this failure through Sys would call the same callback again.
            }
        }
    }
    /** Sends nonblank text to the UI first and then to the selected log callback. */
    private static void logText(String text, Consumer<String> callback) {
        if (text != null && !text.isBlank()) {
            invoke(uiLogProc, text);
            invoke(callback, text);
        }
    }

    //  ● Construction
    /** Prevents instantiation. */
    private Sys() {
    }

    //  ● Version
    /**
     * Returns the package implementation version or, if absent, the named module version.
     * Removes build metadata starting at the first plus sign. Returns null for a null
     * type or when neither version is available.
     */
    public static String getReleaseVersion(Class<?> type) {
        if (type == null) {
            return null;
        }
        Package pkg = type.getPackage();
        if (pkg == null) {
            return null;
        }
        String version = pkg.getImplementationVersion();
        if (version == null && type.getModule().isNamed()) {
            version = type.getModule().getDescriptor().rawVersion().orElse(null);
        }
        if (version == null) {
            return null;
        }
        int index = version.indexOf('+');
        return index < 0 ? version : version.substring(0, index);
    }

    //  ● Values
    /** Compares nullable strings using the shared case-insensitive comparison. */
    public static boolean isSameText(String a, String b) {
        return Strings.isSameText(a, b);
    }
    /**
     * Reads an integer-backed Boolean. Null and numeric zero are false.
     * Accepts Boolean literals and signed integer text from controls and filters.
     * @throws IllegalArgumentException for unsupported types or malformed text
     */
    public static boolean toBoolean(Object value) {
        return switch (value) {
            case null -> false;
            case Boolean flag -> flag;
            case BigInteger number -> number.signum() != 0;
            case BigDecimal number -> number.signum() != 0;
            case Number number -> number.doubleValue() != 0;
            case String text -> {
                String literal = text.strip();
                if ("true".equalsIgnoreCase(literal)) {
                    yield true;
                }
                if ("false".equalsIgnoreCase(literal)) {
                    yield false;
                }
                yield new BigInteger(literal).signum() != 0;
            }
            default -> throw new IllegalArgumentException("Expected a Boolean or numeric value.");
        };
    }

    //  ● Files
    /** Resolves a file against the application folder, preserving absolute paths. */
    public static Path getAppFilePath(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("An application file name is required.");
        }
        return SysConfig.appFolderPath().resolve(fileName);
    }

    //  ● Logging
    /** Sends nonblank text only to the UI callback on the calling thread. */
    public static void uiLog(String text) {
        logText(text, null);
    }
    /** Shows a message or debug diagnostics and forwards the original throwable unchanged. */
    public static void logError(Throwable error) {
        Objects.requireNonNull(error, "error");
        if (uiLogProc != null) {
            String text;
            try {
                text = debugMode() ? Exceptions.getErrorTextFull(error) : error.getMessage();
            } catch (RuntimeException ignored) {
                text = error.getClass().getName();
            }
            uiLog(text);
        }
        invoke(logExceptionProc, error);
    }
    /** Sends nonblank error text to the UI and error callbacks. */
    public static void logErrorText(String text) {
        logText(text, logErrorProc);
    }
    /** Sends nonblank warning text to the UI and warning callbacks. */
    public static void logWarn(String text) {
        logText(text, logWarnProc);
    }
    /** Sends nonblank information text to the UI and information callbacks. */
    public static void logInfo(String text) {
        logText(text, logInfoProc);
    }

    //  ● Logging callbacks
    /** Returns the optional UI text callback. */
    public static Consumer<String> uiLogProc() {
        return uiLogProc;
    }
    /** Installs the UI text callback or clears it with null. */
    public static void setUiLogProc(Consumer<String> value) {
        uiLogProc = value;
    }
    /** Returns the optional exception callback. */
    public static Consumer<Throwable> logExceptionProc() {
        return logExceptionProc;
    }
    /** Installs the exception callback or clears it with null. */
    public static void setLogExceptionProc(Consumer<Throwable> value) {
        logExceptionProc = value;
    }
    /** Returns the optional error text callback. */
    public static Consumer<String> logErrorProc() {
        return logErrorProc;
    }
    /** Installs the error text callback or clears it with null. */
    public static void setLogErrorProc(Consumer<String> value) {
        logErrorProc = value;
    }
    /** Returns the optional warning callback. */
    public static Consumer<String> logWarnProc() {
        return logWarnProc;
    }
    /** Installs the warning callback or clears it with null. */
    public static void setLogWarnProc(Consumer<String> value) {
        logWarnProc = value;
    }
    /** Returns the optional information callback. */
    public static Consumer<String> logInfoProc() {
        return logInfoProc;
    }
    /** Installs the information callback or clears it with null. */
    public static void setLogInfoProc(Consumer<String> value) {
        logInfoProc = value;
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
