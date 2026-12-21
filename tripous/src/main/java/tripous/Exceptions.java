/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;

/** Formats exception messages and optional diagnostics for Tripous error reporting. */
public final class Exceptions {
    private static final String separator = " ----------------------------------------------------------------";

    //  ● Private methods
    /** Reads the message without invoking the exception's toString method. */
    private static String messageOf(Throwable error) {
        try {
            return Objects.toString(error.getMessage(), "");
        } catch (RuntimeException ignored) {
            return "[exception message unavailable]";
        }
    }
    /** Formats this exception's frames only. Causes and suppressed failures are visited separately. */
    private static void appendStack(StringBuilder result, Throwable error) {
        result.append(error.getClass().getName()).append(System.lineSeparator());
        try {
            for (var frame : error.getStackTrace()) {
                result.append("\tat ").append(frame).append(System.lineSeparator());
            }
        } catch (RuntimeException ignored) {
            result.append("[stack trace unavailable]").append(System.lineSeparator());
        }
    }
    /** Keeps an unreadable diagnostic value from hiding the rest of the report. */
    private static void appendData(StringBuilder result, IExceptionData error) {
        try {
            for (var entry : error.data().entrySet()) {
                try {
                    String value = String.valueOf(entry.getValue());
                    result.append(entry.getKey()).append(": ").append(value).append(System.lineSeparator());
                } catch (RuntimeException ignored) {
                    result.append("[exception data entry unavailable]").append(System.lineSeparator());
                }
            }
        } catch (RuntimeException ignored) {
            result.append("[exception data unavailable]").append(System.lineSeparator());
        }
    }

    //  ● Construction
    /** Prevents construction of this utility class. */
    private Exceptions() {
    }

    //  ● Error reporting
    /**
     * Returns messages from the root, causes and suppressed exceptions, visiting each instance once.
     * Only debug mode includes class names, stack frames and diagnostic data.
     */
    public static String getErrorTextFull(Throwable error) {
        Objects.requireNonNull(error, "error");
        boolean debug = Sys.debugMode();
        var result = new StringBuilder();
        var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        var pending = new ArrayDeque<Throwable>();
        pending.push(error);
        String wrapperMessage = null;
        while (!pending.isEmpty()) {
            var current = pending.pop();
            if (!visited.add(current)) {
                continue;
            }
            String message = messageOf(current);
            // A wrapper constructed from a cause alone repeats the original message.
            if (debug || !message.equals(wrapperMessage)) {
                if (!result.isEmpty()) {
                    result.append(separator).append(System.lineSeparator()).append(System.lineSeparator());
                }
                result.append(message).append(System.lineSeparator());
            }
            if (debug) {
                appendStack(result, current);
                if (current instanceof IExceptionData details) {
                    appendData(result, details);
                }
            }
            var suppressed = current.getSuppressed();
            for (int i = suppressed.length - 1; i >= 0; i--) {
                pending.push(suppressed[i]);
            }
            wrapperMessage = null;
            try {
                var cause = current.getCause();
                if (cause != null && !visited.contains(cause)) {
                    pending.push(cause);
                    if (current instanceof IExceptionData) {
                        wrapperMessage = message;
                    }
                }
            } catch (RuntimeException ignored) {
                result.append("[exception cause unavailable]").append(System.lineSeparator());
            }
        }
        return result.append(System.lineSeparator()).toString();
    }
}
