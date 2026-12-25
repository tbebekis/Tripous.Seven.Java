/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import org.junit.jupiter.api.Test;
import tripous.TripousRuntimeException;
import tripous.desktop.fx.TripousDesktopException;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies desktop exception construction and diagnostic data. */
class TripousDesktopExceptionTest {
    //  ● Construction
    /** Preserves the cause, optional context and per-instance diagnostic values. */
    @Test
    void preservesDiagnostics() {
        var empty = new TripousDesktopException();
        assertNull(empty.getMessage());
        assertNull(empty.getCause());
        assertEquals("Form", new TripousDesktopException("Form").getMessage());
        var cause = new IllegalStateException("Binding");
        var wrapped = new TripousDesktopException(cause);
        assertSame(cause, wrapped.getCause());
        assertEquals(cause.getMessage(), wrapped.getMessage());
        TripousRuntimeException failure = new TripousDesktopException("Opening", cause);
        assertEquals("Opening", failure.getMessage());
        assertSame(cause, failure.getCause());
        failure.data().put("Form", "Orders");
        assertEquals("Orders", failure.data().get("Form"));
        assertTrue(empty.data().isEmpty());
    }
}
