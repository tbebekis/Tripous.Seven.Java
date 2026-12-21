/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import tripous.JsonProperty;

import java.time.Instant;

/** Flat snapshot of a log entry for JSON and other listeners. */
public final class LogRecord {
    private final String id;
    private final Instant timeStamp;
    private final String date;
    private final String time;
    private final String host;
    private final String user;
    private final String level;
    private final String source;
    private final String scope;
    private final String eventId;
    private final String message;
    private final String properties;
    private final String stack;
    private final String propertiesText;

    //  ● Construction
    /** Captures the display fields without retaining the entry or its throwable. */
    public LogRecord(LogEntry entry) {
        id = entry.id();
        timeStamp = entry.timeStamp();
        date = entry.date();
        time = entry.time();
        host = entry.host();
        user = entry.user();
        level = entry.levelText();
        source = entry.source();
        scope = entry.scopeId();
        eventId = entry.eventId();
        message = entry.text();
        properties = entry.properties().isEmpty() ? null : entry.getPropertiesAsSingleLine();
        propertiesText = entry.getPropertiesAsTextList();
        stack = entry.exceptionData().isBlank() ? null : entry.exceptionData();
    }

    //  ● Formatting
    /** Combines the message, nonempty properties and exception diagnostics for text storage. */
    public String messageFull() {
        String newline = System.lineSeparator();
        var result = new StringBuilder(message).append(newline);
        if (!propertiesText.isBlank()) {
            result.append("Properties").append(newline).append(propertiesText).append(newline);
        }
        if (stack != null) {
            result.append("Stack").append(newline).append(stack).append(newline);
        }
        return result.toString();
    }

    //  ● Properties
    /** Returns the uppercase event UUID. */
    @JsonProperty
    public String id() {
        return id;
    }
    /** Returns the UTC creation instant. */
    @JsonProperty
    public Instant timeStamp() {
        return timeStamp;
    }
    /** Returns the UTC date. */
    @JsonProperty
    public String date() {
        return date;
    }
    /** Returns the UTC time of day. */
    @JsonProperty
    public String time() {
        return time;
    }
    /** Returns the machine name. */
    @JsonProperty
    public String host() {
        return host;
    }
    /** Returns the user name, initially the operating system account. */
    @JsonProperty
    public String user() {
        return user;
    }
    /** Returns the severity name. */
    @JsonProperty
    public String level() {
        return level;
    }
    /** Returns the source name. */
    @JsonProperty
    public String source() {
        return source;
    }
    /** Returns the scope identifier. */
    @JsonProperty
    public String scope() {
        return scope;
    }
    /** Returns the event identifier. */
    @JsonProperty
    public String eventId() {
        return eventId;
    }
    /** Returns the formatted message. */
    @JsonProperty
    public String message() {
        return message;
    }
    /** Returns the formatted properties, if present. */
    @JsonProperty
    public String properties() {
        return properties;
    }
    /** Returns the captured exception diagnostics, if present. */
    @JsonProperty
    public String stack() {
        return stack;
    }
}
