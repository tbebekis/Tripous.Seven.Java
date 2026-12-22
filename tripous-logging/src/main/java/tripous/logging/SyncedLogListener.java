/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Forwards entries to an application-owned executor. Adding and removing
 * subscribers is thread-safe, including during delivery. Each notification
 * iterates a snapshot taken after {@link #processLogSynced(LogEntry)}.
 * <p>
 * The executor determines thread affinity and ordering. Use a UI dispatcher
 * such as JavaFX Platform::runLater for controls, or a single-thread executor
 * for sequential delivery. A parallel executor can invoke the hook and the
 * same subscriber concurrently for different entries. In that case callbacks
 * must protect their shared state.
 */
public class SyncedLogListener extends LogListener {
    private final Executor executor;
    private final CopyOnWriteArrayList<Consumer<LogEntryArgs>> listeners = new CopyOnWriteArrayList<>();

    //  ● Private methods
    /** Runs the hook before notifying subscribers present at delivery time. */
    private void onEntryEvent(LogEntry entry) {
        processLogSynced(entry);
        var args = new LogEntryArgs(entry);
        for (var listener : listeners) {
            listener.accept(args);
        }
    }

    //  ● Construction
    /** Registers after storing the executor. The application manages its lifetime. */
    public SyncedLogListener(Executor executor) {
        this(executor, true);
    }
    /** Pass false to initialize subclass state before calling register(). */
    protected SyncedLogListener(Executor executor, boolean autoRegister) {
        super(false);
        this.executor = Objects.requireNonNull(executor, "executor");
        if (autoRegister) {
            register();
        }
    }

    //  ● Delivery
    /** Submits the original entry. The executor determines when and where callbacks run. */
    @Override
    public void processLog(LogEntry entry) {
        Objects.requireNonNull(entry, "entry");
        executor.execute(Logger.captureDelivery(() -> onEntryEvent(entry)));
    }
    /** Override to handle the entry on the executor before subscribers are called. */
    public void processLogSynced(LogEntry entry) {
    }

    //  ● Subscriptions
    /** Adds a callback to receive entries on the executor. */
    public void addEntryListener(Consumer<LogEntryArgs> listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }
    /** Removes one registration of the supplied callback. */
    public void removeEntryListener(Consumer<LogEntryArgs> listener) {
        listeners.remove(listener);
    }
}
