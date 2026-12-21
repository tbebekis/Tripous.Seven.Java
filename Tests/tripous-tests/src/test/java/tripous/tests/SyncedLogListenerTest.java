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
import tripous.logging.LogEntryArgs;
import tripous.logging.LogLevel;
import tripous.logging.Logger;
import tripous.logging.SyncedLogListener;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises executor delivery without a UI toolkit. */
class SyncedLogListenerTest {
    //  ● Delivery
    /** Flush waits for submission. Pending work observes current subscribers. */
    @Test
    void postsOriginalEntryAndRunsHookBeforeSubscribers() {
        var pending = new ConcurrentLinkedQueue<Runnable>();
        var calls = new ArrayList<String>();
        var original = new LogEntry("Test", "", "", LogLevel.Info, null, "hello");
        var listener = new SyncedLogListener(pending::add, false) {
            /** Checks identity before the event is raised. */
            @Override
            public void processLogSynced(LogEntry entry) {
                assertSame(original, entry);
                calls.add("hook");
            }
        };
        Consumer<LogEntryArgs> removed = args -> fail("Removed subscriber called");
        listener.addEntryListener(removed);
        Logger.log(original);
        Logger.flush();
        assertTrue(pending.isEmpty());
        listener.register();
        try {
            Logger.log(original);
            Logger.flush();
            assertTrue(calls.isEmpty());
        } finally {
            listener.unregister();
        }
        listener.removeEntryListener(removed);
        listener.addEntryListener(args -> {
            assertSame(original, args.entry());
            calls.add("first");
        });
        listener.addEntryListener(args -> calls.add("second"));
        pending.remove().run();
        assertEquals(List.of("hook", "first", "second"), calls);
        assertTrue(pending.isEmpty());
    }
    /** A serial executor runs both callbacks on its own thread in submission order. */
    @Test
    void usesApplicationExecutorWithoutClosingIt() throws Exception {
        try (var executor = Executors.newSingleThreadExecutor()) {
            var target = executor.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
            var threads = new ArrayList<Thread>();
            var messages = new ArrayList<String>();
            var listener = new SyncedLogListener(executor);
            try {
                listener.addEntryListener(args -> {
                    threads.add(Thread.currentThread());
                    messages.add(args.entry().text());
                });
                Logger.info("one");
                Logger.info("two");
                Logger.flush();
            } finally {
                listener.unregister();
            }
            assertSame(target, executor.submit(Thread::currentThread).get(5, TimeUnit.SECONDS));
            assertEquals(List.of(target, target), threads);
            assertEquals(List.of("one", "two"), messages);
        }
    }
    /** A rejected submission leaves subsequent logger listeners active. */
    @Test
    void rejectsMissingExecutorAndIsolatesRejectedSubmission() {
        assertThrows(NullPointerException.class, () -> new SyncedLogListener(null));
        var rejected = new SyncedLogListener(task -> {
            throw new RejectedExecutionException();
        });
        var next = new SyncedLogListener(Runnable::run);
        try {
            var messages = new ArrayList<String>();
            next.addEntryListener(args -> messages.add(args.entry().text()));
            Logger.info("received");
            Logger.flush();
            assertEquals(List.of("received"), messages);
        } finally {
            next.unregister();
            rejected.unregister();
        }
    }
}
