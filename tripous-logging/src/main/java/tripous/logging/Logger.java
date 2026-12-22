/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import tripous.Sys;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Delivers log entries asynchronously in submission order on one daemon worker. */
public final class Logger {
    /** One immutable branch of listener calls that led to a nested entry. */
    private record DeliveryPath(LogListener listener, DeliveryPath parent) {
        /** Compares listener identities even when a listener overrides equals. */
        private boolean contains(LogListener target) {
            for (var node = this; node != null; node = node.parent) {
                if (node.listener == target) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final ScopedValue<DeliveryPath> deliveryPath = ScopedValue.newInstance();
    private static final Object lock = new Object();
    private static final List<LogListener> listeners = new ArrayList<>();
    private static volatile Thread worker;
    private static final ExecutorService queue = Executors.newSingleThreadExecutor(task -> {
        worker = Thread.ofPlatform().name("Tripous Logger").daemon().inheritInheritableThreadLocals(false)
                .unstarted(task);
        return worker;
    });
    private static boolean initialized;
    private static int suspensionCount;
    private static LogLevel minLevel = LogLevel.Info;
    private static volatile int retainPolicyCounter = 100;
    private static volatile int retainDays = 7;
    private static volatile int maxSizeKiloBytes = 512;
    private static volatile Path logFolderPath;
    private static volatile String logGlobalSettingsFileName = "LogGlobalSettings.json";
    private static final LogGlobalSettings settings = new LogGlobalSettings();

    //  ● Private methods
    /** Returns the current branch or null for an independent submission. */
    private static DeliveryPath currentPath() {
        return deliveryPath.isBound() ? deliveryPath.get() : null;
    }
    /** Invokes application code outside the registry lock and isolates failures per listener. */
    private static void deliver(LogEntry entry, List<LogListener> targets, DeliveryPath path) {
        for (var listener : targets) {
            try {
                ScopedValue.where(deliveryPath, new DeliveryPath(listener, path)).call(() -> {
                    listener.processLog(entry);
                    return null;
                });
            } catch (Exception failure) {
                try {
                    System.getLogger(Logger.class.getName()).log(System.Logger.Level.DEBUG,
                            "Log listener failed: " + listener.getClass().getName(), failure);
                } catch (RuntimeException ignored) {
                    // A diagnostic failure must not stop delivery to the remaining listeners.
                }
            }
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Logger() {
    }

    //  ● Delivery context
    /** Carries the captured branch to a callback, restoring the executing thread's scope on exit. */
    static Runnable captureDelivery(Runnable action) {
        Objects.requireNonNull(action, "action");
        var context = ScopedValue.where(deliveryPath, currentPath());
        return () -> context.run(action);
    }

    //  ● Subscriptions
    /** Registers each listener instance once in registration order. */
    static void add(LogListener listener) {
        synchronized (lock) {
            for (var item : listeners) {
                if (item == listener) {
                    return;
                }
            }
            listeners.add(listener);
        }
    }
    /** Removes the listener from future deliveries. */
    static void remove(LogListener listener) {
        synchronized (lock) {
            listeners.removeIf(item -> item == listener);
        }
    }

    //  ● Initialization and delivery
    /** Connects Sys once without creating listeners or changing the UI callback. */
    public static void initialize() {
        synchronized (lock) {
            if (!initialized) {
                Sys.setLogExceptionProc(Logger::error);
                Sys.setLogErrorProc(Logger::error);
                Sys.setLogWarnProc(Logger::warn);
                Sys.setLogInfoProc(Logger::info);
                initialized = true;
            }
        }
    }
    /** Creates an independent source with its own scope stack and suspension count. */
    public static LogSource createSource(String name) {
        return LogSource.create(name);
    }
    /** Queues the entry for registered listeners outside the current delivery path. */
    public static void log(LogEntry entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (lock) {
            if (suspensionCount != 0 || minLevel == LogLevel.None || entry.level().value() < minLevel.value()
                    || listeners.isEmpty()) {
                return;
            }
            var path = currentPath();
            var targets = path == null ? List.copyOf(listeners)
                    : listeners.stream().filter(listener -> !path.contains(listener)).toList();
            if (!targets.isEmpty()) {
                queue.execute(() -> deliver(entry, targets, path));
            }
        }
    }
    /** Captures a structured event on the caller's thread and queues it for delivery. */
    public static void log(String source, String scopeId, String eventId, LogLevel level, Throwable exception,
                           String text, Map<String, ?> params) {
        log(new LogEntry(source, scopeId, eventId, level, exception, text, params));
    }
    /**
     * Waits for earlier listener calls to return, including failed calls. Additional asynchronous
     * work started by listeners is outside this guarantee. Calling from the worker would deadlock.
     */
    public static void flush() {
        if (Thread.currentThread() == worker) {
            throw new IllegalStateException("Flush cannot be called from a log listener.");
        }
        var completed = new CompletableFuture<Void>();
        synchronized (lock) {
            queue.execute(() -> completed.complete(null));
        }
        completed.join();
    }

    //  ● Trace
    /** Logs a Trace message with the default event identifier. */
    public static void trace(String text) {
        trace("0", text);
    }
    /** Logs a Trace message with an event identifier. */
    public static void trace(String eventId, String text) {
        trace("", eventId, text);
    }
    /** Logs a Trace message from a named source. */
    public static void trace(String source, String eventId, String text) {
        trace(source, "", eventId, text);
    }
    /** Logs a Trace message with source, scope and event identifiers. */
    public static void trace(String source, String scopeId, String eventId, String text) {
        log(source, scopeId, eventId, LogLevel.Trace, null, text, null);
    }

    //  ● Debug
    /** Logs a Debug message with the default event identifier. */
    public static void debug(String text) {
        debug("0", text);
    }
    /** Logs a Debug message with an event identifier. */
    public static void debug(String eventId, String text) {
        debug("", eventId, text);
    }
    /** Logs a Debug message from a named source. */
    public static void debug(String source, String eventId, String text) {
        debug(source, "", eventId, text);
    }
    /** Logs a Debug message with source, scope and event identifiers. */
    public static void debug(String source, String scopeId, String eventId, String text) {
        log(source, scopeId, eventId, LogLevel.Debug, null, text, null);
    }

    //  ● Info
    /** Logs an Info message with the default event identifier. */
    public static void info(String text) {
        info("0", text);
    }
    /** Logs an Info message with an event identifier. */
    public static void info(String eventId, String text) {
        info("", eventId, text);
    }
    /** Logs an Info message from a named source. */
    public static void info(String source, String eventId, String text) {
        info(source, "", eventId, text);
    }
    /** Logs an Info message with source, scope and event identifiers. */
    public static void info(String source, String scopeId, String eventId, String text) {
        log(source, scopeId, eventId, LogLevel.Info, null, text, null);
    }

    //  ● Warning
    /** Logs a Warning message with the default event identifier. */
    public static void warn(String text) {
        warn("0", text);
    }
    /** Logs a Warning message with an event identifier. */
    public static void warn(String eventId, String text) {
        warn("", eventId, text);
    }
    /** Logs a Warning message from a named source. */
    public static void warn(String source, String eventId, String text) {
        warn(source, "", eventId, text);
    }
    /** Logs a Warning message with source, scope and event identifiers. */
    public static void warn(String source, String scopeId, String eventId, String text) {
        log(source, scopeId, eventId, LogLevel.Warning, null, text, null);
    }

    //  ● Error
    /** Logs an Error message with the default event identifier. */
    public static void error(String text) {
        error("0", text);
    }
    /** Logs an Error message with an event identifier. */
    public static void error(String eventId, String text) {
        error("", eventId, text);
    }
    /** Logs an Error message from a named source. */
    public static void error(String source, String eventId, String text) {
        error(source, "", eventId, text);
    }
    /** Logs an Error message with source, scope and event identifiers. */
    public static void error(String source, String scopeId, String eventId, String text) {
        log(source, scopeId, eventId, LogLevel.Error, null, text, null);
    }

    //  ● Exceptions
    /** Logs an exception with the default event identifier. */
    public static void error(Throwable error) {
        error("0", error);
    }
    /** Logs an exception with an event identifier. */
    public static void error(String eventId, Throwable error) {
        error("", eventId, error);
    }
    /** Logs an exception from a named source. */
    public static void error(String source, String eventId, Throwable error) {
        error(source, "", eventId, error);
    }
    /** Logs an exception with source, scope and event identifiers. */
    public static void error(String source, String scopeId, String eventId, Throwable error) {
        log(source, scopeId, eventId, LogLevel.Error, error, "", null);
    }

    //  ● Formatting
    /** Expands named placeholders without interpreting replacement text as a pattern. */
    public static String formatParams(String text, Map<String, ?> params) {
        return LogEntry.formatParams(text, params);
    }
    /** Serializes a flat snapshot of the entry. */
    public static String getAsJson(LogEntry entry) {
        return entry.asJson();
    }
    /** Returns the labeled fields of the entry. */
    public static String getAsList(LogEntry entry) {
        return entry.asList();
    }
    /** Returns a single formatted line. */
    public static String getAsLine(LogEntry entry) {
        return entry.asLine();
    }
    /** Returns the fixed-width file header with a trailing line separator. */
    public static String getLineCaptions() {
        return "%-40s%-24s%-24s%-24s%-12s%-14s%-64s%-64sText%n".formatted(
                "Id", "TimeStamp UTC", "Host", "User", "Level", "EventId", "Source", "Scope");
    }

    //  ● Settings
    /** Returns the shared observable view of the current logger configuration. */
    public static LogGlobalSettings settings() {
        return settings;
    }
    /** Applies a settings assignment once without stacking repeated false values. */
    static boolean changeActive(boolean value) {
        synchronized (lock) {
            if (active() == value) {
                return false;
            }
            setActive(value);
            return active() == value;
        }
    }

    //  ● Filtering
    /** Returns whether all nested suspensions have been lifted. */
    public static boolean active() {
        synchronized (lock) {
            return suspensionCount == 0;
        }
    }
    /** False adds a suspension. True removes at most one suspension. */
    public static void setActive(boolean value) {
        synchronized (lock) {
            if (!value) {
                suspensionCount++;
            } else if (suspensionCount > 0) {
                suspensionCount--;
            }
        }
    }
    /** Returns the current minimum severity. */
    public static LogLevel minLevel() {
        synchronized (lock) {
            return minLevel;
        }
    }
    /** Sets the minimum severity. None suppresses all entries. */
    public static void setMinLevel(LogLevel value) {
        synchronized (lock) {
            minLevel = Objects.requireNonNull(value, "value");
        }
    }

    //  ● Files and retention
    /** Returns the settings file name. */
    public static String logGlobalSettingsFileName() {
        return logGlobalSettingsFileName;
    }
    /** Changes the settings file name. */
    public static void setLogGlobalSettingsFileName(String value) {
        logGlobalSettingsFileName = Objects.requireNonNull(value, "value");
    }
    /** Resolves the effective folder without creating it when inspecting settings. */
    static Path resolvedLogFolderPath() {
        Path folder = logFolderPath;
        return folder == null ? Sys.getAppFilePath("Logs") : folder;
    }
    /** Creates and returns the selected folder, defaulting to Logs under the application folder. */
    public static Path logFolderPath() throws IOException {
        return Files.createDirectories(resolvedLogFolderPath());
    }
    /** Selects a folder or restores the application default with null or a blank path. */
    public static void setLogFolderPath(Path value) {
        logFolderPath = value == null || value.toString().isBlank() ? null : value;
    }
    /** Returns the global minimum interval between retention checks. */
    public static int retainPolicyCounter() {
        return retainPolicyCounter;
    }
    /** Sets the retention check interval with a minimum of 100 entries. */
    public static void setRetainPolicyCounter(int value) {
        retainPolicyCounter = Math.max(100, value);
    }
    /** Returns the global minimum retention period. */
    public static int retainDays() {
        return retainDays;
    }
    /** Sets the retention period, defaulting to seven days for non-positive values. */
    public static void setRetainDays(int value) {
        retainDays = value < 1 ? 7 : value;
    }
    /** Returns the global file size threshold in kilobytes. */
    public static int maxSizeKiloBytes() {
        return maxSizeKiloBytes;
    }
    /** Sets the file size threshold with a minimum of 512 kilobytes. */
    public static void setMaxSizeKiloBytes(int value) {
        maxSizeKiloBytes = Math.max(512, value);
    }
}
