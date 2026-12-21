/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.data;

import tripous.IExceptionData;

import java.io.Serial;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** JDBC exception with diagnostic values in insertion order. */
public class TripousSqlException extends SQLException implements IExceptionData {
    @Serial
    private static final long serialVersionUID = 1L;
    private final Map<String, Object> data = new LinkedHashMap<>();

    //  ● Construction
    /** Creates an exception without a detail message. */
    public TripousSqlException() {
    }
    /** Creates an exception with the supplied message. */
    public TripousSqlException(String message) {
        super(message);
    }
    /** Preserves the original message and cause, including JDBC error codes when available. */
    public TripousSqlException(Throwable cause) {
        this(Objects.requireNonNull(cause, "cause").getMessage(), cause);
    }
    /** Adds a message while retaining the original exception and its JDBC error codes. */
    public TripousSqlException(String message, Throwable cause) {
        super(message, cause instanceof SQLException sql ? sql.getSQLState() : null,
                cause instanceof SQLException sql ? sql.getErrorCode() : 0, cause);
    }

    //  ● Wrapping
    /** Reuses an existing TripousSqlException so callers can add context without nesting wrappers. */
    public static TripousSqlException wrap(SQLException cause) {
        return cause instanceof TripousSqlException error ? error : new TripousSqlException(cause);
    }

    //  ● Properties
    /** Returns this exception's mutable diagnostic data. */
    @Override
    public Map<String, Object> data() {
        return data;
    }
}
