/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import tripous.Json;
import tripous.data.DataRow;

/** Batches concurrent log writes for a single JavaFX text area. */
public final class LogBox {
    private static final String separator = "-".repeat(67);
    private static final DateTimeFormatter timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final StringBuilder pending = new StringBuilder();
    private static TextArea edtLog;
    private static boolean clearPending;
    private static boolean posted;
    private static long generation;
    private static int maxLength = 200000;

    //  ● Buffer
    /** Preserves the exception type, stack frames and causes even outside debug mode. */
    static String stackTrace(Throwable failure) {
        var output = new StringWriter();
        failure.printStackTrace(new PrintWriter(output));
        return output.toString();
    }
    /** Coalesces a clear with subsequent writes under the same lock. */
    private static synchronized void enqueue(String text, boolean clear) {
        if (edtLog == null) {
            return;
        }
        if (clear) {
            pending.setLength(0);
            clearPending = true;
        }
        pending.append(text);
        if (pending.length() > maxLength) {
            pending.delete(0, pending.length() - maxLength);
        }
        if (!posted) {
            posted = true;
            long session = generation;
            Platform.runLater(() -> flush(session));
        }
    }
    /** Takes one snapshot and releases the lock before notifying JavaFX listeners. */
    private static void flush(long session) {
        TextArea edtTarget;
        String text;
        boolean clear;
        int limit;
        synchronized (LogBox.class) {
            if (session != generation) {
                return;
            }
            edtTarget = edtLog;
            text = pending.toString();
            clear = clearPending;
            limit = maxLength;
            reset();
        }
        if (clear || text.length() >= limit) {
            edtTarget.setText(text.substring(Math.max(0, text.length() - limit)));
        } else {
            int excess = edtTarget.getLength() - (limit - text.length());
            if (excess > 0) {
                edtTarget.deleteText(0, excess);
            }
            edtTarget.appendText(text);
        }
        edtTarget.positionCaret(edtTarget.getLength());
    }
    /** Resets pending state while holding the class lock. */
    private static void reset() {
        pending.setLength(0);
        clearPending = false;
        posted = false;
    }

    //  ● Construction
    /** Prevents construction of this shared service. */
    private LogBox() {
    }

    //  ● Lifecycle
    /** Attaches the first target on the JavaFX thread until shutdown. */
    public static synchronized void initialize(TextArea edtTarget) {
        AppForm.checkFxThread();
        if (edtLog == null) {
            edtLog = Objects.requireNonNull(edtTarget, "edtTarget");
        }
    }
    /** Releases the target on the JavaFX thread and invalidates queued writes. */
    public static synchronized void shutdown() {
        AppForm.checkFxThread();
        generation++;
        edtLog = null;
        reset();
    }
    /** Returns whether the service has a target. */
    public static synchronized boolean isInitialized() {
        return edtLog != null;
    }
    /** Returns the retained character count limit. */
    public static synchronized int maxLength() {
        return maxLength;
    }
    /** Sets the limit applied on the next flush. Zero retains no text. */
    public static synchronized void setMaxLength(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Negative log length");
        }
        maxLength = value;
    }

    //  ● Logging
    /** Discards previous text and preserves writes ordered after this clear. */
    public static void clear() {
        enqueue("", true);
    }
    /** Appends nonblank text without a timestamp. */
    public static void append(String text) {
        if (text != null && !text.isBlank()) {
            enqueue(text, false);
        }
    }
    /** Starts a timestamped line or a blank line for empty input. */
    public static void appendLine(String text) {
        String line = text == null || text.isBlank() ? "" : text;
        if (!line.isEmpty() && !line.equals(separator)) {
            line = "[" + timestamp.format(LocalDateTime.now()) + "] " + line + " ";
        }
        enqueue(System.lineSeparator() + line, false);
    }
    /** Writes a JSON value. */
    public static void appendLine(Object data) {
        if (data != null && isInitialized()) {
            appendLine(Json.serialize(data));
        }
    }
    /** Writes the row values in column order. */
    public static void appendLine(DataRow row) {
        if (row != null && isInitialized()) {
            appendLine(row.toObject().values().toArray());
        }
    }
    /** Writes a full exception trace. */
    public static void appendLine(Throwable failure) {
        if (failure != null && isInitialized()) {
            appendLine(stackTrace(failure));
        }
    }
    /** Starts a blank line. */
    public static void appendLineEmpty() {
        appendLine("");
    }
    /** Writes a separator line. */
    public static void appendLine() {
        appendLine(separator);
    }
}
