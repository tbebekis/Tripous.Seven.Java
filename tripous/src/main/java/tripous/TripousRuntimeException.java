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

/** Unchecked exception with diagnostic values in insertion order. */
public class TripousRuntimeException extends RuntimeException implements IExceptionData {
    @Serial
    private static final long serialVersionUID = 1L;
    private final Map<String, Object> data = new LinkedHashMap<>();

    //  ● Construction
    /** Creates an exception without a detail message. */
    public TripousRuntimeException() {
    }
    /** Creates an exception with the supplied message. */
    public TripousRuntimeException(String message) {
        super(message);
    }
    /** Preserves the original message and cause. */
    public TripousRuntimeException(Throwable cause) {
        this(Objects.requireNonNull(cause, "cause").getMessage(), cause);
    }
    /** Adds a message while retaining the original exception. */
    public TripousRuntimeException(String message, Throwable cause) {
        super(message, cause);
    }

    //  ● Wrapping
    /** Reuses an existing TripousRuntimeException so callers can add context without nesting wrappers. */
    public static TripousRuntimeException wrap(RuntimeException cause) {
        return cause instanceof TripousRuntimeException error ? error : new TripousRuntimeException(cause);
    }

    //  ● Properties
    /** Returns this exception's mutable diagnostic data. */
    @Override
    public Map<String, Object> data() {
        return data;
    }
}
