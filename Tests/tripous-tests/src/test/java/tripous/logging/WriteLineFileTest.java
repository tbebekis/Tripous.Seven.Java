/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises rotating files and retention in private temporary folders. */
class WriteLineFileTest {
    private static final String prefix = "2024-02-29_12_34_56__789_";
    private static final Clock fixed = Clock.fixed(Instant.parse("2024-02-29T12:34:56.789Z"), ZoneOffset.UTC);

    //  ● Private methods
    /** Simulates the given age without relying on permission to modify a file's creation time. */
    private static Clock afterCreation(Path file, int days) throws IOException {
        var created = Files.readAttributes(file, BasicFileAttributes.class).creationTime().toInstant();
        return Clock.fixed(created.plus(days, ChronoUnit.DAYS), ZoneOffset.UTC);
    }

    //  ● Writing
    /** Blank lines create no file and a default header is written once without a byte order mark. */
    @Test
    void writesUtf8Lazily(@TempDir Path temp) throws IOException {
        Path folder = temp.resolve("logs");
        var writer = new WriteLineFile(folder);
        writer.writeLine(null);
        writer.writeLine(" \n\t");
        writer.deleteFilesOlderThan(7);
        assertFalse(Files.exists(folder));
        assertNull(writer.lastFilePath());
        assertEquals("TripousLog.log", writer.defaultFileName());
        writer.writeLine("  Καλημέρα 🌍  ");
        writer.writeLine("second");
        String newline = System.lineSeparator();
        assertEquals(Logger.getLineCaptions() + "Καλημέρα 🌍" + newline + "second" + newline,
                Files.readString(writer.lastFilePath()));
        assertEquals(Files.size(writer.lastFilePath()), writer.size());
        assertEquals(folder.resolve(writer.lastFileName()), writer.lastFilePath());
    }
    /** The line crossing the exact threshold stays intact and collisions never overwrite files. */
    @Test
    void rotatesByByteCount(@TempDir Path folder) throws IOException {
        Path existing = Files.writeString(folder.resolve(prefix + "app.log"), "keep");
        var writer = new WriteLineFile(folder, "app.txt", "header\n", 512, fixed);
        int limit = 512 * 1024;
        String line = "α".repeat(250000) + "a".repeat(limit - 500000 - 7 - System.lineSeparator().length());
        writer.writeLine(line);
        assertEquals(limit, writer.size());
        assertEquals(prefix + "1_app.log", writer.lastFileName());
        Path first = writer.lastFilePath();
        writer.writeLine("τέλος");
        assertNull(writer.lastFileName());
        assertEquals(first, writer.lastFilePath());
        assertEquals(Files.size(first), writer.size());
        writer.writeLine("second");
        assertEquals(prefix + "2_app.log", writer.lastFileName());
        assertEquals("keep", Files.readString(existing));
        assertEquals("header\n" + line + System.lineSeparator() + "τέλος" + System.lineSeparator(),
                Files.readString(first));
        assertEquals("header\nsecond" + System.lineSeparator(), Files.readString(writer.lastFilePath()));
        assertEquals(Files.size(writer.lastFilePath()), writer.size());
    }
    /** Rejects path components and applies the C# size defaults and minimum. */
    @Test
    void checksSettings(@TempDir Path folder) throws IOException {
        for (String invalid : List.of(".", "..", "../bad.log", "a/b", "a\\b", "C:bad")) {
            assertThrows(IllegalArgumentException.class, () -> new WriteLineFile(folder, invalid));
        }
        int previous = Logger.maxSizeKiloBytes();
        try {
            Logger.setMaxSizeKiloBytes(1024);
            var writer = new WriteLineFile(folder, "audit", null, 0);
            assertEquals(1024, writer.maxSizeKiloBytes());
            writer.setMaxSizeKiloBytes(1);
            assertEquals(512, writer.maxSizeKiloBytes());
            assertEquals("audit.log", writer.defaultFileName());
        } finally {
            Logger.setMaxSizeKiloBytes(previous);
        }
    }

    //  ● Retention
    /** Matches only our own timestamped regular files and keeps the last path after rotation. */
    @Test
    void preservesUnrelatedFiles(@TempDir Path folder) throws IOException {
        Path old = Files.writeString(folder.resolve(prefix + "app.log"), "old");
        Path numbered = Files.writeString(folder.resolve(prefix + "1_app.log"), "old");
        var keep = List.of("notes.txt", "app.log", prefix + "other.log", prefix + "backup_app.log",
                "2024-02-30_12_34_56__789_app.log", prefix + "1_app.log.bak");
        for (String name : keep) {
            Files.writeString(folder.resolve(name), "keep");
        }
        Path directory = Files.createDirectory(folder.resolve(prefix + "2_app.log"));
        var writer = new WriteLineFile(folder, "app.log", "header\n", 512, afterCreation(old, 30));
        writer.writeLine("α".repeat(270000));
        writer.deleteFilesOlderThan(7);
        assertFalse(Files.exists(old));
        assertFalse(Files.exists(numbered));
        assertTrue(Files.isDirectory(directory));
        assertTrue(Files.exists(writer.lastFilePath()));
        for (String name : keep) {
            assertEquals("keep", Files.readString(folder.resolve(name)));
        }
    }
    /** An age equal to the retention period is still within the policy. */
    @Test
    void requiresStrictlyGreaterAge(@TempDir Path folder) throws IOException {
        Path file = Files.createFile(folder.resolve(prefix + "app.log"));
        var writer = new WriteLineFile(folder, "app", null, 512, afterCreation(file, 7));
        writer.deleteFilesOlderThan(7);
        assertTrue(Files.exists(file));
        writer.deleteFilesOlderThan(6);
        assertFalse(Files.exists(file));
    }

    //  ● Listener
    /** Queued events reach the file in order and unregister excludes later submissions. */
    @Test
    void deliversQueuedMessages(@TempDir Path folder) throws IOException {
        var listener = new FileLogListener(folder, "app.log", "header\n");
        try {
            assertEquals(folder, listener.folder());
            assertEquals(512, listener.maxSizeKiloBytes());
            assertThrows(UnsupportedOperationException.class, () -> listener.setMaxSizeKiloBytes(1024));
            Logger.info("first\nmessage");
            Logger.info("second");
            listener.unregister();
            Logger.info("excluded");
            Logger.flush();
            try (var files = Files.list(folder)) {
                var paths = files.toList();
                assertEquals(1, paths.size());
                var lines = Files.readAllLines(paths.getFirst());
                assertEquals(3, lines.size());
                assertEquals("header", lines.getFirst());
                assertTrue(lines.get(1).endsWith("firstmessage"));
                assertTrue(lines.get(2).endsWith("second"));
            }
        } finally {
            listener.unregister();
            Logger.flush();
        }
    }
    /** The retention check runs after the configured count is exceeded. */
    @Test
    void appliesPeriodicRetention(@TempDir Path folder) throws IOException {
        Path old = Files.createFile(folder.resolve(prefix + "app.log"));
        var writer = new WriteLineFile(folder, "app", null, 512, afterCreation(old, 30));
        var listener = new FileLogListener(writer);
        try {
            var entry = new LogEntry("Test", "", "", LogLevel.Info, null, "example");
            for (int i = 0; i < listener.retainPolicyCounter(); i++) {
                listener.processLog(entry);
            }
            assertTrue(Files.exists(old));
            listener.processLog(entry);
            assertFalse(Files.exists(old));
            assertTrue(Files.exists(writer.lastFilePath()));
        } finally {
            listener.unregister();
        }
    }
}
