/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Named event source with one shared stack of scopes per instance.
 * Use separate sources for concurrent operations that require independent scopes.
 */
public final class LogSource {
    private final String name;
    private final Object lock = new Object();
    private final ArrayDeque<Scope> scopes = new ArrayDeque<>();
    private int suspensionCount;

    /** A handle that closes only the scope opened by its matching beginScope call. */
    public final class Scope implements AutoCloseable {
        private final String id;
        private final Map<String, ?> properties;

        //  ● Construction
        /** Captures a shallow copy of the named properties, including null values. */
        private Scope(String name, Map<String, ?> params) {
            id = nameOrId(name);
            properties = params == null ? Map.of() : new LinkedHashMap<>(params);
        }

        //  ● Lifetime
        /** Removes this scope by identity. Repeated closes and prior manual exits are harmless. */
        @Override
        public void close() {
            synchronized (lock) {
                scopes.removeFirstOccurrence(this);
            }
        }
    }

    //  ● Private methods
    /** Assigns an uppercase UUID when no source or scope name is supplied. */
    private static String nameOrId(String value) {
        return value == null || value.isBlank() ? UUID.randomUUID().toString().toUpperCase(Locale.ROOT) : value;
    }

    //  ● Construction
    /** Creates a source with a permanent default scope. */
    public LogSource(String name) {
        this.name = nameOrId(name);
        scopes.push(new Scope("Default Scope", null));
    }
    /** Creates a new independent source even if the name is already in use. */
    public static LogSource create(String name) {
        return new LogSource(name);
    }

    //  ● Scopes
    /** Enters a scope until exitScope is called. */
    public void enterScope(String scopeName) {
        enterScope(scopeName, null);
    }
    /** Enters a scope with its own properties, temporarily hiding the parent scope. */
    public void enterScope(String scopeName, Map<String, ?> scopeParams) {
        beginScope(scopeName, scopeParams);
    }
    /** Leaves the current scope without ever removing the default scope. */
    public void exitScope() {
        synchronized (lock) {
            if (scopes.size() > 1) {
                scopes.pop();
            }
        }
    }
    /** Enters a scope for use with try-with-resources. */
    public Scope beginScope(String scopeName) {
        return beginScope(scopeName, null);
    }
    /** Enters a scope and returns a handle whose close method requires no checked exception. */
    public Scope beginScope(String scopeName, Map<String, ?> scopeParams) {
        var scope = new Scope(scopeName, scopeParams);
        synchronized (lock) {
            scopes.push(scope);
        }
        return scope;
    }

    //  ● Structured events
    /** Formats event parameters first, then overlays properties from the innermost scope only. */
    public void log(String eventId, LogLevel level, Throwable exception, String text, Map<String, ?> params) {
        Scope scope;
        synchronized (lock) {
            if (suspensionCount != 0) {
                return;
            }
            scope = scopes.getFirst();
        }
        var properties = new LinkedHashMap<String, Object>();
        if (params != null) {
            properties.putAll(params);
        }
        String message = LogEntry.formatMessage(text, exception, properties);
        properties.putAll(scope.properties);
        Logger.log(new LogEntry(name, scope.id, eventId, level, exception, message, properties, false));
    }
    /** Logs an exception and parameters with the default event identifier. */
    public void log(LogLevel level, Throwable exception, String text, Map<String, ?> params) {
        log("0", level, exception, text, params);
    }
    /** Logs a named event with parameters. */
    public void log(String eventId, LogLevel level, String text, Map<String, ?> params) {
        log(eventId, level, null, text, params);
    }
    /** Logs a message with parameters and the default event identifier. */
    public void log(LogLevel level, String text, Map<String, ?> params) {
        log("0", level, text, params);
    }

    //  ● Messages
    /** Logs text at Trace level with the default event identifier. */
    public void trace(String text) {
        trace("0", text);
    }
    /** Logs text at Trace level with the supplied event identifier. */
    public void trace(String eventId, String text) {
        log(eventId, LogLevel.Trace, text, null);
    }
    /** Logs text at Debug level with the default event identifier. */
    public void debug(String text) {
        debug("0", text);
    }
    /** Logs text at Debug level with the supplied event identifier. */
    public void debug(String eventId, String text) {
        log(eventId, LogLevel.Debug, text, null);
    }
    /** Logs text at Info level with the default event identifier. */
    public void info(String text) {
        info("0", text);
    }
    /** Logs text at Info level with the supplied event identifier. */
    public void info(String eventId, String text) {
        log(eventId, LogLevel.Info, text, null);
    }
    /** Logs text at Warning level with the default event identifier. */
    public void warn(String text) {
        warn("0", text);
    }
    /** Logs text at Warning level with the supplied event identifier. */
    public void warn(String eventId, String text) {
        log(eventId, LogLevel.Warning, text, null);
    }
    /** Logs text at Error level with the default event identifier. */
    public void error(String text) {
        error("0", text);
    }
    /** Logs text at Error level with the supplied event identifier. */
    public void error(String eventId, String text) {
        log(eventId, LogLevel.Error, text, null);
    }
    /** Logs an exception with the default event identifier. */
    public void error(Throwable exception) {
        error("0", exception);
    }
    /** Logs the original exception under the supplied event identifier. */
    public void error(String eventId, Throwable exception) {
        log(eventId, LogLevel.Error, exception, null, null);
    }

    //  ● Properties
    /** Returns the stable source name. */
    public String name() {
        return name;
    }
    /** Returns whether all suspensions of this source have been lifted. */
    public boolean active() {
        synchronized (lock) {
            return suspensionCount == 0;
        }
    }
    /** False adds a suspension and true releases at most one, independently of Logger.active(). */
    public void setActive(boolean value) {
        synchronized (lock) {
            if (!value) {
                suspensionCount++;
            } else if (suspensionCount > 0) {
                suspensionCount--;
            }
        }
    }
}
