/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Pattern;

/** Writes UTF-8 lines to timestamped files and rotates after a line exceeds the byte limit. */
public class WriteLineFile {
    private static final DateTimeFormatter timestamp = DateTimeFormatter
            .ofPattern("uuuu-MM-dd_HH_mm_ss__SSS", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private final Path folder;
    private final String defaultFileName;
    private final String columnLine;
    private final Clock clock;
    private final Pattern filePattern;
    private Path lastFilePath;
    private String lastFileName;
    private long size;
    private int maxSizeKiloBytes;

    //  ● Private methods
    /** Accepts a file name only and replaces its final extension. */
    private static String logName(String value) {
        String name = value == null || value.isBlank() ? "TripousLog" : value;
        if (name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")
                || name.contains(":") || name.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("The log file name must not include a path.");
        }
        int dot = name.lastIndexOf('.');
        return (dot < 0 ? name : name.substring(0, dot)) + ".log";
    }
    /** Matches only this writer's naming convention, including a valid calendar timestamp. */
    private boolean matchesLogName(Path file) {
        var match = filePattern.matcher(file.getFileName().toString());
        if (!match.matches()) {
            return false;
        }
        try {
            LocalDateTime.parse(match.group(1), timestamp);
            return match.group(2) == null || Integer.parseInt(match.group(2)) > 0;
        } catch (DateTimeParseException | NumberFormatException ignored) {
            return false;
        }
    }

    //  ● Construction
    /** Uses the default log folder, name, header and file size. */
    public WriteLineFile() throws IOException {
        this(null, null, null, 512);
    }
    /** Uses the supplied folder and the default file settings. */
    public WriteLineFile(Path folder) throws IOException {
        this(folder, null, null, 512);
    }
    /** Uses a custom base name and the standard column headings. */
    public WriteLineFile(Path folder, String defaultFileName) throws IOException {
        this(folder, defaultFileName, null, 512);
    }
    /** Uses a custom file name and header with the default size limit. */
    public WriteLineFile(Path folder, String defaultFileName, String columnLine) throws IOException {
        this(folder, defaultFileName, columnLine, 512);
    }
    /** Selects a folder, file name, header and rotation threshold without opening a file. */
    public WriteLineFile(Path folder, String defaultFileName, String columnLine, int maxSizeKiloBytes)
            throws IOException {
        this(folder, defaultFileName, columnLine, maxSizeKiloBytes, Clock.systemDefaultZone());
    }
    /** Uses a supplied clock for UTC naming and local calendar retention checks. */
    WriteLineFile(Path folder, String defaultFileName, String columnLine, int maxSizeKiloBytes, Clock clock)
            throws IOException {
        this.defaultFileName = logName(defaultFileName);
        this.folder = folder == null || folder.toString().isBlank() ? Logger.logFolderPath() : folder;
        this.columnLine = columnLine == null || columnLine.isBlank() ? Logger.getLineCaptions() : columnLine;
        this.maxSizeKiloBytes = maxSizeKiloBytes < 512 ? Logger.maxSizeKiloBytes() : maxSizeKiloBytes;
        this.clock = clock;
        int flags = this.folder.getFileSystem().getSeparator().equals("\\")
                ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
        filePattern = Pattern.compile("(.{24})(?:_([1-9][0-9]*))?_" + Pattern.quote(this.defaultFileName), flags);
    }

    //  ● Writing
    /** Reserves a new file without overwriting an existing file in the same millisecond. */
    protected synchronized void beginFile() throws IOException {
        Files.createDirectories(folder);
        String prefix = timestamp.format(clock.instant().atOffset(ZoneOffset.UTC)) + "_";
        byte[] header = columnLine.getBytes(StandardCharsets.UTF_8);
        for (int index = 0; ; index++) {
            String name = prefix + (index == 0 ? "" : index + "_") + defaultFileName;
            Path file = folder.resolve(name);
            try {
                Files.write(file, header, StandardOpenOption.CREATE_NEW);
            } catch (FileAlreadyExistsException collision) {
                continue;
            }
            lastFileName = name;
            lastFilePath = file;
            size = header.length;
            return;
        }
    }
    /** Ignores blank lines and keeps the last line intact when it crosses the limit. */
    public synchronized void writeLine(String line) throws IOException {
        if (line == null || line.isBlank()) {
            return;
        }
        if (lastFileName == null) {
            beginFile();
        }
        byte[] bytes = (line.strip() + System.lineSeparator()).getBytes(StandardCharsets.UTF_8);
        Files.write(lastFilePath, bytes, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
        size += bytes.length;
        if (size > 1024L * maxSizeKiloBytes) {
            lastFileName = null;
        }
    }

    //  ● Retention
    /** Deletes matching regular files strictly older than the given number of local calendar days. */
    public synchronized void deleteFilesOlderThan(int days) throws IOException {
        if (!Files.isDirectory(folder)) {
            return;
        }
        LocalDate cutoff = LocalDate.now(clock).minusDays(Math.max(0, days));
        try (var files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                if (file.equals(lastFilePath) || !matchesLogName(file)) {
                    continue;
                }
                try {
                    var attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attributes.isRegularFile()
                            && attributes.creationTime().toInstant().atZone(clock.getZone()).toLocalDate().isBefore(cutoff)) {
                        Files.deleteIfExists(file);
                    }
                } catch (IOException ignored) {
                    // A locked or concurrently removed file must not interrupt cleanup.
                }
            }
        }
    }

    //  ● Properties
    /** Returns the destination folder. */
    public Path folder() {
        return folder;
    }
    /** Returns the base file name with its .log extension. */
    public String defaultFileName() {
        return defaultFileName;
    }
    /** Returns the exact header written at the beginning of each file. */
    public String columnLine() {
        return columnLine;
    }
    /** Returns the last file path, including after a rotation has been scheduled. */
    public synchronized Path lastFilePath() {
        return lastFilePath;
    }
    /** Returns null when the next nonblank line requires a new file. */
    public synchronized String lastFileName() {
        return lastFileName;
    }
    /** Returns the UTF-8 byte count including the header and line separators. */
    public synchronized long size() {
        return size;
    }
    /** Returns the rotation threshold in kilobytes. */
    public synchronized int maxSizeKiloBytes() {
        return maxSizeKiloBytes;
    }
    /** Sets the rotation threshold with a minimum of 512 kilobytes. */
    public synchronized void setMaxSizeKiloBytes(int value) {
        maxSizeKiloBytes = Math.max(512, value);
    }
}
