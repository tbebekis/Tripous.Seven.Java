/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tripous.Json;
import tripous.Sys;
import tripous.TripousException;
import tripous.logging.LogEntry;
import tripous.logging.LogEntryArgs;
import tripous.logging.LogLevel;
import tripous.logging.LogRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises event capture and the text and JSON contracts used by log listeners. */
class LogEntryTest {
    //  ● Capture
    /** Preserves numeric severity, UTC time, event identity and the original throwable. */
    @Test
    void capturesEntry() {
        assertArrayEquals(new int[] {0, 1, 2, 4, 8, 16, 32},
                Arrays.stream(LogLevel.values()).mapToInt(LogLevel::value).toArray());
        var error = new IllegalStateException("outer", new Exception("inner"));
        var entry = new LogEntry(" ", null, "", LogLevel.Error, error, null);
        assertSame(entry, new LogEntryArgs(entry).entry());
        assertSame(error, entry.exception());
        assertEquals("outer", entry.text());
        assertEquals(error.getClass().getName(), entry.source());
        assertEquals("", entry.scopeId());
        assertEquals("0", entry.eventId());
        assertEquals("Error", entry.levelText());
        assertEquals(entry.id(), UUID.fromString(entry.id()).toString().toUpperCase(Locale.ROOT));
        assertEquals(System.getProperty("user.name"), entry.user());
        var format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).withZone(ZoneOffset.UTC);
        assertEquals(format.format(entry.timeStamp()), entry.timeStampText());
        assertEquals(entry.date() + " " + entry.time(), entry.timeStampText());
    }
    /** Expands named parameters literally and preserves insertion order and null values. */
    @Test
    void copiesProperties() {
        var values = new LinkedHashMap<String, Object>();
        values.put("OrderId", 42);
        values.put("Missing", null);
        values.put("A.B", "$1\\folder");
        var entry = new LogEntry("Orders", "Save", "1", LogLevel.Info, null,
                "{orderid}/{ORDERID} {Missing} {a.b} {axb}", values);
        values.clear();
        assertEquals("42/42 {Missing} $1\\folder {axb}", entry.text());
        assertEquals(42, entry.properties().get("OrderId"));
        assertTrue(entry.properties().containsKey("Missing"));
        assertThrows(UnsupportedOperationException.class, () -> entry.properties().clear());
        assertEquals("OrderId = 42, A.B = $1\\folder", entry.getPropertiesAsSingleLine());
        assertEquals("OrderId = 42" + System.lineSeparator() + "A.B = $1\\folder", entry.getPropertiesAsTextList());
    }

    //  ● Diagnostics and output
    /** Changing debug mode later cannot reveal extra diagnostics from a previous entry. */
    @Test
    void snapshotsDiagnostics() {
        boolean previous = Sys.debugMode();
        try {
            var inner = new TripousException("inner");
            inner.data().put("Parameter", "hidden-value");
            var error = new Exception("outer", inner);
            Sys.setDebugMode(false);
            var normal = new LogEntry("", "", "", LogLevel.Error, error, "");
            Sys.setDebugMode(true);
            var debug = new LogEntry("", "", "", LogLevel.Error, error, "");
            assertTrue(normal.exceptionData().contains("outer"));
            assertTrue(normal.toString().contains("inner"));
            assertFalse(normal.exceptionData().contains("hidden-value"));
            assertFalse(normal.asJson().contains("hidden-value"));
            assertTrue(debug.toString().contains("Parameter: hidden-value"));
        } finally {
            Sys.setDebugMode(previous);
        }
    }
    /** Checks flat JSON names, a standalone record snapshot and single-line rendering. */
    @Test
    void formatsEntry() {
        var entry = new LogEntry("Sales", "Commit", "7", LogLevel.Error, new Exception("failed"),
                "Order {Id}\r\nfailed", Map.of("Id", 42));
        entry.setUser("alex");
        var record = new LogRecord(entry);
        var json = Json.deserialize(entry.asJson(), Map.class);
        assertEquals(Set.of("Id", "TimeStamp", "Date", "Time", "User", "Host", "Level", "Source",
                "Scope", "EventId", "Message", "Properties", "Stack"), json.keySet());
        assertEquals(entry.timeStamp(), Instant.parse((String) json.get("TimeStamp")));
        assertEquals("Sales", json.get("Source"));
        assertEquals("Commit", json.get("Scope"));
        assertEquals("Order 42\r\nfailed", json.get("Message"));
        assertEquals("Id = 42", json.get("Properties"));
        assertEquals(entry.exceptionData(), json.get("Stack"));
        entry.setUser("other");
        assertEquals("alex", record.user());
        assertTrue(record.messageFull().contains("Properties" + System.lineSeparator() + "Id = 42"));
        assertTrue(record.messageFull().contains("Stack" + System.lineSeparator() + entry.exceptionData()));
        assertTrue(entry.asList().contains("Sales"));
        assertTrue(entry.asList().contains("Id = 42"));
        assertFalse(entry.asLine().contains("\r"));
        assertFalse(entry.asLine().contains("\n"));
        assertTrue(entry.asLine().contains("Order 42"));
    }
    /** Empty diagnostic sections are omitted from ordinary messages. */
    @Test
    void omitsAbsentSections() {
        var entry = new LogEntry(null, null, null, LogLevel.Info, null, "Ready");
        var record = new LogRecord(entry);
        assertNull(record.properties());
        assertNull(record.stack());
        assertEquals("Ready" + System.lineSeparator(), record.messageFull());
    }
    /** Separate events produce independent UTF-8 files, even in a new directory. */
    @Test
    void savesFiles(@TempDir Path temp) throws IOException {
        var folder = temp.resolve("logs");
        for (String message : new String[] {"Πρώτο", "Δεύτερο"}) {
            var entry = new LogEntry("", "", "", LogLevel.Info, null, message);
            entry.saveToFile(folder);
            try (var files = Files.list(folder)) {
                var file = files.filter(path -> path.toString().endsWith(entry.id() + ".txt")).findFirst().orElseThrow();
                assertEquals(entry.toString(), Files.readString(file));
            }
        }
        try (var files = Files.list(folder)) {
            assertEquals(2, files.count());
        }
    }
}
