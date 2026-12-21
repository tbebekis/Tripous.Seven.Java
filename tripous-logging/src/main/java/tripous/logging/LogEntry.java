/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import tripous.Exceptions;
import tripous.Json;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Captures a log event and its diagnostics on the calling thread. */
public final class LogEntry {
    private static final String machineName = resolveHost();
    private static final DateTimeFormatter timestampFormat = utcFormat("yyyy-MM-dd HH:mm:ss.SSS");
    private static final DateTimeFormatter fileFormat = utcFormat("yyyy-MM-dd HH_mm_ss__SSS");
    private final String id;
    private final Instant timeStamp;
    private final String host;
    private volatile String user;
    private final String source;
    private final String scopeId;
    private final String eventId;
    private final LogLevel level;
    private final String text;
    private final Throwable exception;
    private final String exceptionData;
    private final Map<String, Object> properties;

    //  ● Private methods
    /** Resolves the local host once, allowing offline hosts to log without DNS. */
    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException ex) {
            return System.getenv().getOrDefault("HOSTNAME", "");
        }
    }
    /** Uses invariant digits and UTC for all text timestamps. */
    private static DateTimeFormatter utcFormat(String pattern) {
        return DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withZone(ZoneOffset.UTC);
    }
    /** Uses a fallback only for absent or blank strings. */
    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
    /** Obtains the exception message without letting a broken accessor interrupt logging. */
    private static String exceptionMessage(Throwable error) {
        if (error == null) {
            return "";
        }
        try {
            return Objects.toString(error.getMessage(), "");
        } catch (RuntimeException ignored) {
            return error.getClass().getName();
        }
    }
    /** Formats non-null properties in the order captured by the entry. */
    private String joinProperties(String separator) {
        var result = new StringJoiner(separator);
        properties.forEach((key, value) -> {
            if (value != null) {
                result.add(key + " = " + value);
            }
        });
        return result.toString();
    }
    /** Adds a nonblank value with its fixed-width label. */
    private static void appendField(StringBuilder result, String name, String value) {
        if (value != null && !value.isBlank()) {
            result.append("%-12s: %s%n".formatted(name, value));
        }
    }
    /** Removes line breaks before padding a column for the file listener. */
    private static String column(String value, int width) {
        String clean = Objects.toString(value, "").replace("\r", "").replace("\n", "");
        return clean + " ".repeat(Math.max(0, width - clean.length()));
    }

    //  ● Construction
    /** Creates an entry without additional properties. */
    public LogEntry(String source, String scopeId, String eventId, LogLevel level, Throwable exception, String text) {
        this(source, scopeId, eventId, level, exception, text, null);
    }
    /** Copies the supplied properties and expands named placeholders in the message. */
    public LogEntry(String source, String scopeId, String eventId, LogLevel level, Throwable exception, String text,
                    Map<String, ?> params) {
        this(source, scopeId, eventId, level, exception, text, params, true);
    }
    /** Allows a source to supply a message formatted before merging scope properties. */
    LogEntry(String source, String scopeId, String eventId, LogLevel level, Throwable exception, String text,
             Map<String, ?> params, boolean expandMessage) {
        id = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
        timeStamp = Instant.now();
        host = machineName;
        user = System.getProperty("user.name", "");
        this.source = orDefault(source, exception == null ? "" : exception.getClass().getName());
        this.scopeId = orDefault(scopeId, "");
        this.eventId = orDefault(eventId, "0");
        this.level = Objects.requireNonNull(level, "level");
        this.exception = exception;
        exceptionData = exception == null ? "" : Exceptions.getErrorTextFull(exception);
        properties = params == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
        this.text = expandMessage ? formatMessage(text, exception, properties) : text;
    }

    //  ● Formatting
    /** Resolves the message once, before a source adds its scope properties. */
    static String formatMessage(String text, Throwable exception, Map<String, ?> params) {
        return formatParams(text == null || text.isBlank() ? exceptionMessage(exception) : text, params);
    }
    /** Replaces literal named placeholders ignoring case, leaving null and absent values untouched. */
    static String formatParams(String text, Map<String, ?> params) {
        for (var pair : params.entrySet()) {
            if (pair.getValue() != null) {
                var token = Pattern.compile("{" + pair.getKey() + "}",
                        Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                text = token.matcher(text).replaceAll(Matcher.quoteReplacement(pair.getValue().toString()));
            }
        }
        return text;
    }
    /** Returns the property list with comma separators. */
    public String getPropertiesAsSingleLine() {
        return joinProperties(", ");
    }
    /** Returns one property per line. */
    public String getPropertiesAsTextList() {
        return joinProperties(System.lineSeparator());
    }
    /** Formats the entry as a list of labeled values. */
    public String asList() {
        var result = new StringBuilder();
        appendField(result, "Id", id);
        appendField(result, "TimeStamp", timeStampText());
        appendField(result, "Level", levelText());
        appendField(result, "Source", source);
        appendField(result, "Scope", scopeId);
        appendField(result, "EventId", eventId);
        appendField(result, "Host", host);
        appendField(result, "User", user);
        appendField(result, "Text", text);
        appendField(result, "Stack", exceptionData);
        appendField(result, "Properties", getPropertiesAsTextList());
        return result.toString();
    }
    /** Formats a single log line with the column widths used by C# Tripous. */
    public String asLine() {
        String values = column(getPropertiesAsSingleLine(), 0);
        return column(id, 40) + column(timeStampText(), 24) + column(host, 24) + column(user, 24)
                + column(levelText(), 12) + column(eventId, 14) + column(source, 64) + column(scopeId, 64)
                + column(text, 0) + column(exceptionData, 0) + (values.isEmpty() ? "" : " - Properties: " + values);
    }
    /** Serializes a flat record without exposing the original throwable. */
    public String asJson() {
        return Json.serialize(new LogRecord(this));
    }
    /** Returns the diagnostic text used for individual entry files. */
    @Override
    public String toString() {
        String newline = System.lineSeparator();
        return " ================================================================" + newline
                + "Date           : " + timeStampText() + newline
                + "NetUserName    : " + Objects.toString(user, "") + newline
                + "Computer       : " + host + newline
                + " ----------------------------------------------------------------" + newline
                + "Level          : " + levelText() + newline
                + "Source         : " + source + newline
                + "Scope          : " + scopeId + newline
                + "Message text   : " + text + newline
                + (exceptionData.isBlank() ? "" : newline + exceptionData + newline);
    }

    //  ● Files
    /** Saves this entry in the application log folder. */
    public void saveToFile() throws IOException {
        saveToFile(null);
    }
    /** Writes a separate UTF-8 file identified by this entry's UTC timestamp and UUID. */
    public void saveToFile(Path folder) throws IOException {
        Path target = folder == null || folder.toString().isBlank()
                ? Logger.logFolderPath() : Files.createDirectories(folder);
        Files.writeString(target.resolve(fileFormat.format(timeStamp) + "_" + id + ".txt"), toString());
    }

    //  ● Properties
    /** Returns the uppercase event UUID. */
    public String id() {
        return id;
    }
    /** Returns the UTC creation instant. */
    public Instant timeStamp() {
        return timeStamp;
    }
    /** Returns the machine name. */
    public String host() {
        return host;
    }
    /** Returns the user name, initially the operating system account. */
    public String user() {
        return user;
    }
    /** Returns the event source. */
    public String source() {
        return source;
    }
    /** Returns the scope identifier. */
    public String scopeId() {
        return scopeId;
    }
    /** Returns the application event identifier. */
    public String eventId() {
        return eventId;
    }
    /** Returns the severity. */
    public LogLevel level() {
        return level;
    }
    /** Returns the formatted message. */
    public String text() {
        return text;
    }
    /** Returns the original throwable, if supplied. */
    public Throwable exception() {
        return exception;
    }
    /** Returns the diagnostics captured when the entry was created. */
    public String exceptionData() {
        return exceptionData;
    }
    /** Returns the read-only shallow copy of the named properties. */
    public Map<String, Object> properties() {
        return properties;
    }
    /** Overrides the operating system account with the application user when known. */
    public void setUser(String value) {
        user = value;
    }
    /** Returns the UTC timestamp with millisecond precision. */
    public String timeStampText() {
        return timestampFormat.format(timeStamp);
    }
    /** Returns the UTC calendar date. */
    public String date() {
        return timeStampText().substring(0, 10);
    }
    /** Returns the UTC time of day with milliseconds. */
    public String time() {
        return timeStampText().substring(11);
    }
    /** Returns the stable severity name. */
    public String levelText() {
        return level.name();
    }
}
