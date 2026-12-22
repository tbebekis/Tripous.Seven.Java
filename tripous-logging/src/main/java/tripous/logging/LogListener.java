/*
 * Tripous.Seven
 * Copyright (c) 2026 Theodoros Bebekis
 *
 * SPDX-License-Identifier: MIT
 * See LICENSE for details.
 */

package tripous.logging;

/** Receives entries sequentially on the shared logger worker. */
public abstract class LogListener {
    private volatile int retainPolicyCounter;
    private volatile int retainDays;
    private volatile int maxSizeKiloBytes;

    //  ● Construction
    /** Registers immediately. Use the deferred constructor when subclass initialization is required. */
    protected LogListener() {
        this(true);
    }
    /** Pass false to finish initializing listener state before calling register(). */
    protected LogListener(boolean autoRegister) {
        if (autoRegister) {
            register();
        }
    }

    //  ● Delivery
    /** Processes one event. An exception does not prevent delivery to subsequent listeners. */
    public abstract void processLog(LogEntry entry) throws Exception;
    /**
     * Captures the current logger delivery path for work submitted to an executor.
     * Wrap the action during processLog so nested entries exclude the originating listeners.
     */
    protected final Runnable captureContext(Runnable action) {
        return Logger.captureDelivery(action);
    }

    //  ● Subscriptions
    /** Starts receiving new events. Repeated registration has no effect. */
    public final void register() {
        Logger.add(this);
    }
    /** Stops receiving new events. Already queued deliveries retain their listeners. */
    public final void unregister() {
        Logger.remove(this);
    }

    //  ● Retention
    /** Returns the number of entries between retention checks, subject to the global minimum. */
    public int retainPolicyCounter() {
        return Math.max(retainPolicyCounter, Logger.retainPolicyCounter());
    }
    /** Sets the listener-specific retention check interval. */
    public void setRetainPolicyCounter(int value) {
        retainPolicyCounter = value;
    }
    /** Returns the effective retention period in days. */
    public int retainDays() {
        return Math.max(retainDays, Logger.retainDays());
    }
    /** Sets the listener-specific retention period. */
    public void setRetainDays(int value) {
        retainDays = value;
    }
    /** Returns the effective file size threshold in kilobytes. */
    public int maxSizeKiloBytes() {
        return Math.max(maxSizeKiloBytes, Logger.maxSizeKiloBytes());
    }
    /** Sets the listener-specific file size threshold. */
    public void setMaxSizeKiloBytes(int value) {
        maxSizeKiloBytes = value;
    }
}
