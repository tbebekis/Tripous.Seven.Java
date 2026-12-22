/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.tests;

import org.junit.jupiter.api.Test;
import tripous.logging.LogEntry;
import tripous.logging.LogListener;
import tripous.logging.Logger;
import tripous.logging.SyncedLogListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises bounded logging chains across the logger queue and application executors. */
class LogRecursionTest {
    /** All recorders compare equal so delivery and registration must use identity. */
    private static class Recorder extends LogListener implements AutoCloseable {
        private final List<String> messages = new ArrayList<>();
        private final Consumer<String> callback;

        //  ● Construction
        /** Registers only after the callback is available. */
        Recorder(Consumer<String> callback) {
            super(false);
            this.callback = callback;
            register();
        }

        //  ● Delivery
        /** Records the entry before any nested submission or failure. */
        @Override
        public void processLog(LogEntry entry) {
            messages.add(entry.text());
            if (callback != null) {
                callback.accept(entry.text());
            }
        }
        /** Stops future deliveries. */
        @Override
        public void close() {
            unregister();
        }

        //  ● Equality
        /** Treats distinct recorder instances as equal. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Recorder;
        }
        /** Uses the same hash code for all recorders. */
        @Override
        public int hashCode() {
            return Recorder.class.hashCode();
        }
    }

    //  ● Branches
    /** Duplicate registration and removal affect only the exact instance. */
    @Test
    void registersEqualListenersIndependently() {
        try (var a = new Recorder(null); var b = new Recorder(null)) {
            a.register();
            Logger.info("both");
            b.unregister();
            Logger.info("remaining");
            Logger.flush();
            assertEquals(List.of("both", "remaining"), a.messages);
            assertEquals(List.of("both"), b.messages);
        }
    }
    /** Each branch excludes its own ancestors and leaves its siblings independent after failure. */
    @Test
    void excludesOnlyTheCurrentBranch() {
        try (var a = new Recorder(text -> {
            if (text.equals("root") || text.equals("B")) {
                Logger.info(text.equals("root") ? "A" : "BA");
                throw new IllegalStateException("Listener A failed");
            }
        }); var b = new Recorder(text -> {
            if (text.equals("root") || text.equals("A")) {
                Logger.info(text.equals("root") ? "B" : "AB");
            }
        }); var c = new Recorder(null)) {
            Logger.info("root");
            // Each barrier covers one more generation, even when it precedes the nested submission.
            Logger.flush();
            Logger.flush();
            Logger.flush();
            Logger.info("independent");
            Logger.flush();
            assertEquals(List.of("root", "B", "independent"), a.messages);
            assertEquals(List.of("root", "A", "independent"), b.messages);
            assertEquals(List.of("root", "A", "B", "AB", "BA", "independent"), c.messages);
        }
    }
    /** A nested submission with no remaining recipient must not return to its origin. */
    @Test
    void excludesOnlyListener() {
        try (var only = new Recorder(text -> {
            if (text.equals("root")) {
                Logger.info("nested");
            }
        })) {
            Logger.info("root");
            Logger.flush();
            Logger.flush();
            assertEquals(List.of("root"), only.messages);
        }
    }

    //  ● Asynchronous delivery
    /** A child keeps its path after the listener returns, while unrelated callers remain independent. */
    @Test
    void restoresReusedExecutorAfterFailure() throws Exception {
        var captured = new CompletableFuture<Runnable>();
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor();
                Recorder origin = new Recorder(null) {
                    /** Holds the worker while an unrelated thread submits a message. */
                    @Override
                    public void processLog(LogEntry entry) {
                        super.processLog(entry);
                        if (entry.text().equals("root")) {
                            captured.complete(captureContext(() -> {
                                Logger.info("child");
                                throw new IllegalStateException("child failed");
                            }));
                            try {
                                release.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                            }
                        }
                    }
                }; var other = new Recorder(null)) {
            Logger.info("root");
            Runnable task;
            try {
                task = captured.get(5, TimeUnit.SECONDS);
                Logger.info("parallel");
            } finally {
                release.countDown();
            }
            Logger.flush();
            var child = CompletableFuture.runAsync(task, executor);
            var failure = assertThrows(ExecutionException.class, () -> child.get(5, TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
            executor.submit(() -> Logger.info("independent")).get(5, TimeUnit.SECONDS);
            Logger.flush();
            assertEquals(List.of("root", "parallel", "independent"), origin.messages);
            assertEquals(List.of("root", "parallel", "child", "independent"), other.messages);
        }
    }
    /** A delayed hook and a failing subscriber share the entire path and restore the calling thread. */
    @Test
    void preservesPostedPath() {
        var pending = new ConcurrentLinkedQueue<Runnable>();
        var hooks = new ArrayList<String>();
        try (var origin = new Recorder(text -> {
            if (text.equals("root")) {
                Logger.info("nested");
            }
        }); var other = new Recorder(null)) {
            var synced = new SyncedLogListener(pending::add, false) {
                /** Emits only for the nested entry to keep the test bounded. */
                @Override
                public void processLogSynced(LogEntry entry) {
                    hooks.add(entry.text());
                    if (entry.text().equals("nested")) {
                        Logger.info("hook");
                    }
                }
            };
            synced.addEntryListener(args -> {
                if (args.entry().text().equals("nested")) {
                    Logger.info("event");
                    throw new IllegalStateException("event failed");
                }
            });
            synced.register();
            try {
                Logger.info("root");
                Logger.flush();
                Logger.flush();
                pending.remove().run();
                assertThrows(IllegalStateException.class, pending.remove()::run);
                Logger.info("independent");
                Logger.flush();
                pending.remove().run();
                assertTrue(pending.isEmpty());
                assertEquals(List.of("root", "nested", "independent"), hooks);
                assertEquals(List.of("root", "independent"), origin.messages);
                assertEquals(List.of("root", "nested", "hook", "event", "independent"), other.messages);
            } finally {
                synced.unregister();
            }
        }
    }
}
