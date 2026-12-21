/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous;

import java.io.Serial;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Checked exception with diagnostic values in insertion order. */
public class TripousException extends Exception implements IExceptionData {
    @Serial
    private static final long serialVersionUID = 1L;
    private final Map<String, Object> data = new LinkedHashMap<>();

    //  ● Construction
    /** Creates an exception without a detail message. */
    public TripousException() {
    }
    /** Creates an exception with the supplied message. */
    public TripousException(String message) {
        super(message);
    }
    /** Preserves the original message and cause. */
    public TripousException(Throwable cause) {
        this(Objects.requireNonNull(cause, "cause").getMessage(), cause);
    }
    /** Adds a message while retaining the original exception. */
    public TripousException(String message, Throwable cause) {
        super(message, cause);
    }

    //  ● Wrapping
    /** Reuses an existing TripousException and rethrows unchecked exceptions unchanged. */
    public static TripousException wrap(Exception cause) {
        if (cause instanceof RuntimeException unchecked) {
            throw unchecked;
        }
        return cause instanceof TripousException error ? error : new TripousException(cause);
    }

    //  ● Properties
    /** Returns this exception's mutable diagnostic data. */
    @Override
    public Map<String, Object> data() {
        return data;
    }
}
