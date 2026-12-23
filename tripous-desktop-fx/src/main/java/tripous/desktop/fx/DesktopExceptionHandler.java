/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.desktop.fx;

import java.lang.Thread.UncaughtExceptionHandler;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;

import javafx.application.Platform;
import tripous.Sys;
import tripous.data.TripousBusinessException;

/** Installs optional application-wide desktop error reporting. */
public final class DesktopExceptionHandler {
    private static volatile DesktopExceptionHandler active;
    private final UncaughtExceptionHandler previousDefault = Thread.getDefaultUncaughtExceptionHandler();
    private final UncaughtExceptionHandler previousFx = Thread.currentThread().getUncaughtExceptionHandler();
    private final UncaughtExceptionHandler handler = this::report;
    private Throwable lastException;

    //  ● Reporting
    /** Removes asynchronous wrappers without exposing causes of business exceptions. */
    private static Throwable unwrap(Throwable failure) {
        while ((failure instanceof CompletionException || failure instanceof ExecutionException)
                && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure;
    }
    /** Suppresses consecutive reports of the same exception instance. */
    private synchronized void report(Thread thread, Throwable failure) {
        var error = unwrap(failure);
        if (error == lastException) {
            return;
        }
        lastException = error;
        String source = thread.getName();
        Platform.runLater(() -> {
            if (active == this) {
                display(error, source);
            }
        });
    }
    /** Shows a user-facing message and logs it after dismissal without reporting recursively. */
    private void display(Throwable error, String source) {
        try {
            String detail = Objects.toString(error.getMessage(), "");
            String message;
            if (error instanceof TripousBusinessException) {
                message = detail;
            } else if (Sys.debugMode()) {
                message = "An unexpected error occurred.\nSource: " + source + "\n\n" + LogBox.stackTrace(error);
            } else {
                message = "An unexpected error occurred: " + detail;
            }
            MessageBox.error(message).whenComplete((result, failure) -> {
                if (failure != null) {
                    failure.printStackTrace();
                } else if (active == this && LogBox.isInitialized()) {
                    LogBox.appendLine(message);
                }
            });
        } catch (RuntimeException reportingFailure) {
            error.printStackTrace();
            reportingFailure.printStackTrace();
        }
    }

    //  ● Construction
    /** Captures the host handlers before installation on the JavaFX thread. */
    private DesktopExceptionHandler() {
    }

    //  ● Lifecycle
    /** Installs the JavaFX and default thread handlers once on the JavaFX thread. */
    public static void initialize() {
        AppForm.checkFxThread();
        if (active == null) {
            var current = new DesktopExceptionHandler();
            active = current;
            Thread.currentThread().setUncaughtExceptionHandler(current.handler);
            Thread.setDefaultUncaughtExceptionHandler(current.handler);
        }
    }
    /** Restores handlers still owned by this service on the JavaFX thread. */
    public static void shutdown() {
        AppForm.checkFxThread();
        var current = active;
        if (current != null) {
            if (Thread.getDefaultUncaughtExceptionHandler() == current.handler) {
                Thread.setDefaultUncaughtExceptionHandler(current.previousDefault);
            }
            var thread = Thread.currentThread();
            if (thread.getUncaughtExceptionHandler() == current.handler) {
                thread.setUncaughtExceptionHandler(current.previousFx == thread.getThreadGroup()
                        ? null : current.previousFx);
            }
            active = null;
        }
    }

    //  ● Asynchronous operations
    /** Routes failures of an existing stage to the JavaFX thread's current handler. */
    public static void observe(CompletionStage<?> operation) {
        Objects.requireNonNull(operation, "operation").whenComplete((result, failure) -> {
            if (failure != null) {
                Ui.reportFailure(failure);
            }
        });
    }
}
