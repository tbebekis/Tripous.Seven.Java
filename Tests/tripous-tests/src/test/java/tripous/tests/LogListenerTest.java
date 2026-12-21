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
import org.junit.jupiter.api.io.TempDir;
import tripous.Sys;
import tripous.logging.LogEntry;
import tripous.logging.LogLevel;
import tripous.logging.LogListener;
import tripous.logging.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies ordered delivery, filtering and the optional connection to Sys. */
class LogListenerTest {
    private final List<LogListener> listeners = new ArrayList<>();
    private final LogLevel previousLevel = Logger.minLevel();

    /** Collects entries on the worker for inspection after flush. */
    private static class Recorder extends LogListener {
        private final List<LogEntry> entries = new ArrayList<>();

        //  ● Construction
        /** Delays publication until the list is ready. */
        Recorder() {
            super(false);
            register();
        }

        //  ● Delivery
        /** Retains the exact entry received. */
        @Override
        public void processLog(LogEntry entry) {
            entries.add(entry);
        }
        /** Returns the delivered messages in order. */
        List<String> messages() {
            return entries.stream().map(LogEntry::text).toList();
        }
    }

    //  ● Test isolation
    /** Records a listener for cleanup. */
    private <T extends LogListener> T track(T listener) {
        listeners.add(listener);
        return listener;
    }
    /** Releases test subscriptions and restores the previous threshold. */
    @AfterEach
    void restore() {
        listeners.forEach(LogListener::unregister);
        Logger.setMinLevel(previousLevel);
        Logger.flush();
    }

    //  ● Delivery
    /** Blocks delivery while subscriptions change, then checks ordering and failure isolation. */
    @Test
    void flushWaitsForQueuedSnapshots() throws Exception {
        var entered = new CompletableFuture<Thread>();
        var release = new CountDownLatch(1);
        track(new LogListener() {
            /** Holds the first entry until the caller has submitted subsequent entries. */
            @Override
            public void processLog(LogEntry entry) throws InterruptedException {
                entered.complete(Thread.currentThread());
                release.await(10, TimeUnit.SECONDS);
            }
        });
        var failures = new ArrayList<String>();
        track(new LogListener() {
            /** Simulates an unavailable destination. */
            @Override
            public void processLog(LogEntry entry) throws IOException {
                failures.add(entry.text());
                throw new IOException("Listener unavailable");
            }
        });
        var early = track(new Recorder());
        early.register();
        try {
            Logger.info("first");
            Thread worker = entered.get(5, TimeUnit.SECONDS);
            assertNotSame(Thread.currentThread(), worker);
            assertTrue(worker.isDaemon());
            Logger.info("second");
            early.unregister();
            early.unregister();
            var late = track(new Recorder());
            Logger.info("third");
            var started = new CountDownLatch(1);
            var flush = CompletableFuture.runAsync(() -> {
                started.countDown();
                Logger.flush();
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> flush.get(100, TimeUnit.MILLISECONDS));
            release.countDown();
            flush.get(5, TimeUnit.SECONDS);
            assertEquals(List.of("first", "second", "third"), failures);
            assertEquals(List.of("first", "second"), early.messages());
            assertEquals(List.of("third"), late.messages());
        } finally {
            release.countDown();
        }
    }
    /** Rejects a worker waiting for itself without blocking other listeners. */
    @Test
    void rejectsRecursiveFlush() throws Exception {
        var rejected = new CompletableFuture<Boolean>();
        track(new LogListener() {
            /** Attempts to flush from inside a listener. */
            @Override
            public void processLog(LogEntry entry) {
                try {
                    Logger.flush();
                    rejected.complete(false);
                } catch (IllegalStateException expected) {
                    rejected.complete(true);
                }
            }
        });
        var recorder = track(new Recorder());
        Logger.info("entry");
        assertTrue(rejected.get(5, TimeUnit.SECONDS));
        Logger.flush();
        assertEquals(List.of("entry"), recorder.messages());
    }
    /** Concurrent callers observe the same order at both destinations without losing entries. */
    @Test
    void deliversConcurrentSubmissions() throws Exception {
        var first = track(new Recorder());
        var second = track(new Recorder());
        try (var executor = Executors.newFixedThreadPool(4)) {
            var tasks = IntStream.range(0, 4).mapToObj(producer -> executor.submit(() -> {
                for (int i = 0; i < 50; i++) {
                    Logger.info("worker" + producer, Integer.toString(i), "message");
                }
            })).toList();
            for (var task : tasks) {
                task.get(5, TimeUnit.SECONDS);
            }
        }
        Logger.flush();
        assertEquals(200, first.entries.size());
        assertEquals(first.entries, second.entries);
        for (int i = 0; i < 4; i++) {
            String source = "worker" + i;
            assertEquals(IntStream.range(0, 50).boxed().toList(), first.entries.stream()
                    .filter(entry -> entry.source().equals(source))
                    .map(entry -> Integer.valueOf(entry.eventId())).toList());
        }
    }
    /** Applies filters at submission time and balances nested suspensions. */
    @Test
    void filtersBeforeQueueing() {
        var recorder = track(new Recorder());
        Logger.setMinLevel(LogLevel.Warning);
        Logger.info("filtered");
        Logger.warn("accepted");
        Logger.setActive(false);
        try {
            Logger.setActive(false);
            try {
                Logger.error("disabled");
            } finally {
                Logger.setActive(true);
            }
            assertFalse(Logger.active());
            Logger.error("still disabled");
        } finally {
            Logger.setActive(true);
        }
        assertTrue(Logger.active());
        Logger.setMinLevel(LogLevel.None);
        Logger.log("", "", "", LogLevel.Fatal, null, "suppressed", null);
        Logger.setMinLevel(LogLevel.Trace);
        Logger.debug("debug");
        Logger.flush();
        assertEquals(List.of("accepted", "debug"), recorder.messages());
    }
    /** Checks named properties, overloads and the public formatting helpers. */
    @Test
    void preservesEntryFields() {
        var recorder = track(new Recorder());
        Logger.setMinLevel(LogLevel.Trace);
        var error = new IOException("failed");
        Logger.trace("Orders", "Save", "1", "trace");
        Logger.debug("Customer", "2", "debug");
        Logger.warn("3", "warning");
        Logger.error("Sales", "Commit", "4", error);
        Logger.log("Order", "Load", "5", LogLevel.Info, null, "ID {id}", Map.of("Id", 42));
        Logger.flush();
        assertEquals(List.of("trace", "debug", "warning", "failed", "ID 42"), recorder.messages());
        assertEquals("Save", recorder.entries.get(0).scopeId());
        assertEquals("Customer", recorder.entries.get(1).source());
        assertEquals("3", recorder.entries.get(2).eventId());
        assertSame(error, recorder.entries.get(3).exception());
        var entry = recorder.entries.getLast();
        assertEquals(entry.text(), Logger.formatParams("ID {Id}", entry.properties()));
        assertEquals(entry.asJson(), Logger.getAsJson(entry));
        assertEquals(entry.asLine(), Logger.getAsLine(entry));
        assertEquals(entry.asList(), Logger.getAsList(entry));
        assertEquals(Logger.getLineCaptions().indexOf("Text"), entry.asLine().indexOf("ID 42"));
    }

    //  ● Initialization and settings
    /** Initializes once, retaining the UI handler and later application overrides. */
    @Test
    void connectsSysOnce() {
        var ui = Sys.uiLogProc();
        var exception = Sys.logExceptionProc();
        var error = Sys.logErrorProc();
        var info = Sys.logInfoProc();
        var warning = Sys.logWarnProc();
        var recorder = track(new Recorder());
        try {
            var messages = new ArrayList<String>();
            Sys.setUiLogProc(messages::add);
            Logger.initialize();
            var failure = new Exception("failure");
            Sys.logInfo("info");
            Sys.logWarn("warning");
            Sys.logErrorText("error");
            Sys.logError(failure);
            Logger.flush();
            assertEquals(List.of("info", "warning", "error", "failure"), recorder.messages());
            assertEquals(4, messages.size());
            assertSame(failure, recorder.entries.getLast().exception());
            Consumer<String> custom = messages::add;
            Sys.setLogInfoProc(custom);
            Logger.initialize();
            assertSame(custom, Sys.logInfoProc());
        } finally {
            Sys.setUiLogProc(ui);
            Sys.setLogExceptionProc(exception);
            Sys.setLogErrorProc(error);
            Sys.setLogInfoProc(info);
            Sys.setLogWarnProc(warning);
        }
    }
    /** Honors global retention minima and the configured destination for individual files. */
    @Test
    void appliesFileSettings(@TempDir Path folder) throws IOException {
        var recorder = track(new Recorder());
        int counter = Logger.retainPolicyCounter();
        int days = Logger.retainDays();
        int size = Logger.maxSizeKiloBytes();
        try {
            Logger.setRetainPolicyCounter(1);
            Logger.setRetainDays(0);
            Logger.setMaxSizeKiloBytes(1);
            assertEquals(100, recorder.retainPolicyCounter());
            assertEquals(7, recorder.retainDays());
            assertEquals(512, recorder.maxSizeKiloBytes());
            recorder.setRetainDays(20);
            assertEquals(20, recorder.retainDays());
            Logger.setRetainDays(30);
            assertEquals(30, recorder.retainDays());
            Logger.setLogFolderPath(folder.resolve("logs"));
            new LogEntry("", "", "", LogLevel.Info, null, "saved").saveToFile();
            try (var files = Files.list(folder.resolve("logs"))) {
                assertEquals(1, files.count());
            }
        } finally {
            Logger.setLogFolderPath(null);
            Logger.setRetainPolicyCounter(counter);
            Logger.setRetainDays(days);
            Logger.setMaxSizeKiloBytes(size);
        }
    }
}
