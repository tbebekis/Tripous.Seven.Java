/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.logging.LogEntry;
import tripous.logging.LogLevel;
import tripous.logging.LogListener;
import tripous.logging.LogSource;
import tripous.logging.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the shared source stack, scoped properties and resource lifetime. */
class LogSourceTest {
    private final LogSource source = Logger.createSource("Orders");
    private final List<LogEntry> entries = new ArrayList<>();
    private final LogLevel previous = Logger.minLevel();
    private final LogListener recorder = new LogListener(false) {
        /** Captures the submitted entry for assertions after flush. */
        @Override
        public void processLog(LogEntry entry) {
            entries.add(entry);
        }
    };

    //  ● Test isolation
    /** Enables all severities and collects the events from this test. */
    @BeforeEach
    void start() {
        Logger.setMinLevel(LogLevel.Trace);
        recorder.register();
    }
    /** Restores the previous global filter and drains any remaining deliveries. */
    @AfterEach
    void stop() {
        recorder.unregister();
        Logger.setMinLevel(previous);
        Logger.flush();
    }
    /** Returns the scope identifiers in delivery order. */
    private List<String> scopeIds() {
        Logger.flush();
        return entries.stream().map(LogEntry::scopeId).toList();
    }

    //  ● Scopes
    /** Matches C# formatting order and ignores properties from hidden parent scopes. */
    @Test
    void appliesOnlyTheCurrentScopeAfterFormatting() {
        var scope = new LinkedHashMap<String, Object>();
        scope.put("Id", 42);
        scope.put("ScopeOnly", null);
        source.enterScope("Commit", scope);
        scope.put("Id", 99);
        source.log("7", LogLevel.Info, "Order {Id} {ScopeOnly}", Map.of("Id", 1));
        source.enterScope("Nested", Map.of("ScopeOnly", "nested"));
        source.log(LogLevel.Info, "{ScopeOnly}", Map.of());
        source.exitScope();
        source.info("parent");
        source.exitScope();
        source.exitScope();
        source.info("default");
        assertEquals(List.of("Commit", "Nested", "Commit", "Default Scope"), scopeIds());
        var first = entries.getFirst();
        assertEquals("Orders", first.source());
        assertEquals("7", first.eventId());
        assertEquals("Order 1 {ScopeOnly}", first.text());
        assertEquals(42, first.properties().get("Id"));
        assertTrue(first.properties().containsKey("ScopeOnly"));
        assertNull(first.properties().get("ScopeOnly"));
        assertEquals("{ScopeOnly}", entries.get(1).text());
        assertEquals(Map.of("ScopeOnly", "nested"), entries.get(1).properties());
        assertEquals(42, entries.get(2).properties().get("Id"));
        assertTrue(entries.getLast().properties().isEmpty());
    }
    /** Unwinds nested resources automatically and preserves the original application error. */
    @Test
    void restoresParentAfterException() {
        var error = new IllegalStateException("failed");
        try (var outer = source.beginScope("Outer", Map.of("Request", 42))) {
            var thrown = assertThrows(IllegalStateException.class, () -> {
                try (var inner = source.beginScope("Inner")) {
                    source.error("8", error);
                    throw error;
                }
            });
            assertSame(error, thrown);
            source.warn("restored");
        }
        source.info("finished");
        assertEquals(List.of("Inner", "Outer", "Default Scope"), scopeIds());
        assertSame(error, entries.getFirst().exception());
        assertEquals("failed", entries.getFirst().text());
        assertEquals(42, entries.get(1).properties().get("Request"));
    }
    /** Even identically named scopes cannot close each other through stale handles. */
    @Test
    void closesOnlyTheMatchingScope() {
        var first = source.beginScope("Same", Map.of("Id", 1));
        var second = source.beginScope("Same", Map.of("Id", 2));
        first.close();
        first.close();
        source.info("second");
        source.exitScope();
        source.enterScope("Manual");
        second.close();
        source.info("manual");
        source.exitScope();
        source.info("default");
        assertEquals(List.of("Same", "Manual", "Default Scope"), scopeIds());
        assertEquals(2, entries.getFirst().properties().get("Id"));
    }
    /** A source shares its current scope across threads while another instance remains independent. */
    @Test
    void sharesScopesPerSource() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor();
             var scope = source.beginScope("Request")) {
            executor.submit(() -> source.info("shared")).get(5, TimeUnit.SECONDS);
            LogSource.create("Orders").info("separate");
        }
        assertEquals(List.of("Request", "Default Scope"), scopeIds());
    }

    //  ● Sources and filtering
    /** Blank source and scope identifiers receive uppercase UUIDs. */
    @Test
    void generatesIdentifiers() {
        var unnamed = new LogSource(null);
        try (var scope = unnamed.beginScope(" ")) {
            unnamed.info("message");
        }
        Logger.flush();
        var entry = entries.getFirst();
        assertEquals(unnamed.name(), entry.source());
        for (String id : List.of(entry.source(), entry.scopeId())) {
            assertEquals(UUID.fromString(id).toString().toUpperCase(Locale.ROOT), id);
        }
        assertEquals("0", entry.eventId());
    }
    /** Local suspensions nest independently of the global filter. */
    @Test
    void filtersBeforeFormatting() {
        source.setActive(false);
        source.setActive(false);
        source.log(LogLevel.Info, "{x}", Map.of("x", new Object() {
            /** A suspended source must not touch the supplied value. */
            @Override
            public String toString() {
                throw new AssertionError("Unexpected formatting");
            }
        }));
        source.setActive(true);
        assertFalse(source.active());
        source.error("ignored");
        Logger.info("global");
        source.setActive(true);
        source.setActive(true);
        assertTrue(source.active());
        source.trace("trace");
        source.debug("2", "debug");
        Logger.setMinLevel(LogLevel.Warning);
        source.info("filtered");
        source.warn("warning");
        source.error("error");
        source.log(LogLevel.Fatal, new Exception("Failure {Id}"), null, Map.of("Id", 7));
        Logger.flush();
        assertEquals(List.of("global", "trace", "debug", "warning", "error", "Failure 7"),
                entries.stream().map(LogEntry::text).toList());
        assertEquals(List.of(LogLevel.Info, LogLevel.Trace, LogLevel.Debug, LogLevel.Warning, LogLevel.Error,
                LogLevel.Fatal), entries.stream().map(LogEntry::level).toList());
    }
}
