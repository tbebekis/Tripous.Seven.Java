/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tripous.Exceptions;
import tripous.IExceptionData;
import tripous.Sys;
import tripous.TripousException;
import tripous.TripousRuntimeException;
import tripous.data.TripousSqlException;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises exception wrapping and diagnostic output through the public API. */
class ExceptionsTest {
    private final boolean originalDebug = Sys.debugMode();

    //  ● Test isolation
    /** Restores the process setting after each test. */
    @AfterEach
    void restoreDebugMode() {
        Sys.setDebugMode(originalDebug);
    }

    //  ● Wrapping
    /** Checked errors keep their cause, data and identity across multiple catch sites. */
    @Test
    void preservesCheckedError() {
        var cause = new IOException("read failed");
        var error = TripousException.wrap(cause);
        error.data().put("file", "settings");
        var next = TripousException.wrap(error);
        next.data().put("operation", "load");
        assertSame(error, next);
        assertSame(cause, next.getCause());
        assertEquals(cause.getMessage(), next.getMessage());
        assertEquals(List.of("file", "operation"), List.copyOf(next.data().keySet()));
        assertTrue(new TripousException().data().isEmpty());
    }
    /** A broad catch must not convert an unchecked error into a checked one. */
    @Test
    void preservesUncheckedError() {
        var cause = new IllegalStateException("invalid state");
        assertSame(cause, assertThrows(IllegalStateException.class, () -> TripousException.wrap(cause)));
        var error = TripousRuntimeException.wrap(cause);
        assertSame(cause, error.getCause());
        assertSame(error, TripousRuntimeException.wrap(error));
        assertEquals("invalid state", error.getMessage());
        assertSame(error, assertThrows(TripousRuntimeException.class, () -> TripousException.wrap(error)));
    }
    /** JDBC catch sites retain the SQL state, vendor code and original driver exception. */
    @Test
    void preservesJdbcError() {
        var cause = new SQLException("duplicate key", "23505", 41);
        var error = TripousSqlException.wrap(cause);
        error.data().put("Schema.Version", 2);
        SQLException caught = assertThrows(SQLException.class, () -> {
            throw TripousSqlException.wrap(error);
        });
        assertSame(error, caught);
        assertSame(cause, caught.getCause());
        assertEquals("23505", caught.getSQLState());
        assertEquals(41, caught.getErrorCode());
        assertEquals(2, error.data().get("Schema.Version"));
        var detailed = new TripousSqlException("update failed", cause);
        assertEquals("update failed", detailed.getMessage());
        assertEquals("23505", detailed.getSQLState());
        assertEquals(41, detailed.getErrorCode());
    }

    //  ● Diagnostics
    /** Messages are always available while frames, types and data require debug mode. */
    @Test
    void detailsRequireDebugMode() {
        var inner = new TripousSqlException("inner");
        inner.data().put("Parameter", "secret");
        var outer = new TripousRuntimeException("outer", inner);
        outer.data().put("Schema.Version", 3);
        Sys.setDebugMode(false);
        String normal = Exceptions.getErrorTextFull(outer);
        assertTrue(normal.indexOf("outer") >= 0 && normal.indexOf("inner") > normal.indexOf("outer"));
        assertFalse(normal.contains("secret"));
        assertFalse(normal.contains("Schema.Version"));
        assertFalse(normal.contains("TripousRuntimeException"));
        assertFalse(normal.contains("detailsRequireDebugMode"));
        Sys.setDebugMode(true);
        String debug = Exceptions.getErrorTextFull(outer);
        assertTrue(debug.contains("tripous.TripousRuntimeException"));
        assertTrue(debug.contains("tripous.data.TripousSqlException"));
        assertTrue(debug.contains("detailsRequireDebugMode"));
        assertTrue(debug.contains("Schema.Version: 3"));
        assertTrue(debug.contains("Parameter: secret"));
    }
    /** An unchanged wrapper message appears once without hiding unrelated failures. */
    @Test
    void avoidsRepeatingWrapperMessage() {
        Sys.setDebugMode(false);
        var error = TripousSqlException.wrap(new SQLException("operation failed"));
        assertEquals("operation failed", Exceptions.getErrorTextFull(error).strip());
        assertThrows(NullPointerException.class, () -> Exceptions.getErrorTextFull(null));
    }
    /** Cause cycles and shared suppressed failures terminate and preserve diagnostic order. */
    @Test
    void visitsEachFailureOnce() {
        Sys.setDebugMode(false);
        var outer = new TripousException("outer");
        var inner = new IllegalArgumentException("inner");
        var cleanup = new Exception("cleanup");
        outer.initCause(inner);
        inner.initCause(outer);
        outer.addSuppressed(cleanup);
        outer.addSuppressed(new Exception("close"));
        cleanup.addSuppressed(outer);
        inner.addSuppressed(cleanup);
        var messages = Exceptions.getErrorTextFull(outer).lines()
                .filter(line -> !line.isBlank() && !line.contains("---")).toList();
        assertEquals(List.of("outer", "inner", "cleanup", "close"), messages);
    }
    /** An application's own exception can supply data without inheriting a Tripous exception. */
    @Test
    void readsCustomDataOnlyInDebugMode() {
        class CustomError extends Exception implements IExceptionData {
            private int reads;

            //  ● Properties
            /** Records access and simulates an unavailable diagnostic map. */
            @Override
            public Map<String, Object> data() {
                reads++;
                throw new IllegalStateException();
            }
        }
        var error = new CustomError();
        Sys.setDebugMode(false);
        Exceptions.getErrorTextFull(error);
        assertEquals(0, error.reads);
        Sys.setDebugMode(true);
        assertTrue(Exceptions.getErrorTextFull(error).contains("[exception data unavailable]"));
        assertEquals(1, error.reads);
    }
    /** A broken value cannot prevent later entries from being rendered. */
    @Test
    void isolatesBrokenDataValues() {
        Sys.setDebugMode(true);
        var error = new TripousException("failed");
        error.data().put("first", 1);
        error.data().put("broken", new Object() {
            /** Simulates an application object that cannot be printed. */
            @Override
            public String toString() {
                throw new IllegalStateException();
            }
        });
        error.data().put("last", null);
        String text = Exceptions.getErrorTextFull(error);
        assertTrue(text.contains("[exception data entry unavailable]"));
        assertTrue(text.contains("first: 1"));
        assertTrue(text.indexOf("last: null") > text.indexOf("first: 1"));
    }
}
