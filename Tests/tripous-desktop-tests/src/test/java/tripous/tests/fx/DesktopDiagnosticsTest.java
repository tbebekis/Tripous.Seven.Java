/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests.fx;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import javafx.scene.control.TextArea;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tripous.Sys;
import tripous.data.DataColumn;
import tripous.data.DataTable;
import tripous.data.TripousBusinessException;
import tripous.desktop.fx.DesktopExceptionHandler;
import tripous.desktop.fx.LogBox;
import tripous.desktop.fx.MessageBox;
import tripous.desktop.fx.Ui;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises desktop logging and error handling with the real JavaFX queue. */
class DesktopDiagnosticsTest extends FxTest {
    private final boolean debug = Sys.debugMode();
    private final int limit = LogBox.maxLength();
    private TextArea edtLog;

    //  ● Fixture
    /** Finds the currently visible error dialogs. */
    private static List<MessageBox> dialogs() {
        return Window.getWindows().stream().filter(MessageBox.class::isInstance).map(MessageBox.class::cast).toList();
    }
    /** Reads and dismisses a single error dialog. */
    private static String dismiss() throws Exception {
        awaitFx(() -> !dialogs().isEmpty(), "Expected an error dialog");
        return onFx(() -> {
            assertEquals(1, dialogs().size());
            var dialog = dialogs().getFirst();
            String text = ((TextArea) dialog.getScene().lookup(".text-area")).getText();
            dialog.close();
            return text;
        });
    }
    /** Attaches a fresh target before each test. */
    @BeforeEach
    void attach() throws Exception {
        edtLog = onFx(() -> {
            var edtTarget = new TextArea("old");
            LogBox.initialize(edtTarget);
            return edtTarget;
        });
    }
    /** Leaves no global handler or log target behind. */
    @AfterEach
    void release() throws Exception {
        onFx(() -> {
            DesktopExceptionHandler.shutdown();
            dialogs().forEach(MessageBox::close);
            LogBox.shutdown();
            LogBox.setMaxLength(limit);
            Sys.setDebugMode(debug);
            return null;
        });
    }

    //  ● Log ordering
    /** Forces both writes and clears ahead of the first posted flush. */
    @Test
    void preservesWritesAfterClear() throws Exception {
        onFx(() -> {
            LogBox.append("before");
            LogBox.clear();
            LogBox.append("between");
            LogBox.clear();
            var writer = Thread.ofPlatform().start(() -> LogBox.append("after"));
            writer.join();
            return null;
        });
        assertEquals("after", onFx(edtLog::getText));
        assertEquals(5, onFx(edtLog::getCaretPosition));
    }
    /** Verifies truncation across batches and isolation of attachment lifetimes. */
    @Test
    void boundsTextAndDiscardsStaleWrites() throws Exception {
        var edtNext = onFx(() -> {
            LogBox.append("stale");
            LogBox.shutdown();
            assertFalse(LogBox.isInitialized());
            LogBox.append("ignored");
            var edtTarget = new TextArea();
            LogBox.initialize(edtTarget);
            LogBox.initialize(edtLog);
            LogBox.setMaxLength(4);
            LogBox.append("12345");
            return edtTarget;
        });
        assertEquals("2345", onFx(edtNext::getText));
        LogBox.append("67");
        assertEquals("4567", onFx(edtNext::getText));
        assertEquals("old", onFx(edtLog::getText));
    }
    /** Checks row ordering, separators, timestamps and debug gating. */
    @Test
    void formatsLinesAndDebugOutput() throws Exception {
        var tbl = new DataTable();
        tbl.addColumn(new DataColumn<>("Id", Integer.class));
        tbl.addColumn(new DataColumn<>("Name", String.class));
        var row = tbl.addRow(7, "Seven");
        LogBox.clear();
        LogBox.appendLine(row);
        LogBox.appendLineEmpty();
        LogBox.appendLine();
        Sys.setDebugMode(false);
        Ui.debug("excluded");
        Sys.setDebugMode(true);
        Ui.debug(new IllegalStateException("included"));
        String text = onFx(edtLog::getText);
        assertTrue(text.matches("(?s)\\n\\[.{19}\\] .*"), text);
        assertTrue(text.replaceAll("\\s", "").contains("[7,\"Seven\"]"), text);
        assertTrue(text.contains("\n\n" + "-".repeat(67)));
        assertFalse(text.contains("excluded"));
        assertTrue(text.contains("IllegalStateException: included"));
    }

    //  ● Exception handling
    /** Unwraps both completion wrappers and reports the same business error only once. */
    @Test
    void showsBusinessMessageOnly() throws Exception {
        Sys.setDebugMode(true);
        onFx(() -> {
            DesktopExceptionHandler.initialize();
            var error = new TripousBusinessException("Check quantity", new Exception("internal"));
            var failed = CompletableFuture.failedFuture(new CompletionException(new ExecutionException(error)));
            Ui.post(() -> failed);
            DesktopExceptionHandler.observe(failed);
            return null;
        });
        assertEquals("Check quantity", dismiss());
        awaitFx(() -> edtLog.getText().contains("Check quantity"), "Expected log after dismissal");
        assertFalse(onFx(edtLog::getText).contains("internal"));
        assertTrue(onFx(() -> dialogs().isEmpty()));
    }
    /** Uses a genuine uncaught worker exception and checks debug and normal messages. */
    @Test
    void handlesWorkerAndFxFailures() throws Exception {
        onFx(() -> {
            DesktopExceptionHandler.initialize();
            Sys.setDebugMode(false);
            return null;
        });
        Thread.ofPlatform().start(() -> {
            throw new IllegalStateException("worker");
        }).join();
        assertEquals("An unexpected error occurred: worker", dismiss());
        Sys.setDebugMode(true);
        Ui.post((Runnable) () -> {
            throw new IllegalArgumentException("ui");
        });
        String text = dismiss();
        assertTrue(text.contains("Source: JavaFX Application Thread"), text);
        assertTrue(text.contains("IllegalArgumentException: ui"), text);
    }
    /** Repeated initialization preserves the host's handlers and shutdown cancels queued reports. */
    @Test
    void restoresHandlers() throws Exception {
        onFx(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getUncaughtExceptionHandler();
            var previousDefault = Thread.getDefaultUncaughtExceptionHandler();
            DesktopExceptionHandler.initialize();
            DesktopExceptionHandler.initialize();
            thread.getUncaughtExceptionHandler().uncaughtException(thread, new Exception("stale"));
            DesktopExceptionHandler.shutdown();
            assertSame(previous, thread.getUncaughtExceptionHandler());
            assertSame(previousDefault, Thread.getDefaultUncaughtExceptionHandler());
            return null;
        });
        assertTrue(onFx(() -> dialogs().isEmpty()));
    }
}
