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
import tripous.Sys;
import tripous.TripousException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the optional Sys callbacks without a logging library or UI toolkit. */
class SysLoggingTest {
    private final boolean debug = Sys.debugMode();
    private final Consumer<String> ui = Sys.uiLogProc();
    private final Consumer<Throwable> exception = Sys.logExceptionProc();
    private final Consumer<String> errorText = Sys.logErrorProc();
    private final Consumer<String> warning = Sys.logWarnProc();
    private final Consumer<String> info = Sys.logInfoProc();

    //  ● Test isolation
    /** Restores every callback and the previous debug mode. */
    @AfterEach
    void restore() {
        Sys.setDebugMode(debug);
        Sys.setUiLogProc(ui);
        Sys.setLogExceptionProc(exception);
        Sys.setLogErrorProc(errorText);
        Sys.setLogWarnProc(warning);
        Sys.setLogInfoProc(info);
    }

    //  ● Routing
    /** Preserves the original text and delivers UI messages before the matching log callback. */
    @Test
    void routesMessagesAndExceptions() {
        var calls = new ArrayList<String>();
        var error = new TripousException("failed", new Exception("cause"));
        Sys.setDebugMode(false);
        Sys.setUiLogProc(text -> calls.add("ui:" + text));
        Sys.setLogExceptionProc(value -> {
            assertSame(error, value);
            calls.add("exception");
        });
        Sys.setLogErrorProc(text -> calls.add("error:" + text));
        Sys.setLogWarnProc(text -> calls.add("warning:" + text));
        Sys.setLogInfoProc(text -> calls.add("info:" + text));
        Sys.uiLog("only");
        Sys.logError(error);
        Sys.logErrorText("bad");
        Sys.logWarn("check");
        Sys.logInfo(" done ");
        Sys.uiLog(" ");
        Sys.logErrorText(null);
        Sys.logWarn("");
        Sys.logInfo("\t");
        assertEquals(List.of("ui:only", "ui:failed", "exception", "ui:bad", "error:bad",
                "ui:check", "warning:check", "ui: done ", "info: done "), calls);
        assertThrows(NullPointerException.class, () -> Sys.logError(null));
    }
    /** Debug mode includes nested diagnostics even when one data value cannot be formatted. */
    @Test
    void preservesDebugDiagnostics() {
        var error = new TripousException("failed", new Exception("cause"));
        error.addSuppressed(new Exception("cleanup"));
        error.data().put("Bad", new Object() {
            /** Simulates an unreadable diagnostic value. */
            @Override
            public String toString() {
                throw new IllegalStateException("format");
            }
        });
        error.data().put("Context", "Customer");
        var messages = new ArrayList<String>();
        var errors = new ArrayList<Throwable>();
        Sys.setUiLogProc(messages::add);
        Sys.setLogExceptionProc(errors::add);
        Sys.setDebugMode(true);
        Sys.logError(error);
        Sys.setDebugMode(false);
        Sys.logError(error);
        assertEquals(2, messages.size());
        String full = messages.getFirst();
        assertTrue(full.contains("Context: Customer"));
        assertTrue(full.contains("cleanup"));
        assertTrue(full.contains("cause"));
        assertTrue(full.contains(TripousException.class.getName()));
        assertEquals("failed", messages.getLast());
        assertEquals(List.of(error, error), errors);
    }
    /** A failed callback does not interrupt the caller or prevent delivery to another callback. */
    @Test
    void isolatesCallbackFailures() {
        var error = new Exception("original");
        var errors = new ArrayList<Throwable>();
        var messages = new ArrayList<String>();
        Sys.setUiLogProc(text -> { throw new IllegalStateException("UI"); });
        Sys.setLogExceptionProc(errors::add);
        Sys.setLogInfoProc(messages::add);
        Sys.logError(error);
        Sys.logInfo("sent");
        assertSame(error, errors.getFirst());
        assertEquals(List.of("sent"), messages);
        Sys.setLogExceptionProc(value -> { throw new IllegalStateException("listener"); });
        Sys.setLogErrorProc(text -> { throw new IllegalStateException("text"); });
        Sys.logError(error);
        Sys.logErrorText("rejected");
    }
    /** Skips message formatting without a UI and falls back to the type name when formatting fails. */
    @Test
    void handlesMissingCallbacksAndUnreadableMessages() {
        var error = new RuntimeException() {
            /** Simulates an exception that cannot render its message. */
            @Override
            public String getMessage() {
                throw new IllegalStateException("unavailable");
            }
        };
        Sys.setDebugMode(false);
        Sys.setUiLogProc(null);
        Sys.setLogExceptionProc(null);
        Sys.setLogInfoProc(null);
        Sys.setLogErrorProc(null);
        Sys.setLogWarnProc(null);
        Sys.logError(error);
        Sys.logInfo("info");
        Sys.logWarn("warning");
        Sys.logErrorText("error");
        var messages = new ArrayList<String>();
        var errors = new ArrayList<Throwable>();
        Sys.setUiLogProc(messages::add);
        Sys.setLogExceptionProc(errors::add);
        Sys.logError(error);
        assertEquals(List.of(error.getClass().getName()), messages);
        assertSame(error, errors.getFirst());
    }
}
